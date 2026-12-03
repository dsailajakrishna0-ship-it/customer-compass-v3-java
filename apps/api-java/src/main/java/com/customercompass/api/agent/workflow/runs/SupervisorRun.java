package com.customercompass.api.agent.workflow.runs;

import static com.customercompass.api.agent.runtime.RunResponses.response;

import com.customercompass.api.agent.agents.AnswererAgent;
import com.customercompass.api.agent.agents.LlmCall;
import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.BudgetExceededException;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunBudget;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.runtime.RunResponses;
import com.customercompass.api.agent.supervisor.SupervisorProperties;
import com.customercompass.api.agent.workflow.graphs.SupervisorGraph;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import com.customercompass.api.observability.Tracing;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.RunnableConfig;
import org.springframework.stereotype.Component;

/**
 * One run of the supervisor team (a Java-edition extension, ADR 0020): it builds the {@link
 * SupervisorGraph}, starts it on its own thread with the time limit and the turn limit, and turns
 * the end state into a response. It never writes: a completed run pauses at the same approval gate
 * as the account-review run (the {@link ApprovalRun}), and {@code POST /agent/confirm} resumes it.
 * A plain question is answered by the answer team instead, with no task and no gate.
 */
@Component
public class SupervisorRun {

  private static final ExecutorService RUNS = Executors.newVirtualThreadPerTaskExecutor();

  private final SupervisorGraph supervisorGraph;
  private final AgentProperties limits;
  private final SupervisorProperties supervisorLimits;
  private final Clock clock;
  private final ApprovalRun approval;

  public SupervisorRun(
      SupervisorGraph supervisorGraph,
      AgentProperties limits,
      SupervisorProperties supervisorLimits,
      Clock clock,
      ApprovalRun approval) {
    this.supervisorGraph = supervisorGraph;
    this.limits = limits;
    this.supervisorLimits = supervisorLimits;
    this.clock = clock;
    this.approval = approval;
  }

  /**
   * Runs the team for one request and returns the response body: the agent's shape (company,
   * evidence, recommendation, review, proposed task, guardrail, trace) plus a {@code supervisor}
   * object with every decision.
   */
  public Map<String, Object> run(String message, LlmCall llm) {
    try (var span = Tracing.span("agent.run", "agent", Map.of("agent.kind", "supervisor"))) {
      try {
        Map<String, Object> body = runTeam(message, llm);
        span.set(RunResponses.runAttributes(body));
        return body;
      } catch (RuntimeException e) {
        span.fail(e);
        throw e;
      }
    }
  }

  private Map<String, Object> runTeam(String message, LlmCall llm) {
    // the step budget counts the specialists' steps; the turn limit counts the supervisor's turns
    var budgetLimits =
        new AgentProperties(
            supervisorLimits.maxTurns() * 4, limits.timeoutSeconds(), limits.maxRevisions());
    var ctx = new RunContext(llm, limits, new RunBudget(budgetLimits, clock));
    FlowState finalState;
    try {
      CompiledGraph<FlowState> graph = supervisorGraph.build(ctx);
      CompletableFuture<FlowState> run =
          CompletableFuture.supplyAsync(
              () ->
                  ctx.within(
                      () ->
                          graph
                              .invoke(
                                  Map.<String, Object>of(
                                      "message", message, "mode", SupervisorRules.modeOf(message)),
                                  RunnableConfig.builder().recursionLimit(100).build())
                              .orElseThrow()),
              RUNS);
      try {
        finalState = run.get((long) (limits.timeoutSeconds() * 1000), TimeUnit.MILLISECONDS);
      } catch (TimeoutException e) {
        ctx.cancelled = true;
        run.cancel(true);
        return response(
            "timed_out",
            ctx.trace,
            "message",
            "Stopped after " + Math.round(limits.timeoutSeconds()) + "s.");
      }
    } catch (GraphStateException e) {
      throw new IllegalStateException("The supervisor graph could not be built.", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("The supervisor run was interrupted.", e);
    } catch (ExecutionException e) {
      BudgetExceededException budget = RunResponses.find(e, BudgetExceededException.class);
      if (budget != null) {
        return response("budget_exceeded", ctx.trace, "message", budget.getMessage());
      }
      throw RunResponses.unwrap(e);
    }
    String status = finalState.<String>value("status").orElse("completed");
    if (SupervisorRules.isAnswerMode(finalState)) {
      return answered(finalState, ctx);
    }
    if (status.equals("company_not_found")) {
      var body =
          new LinkedHashMap<>(
              response(
                  "company_not_found",
                  ctx.trace,
                  "message",
                  "Name a company from the CRM to analyze."));
      body.put("supervisor", supervisorView(finalState));
      return body;
    }
    approval.pause(finalState.data());
    var body = new LinkedHashMap<>(AccountReviewRun.completed(finalState, ctx));
    body.put("supervisor", supervisorView(finalState));
    return body;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> supervisorView(FlowState state) {
    var turns = state.<List<Map<String, Object>>>value("turns").orElse(List.of());
    long modelDecisions = turns.stream().filter(t -> "supervisor".equals(t.get("source"))).count();
    var view = new LinkedHashMap<String, Object>();
    view.put("turns", turns);
    view.put("modelDecisions", modelDecisions);
    view.put("codeDecisions", turns.size() - modelDecisions);
    return view;
  }

  /** The response of a plain question: the answer, its evidence and the decisions; no gate. */
  @SuppressWarnings("unchecked")
  private static Map<String, Object> answered(FlowState state, RunContext ctx) {
    var evidence = state.<List<Map<String, Object>>>value("evidence").orElse(List.of());
    var cited = state.<List<String>>value("cited").orElse(List.of());
    var citedItems = new ArrayList<Map<String, Object>>();
    for (Map<String, Object> item : evidence) {
      if (cited.contains(String.valueOf(item.get("label")))) {
        citedItems.add(item);
      }
    }
    ctx.trace.record("gate", "answer_ready", "no task needed", "answered", System.nanoTime());
    var body =
        new LinkedHashMap<>(
            response(
                "answered",
                ctx.trace,
                "message",
                state.<String>value("answer").orElse(AnswererAgent.NOT_FOUND_ANSWER),
                "grounded",
                state.<Boolean>value("grounded").orElse(false),
                "evidence",
                evidence,
                "citations",
                citedItems,
                "guardrail",
                state.value("flagged").orElse(Map.of("flagged", false, "reasons", List.of())),
                "llmCalls",
                List.copyOf(ctx.llmCalls)));
    body.put("supervisor", supervisorView(state));
    return body;
  }
}
