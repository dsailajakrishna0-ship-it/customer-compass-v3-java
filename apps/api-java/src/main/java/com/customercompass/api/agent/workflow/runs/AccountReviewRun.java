package com.customercompass.api.agent.workflow.runs;

import static com.customercompass.api.agent.runtime.RunResponses.response;

import com.customercompass.api.agent.agents.LlmCall;
import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.BudgetExceededException;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunBudget;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.runtime.RunResponses;
import com.customercompass.api.agent.workflow.graphs.AccountReviewGraph;
import com.customercompass.api.observability.Tracing;
import java.time.Clock;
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
import org.springframework.stereotype.Service;

/**
 * One run of the "Account Follow-up Recommender": it builds the {@link AccountReviewGraph}, starts
 * it on its own thread with the time limit, turns a limit or a missing company into a response, and
 * hands a finished run to the {@link ApprovalRun}, which pauses it at the human-approval gate. The
 * controller calls {@link #recommend}; nothing in this class decides the order of steps (the graph
 * does) or calls a model (the agents do, through nodes).
 *
 * <p>What stays in code, never in a prompt: the step and time limits ({@link RunBudget}) and the
 * rule that nothing is written here. A task is only created by the separate confirm step. The state
 * holds plain data (maps, lists, strings); everything process-local (the model call, the limits,
 * the trace) lives in {@link RunContext}, so a run stopped by a limit still reports every step it
 * took.
 */
@Service
public class AccountReviewRun {

  private static final ExecutorService RUNS = Executors.newVirtualThreadPerTaskExecutor();

  private final AccountReviewGraph accountReviewGraph;
  private final AgentProperties limits;
  private final Clock clock;
  private final ApprovalRun approval;

  public AccountReviewRun(
      AccountReviewGraph accountReviewGraph,
      AgentProperties limits,
      Clock clock,
      ApprovalRun approval) {
    this.accountReviewGraph = accountReviewGraph;
    this.limits = limits;
    this.clock = clock;
    this.approval = approval;
  }

  /**
   * Runs the agent for one request and returns the response body: a completed run (evidence,
   * recommendation, review, proposed task, trace) or a run that stopped with a status (no company,
   * step limit, time limit). It never writes. A model or embeddings failure is thrown as it is, so
   * the caller can say what to fix.
   */
  public Map<String, Object> recommend(String message, LlmCall llm) {
    try (var span = Tracing.span("agent.run", "agent", Map.of("agent.kind", "account_review"))) {
      try {
        Map<String, Object> body = recommendRun(message, llm);
        span.set(RunResponses.runAttributes(body));
        return body;
      } catch (RuntimeException e) {
        span.fail(e);
        throw e;
      }
    }
  }

  private Map<String, Object> recommendRun(String message, LlmCall llm) {
    var ctx = new RunContext(llm, limits, new RunBudget(limits, clock));
    FlowState finalState;
    try {
      CompiledGraph<FlowState> graph = accountReviewGraph.build(ctx);
      CompletableFuture<FlowState> run =
          CompletableFuture.supplyAsync(
              () ->
                  ctx.within(
                      () -> graph.invoke(Map.<String, Object>of("message", message)).orElseThrow()),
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
      throw new IllegalStateException("The agent graph could not be built.", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("The agent run was interrupted.", e);
    } catch (ExecutionException e) {
      BudgetExceededException budget = RunResponses.find(e, BudgetExceededException.class);
      if (budget != null) {
        return response("budget_exceeded", ctx.trace, "message", budget.getMessage());
      }
      throw RunResponses.unwrap(e);
    }
    String status = finalState.<String>value("status").orElse("completed");
    if (status.equals("company_not_found")) {
      return response(
          "company_not_found", ctx.trace, "message", "Name a company from the CRM to analyze.");
    }
    // The run is finished except for the human's answer: stop at the gate and save it in Postgres.
    approval.pause(finalState.data());
    return completed(finalState, ctx);
  }

  /**
   * The response of a completed run. The gate step is last: nothing was written, the user is asked.
   * The supervisor run builds the same response for its completed runs.
   */
  @SuppressWarnings("unchecked")
  public static Map<String, Object> completed(FlowState state, RunContext ctx) {
    var company = state.<Map<String, Object>>value("company").orElseThrow();
    var recommendation = state.<Map<String, Object>>value("recommendation").orElseThrow();
    var review = state.<Map<String, Object>>value("review").orElseThrow();
    String note = state.<String>value("task_note").orElseThrow();
    ctx.trace.record(
        "gate",
        "awaiting_user_confirmation",
        "task not created",
        "proposed: " + note,
        System.nanoTime());

    var companyView = new LinkedHashMap<String, Object>();
    companyView.put("id", company.get("id"));
    companyView.put("name", company.get("name"));
    var rec = new LinkedHashMap<String, Object>();
    rec.put("action", recommendation.get("action"));
    rec.put("rationale", recommendation.get("rationale"));
    rec.put("evidence", recommendation.get("evidence"));
    var reviewView = new LinkedHashMap<String, Object>();
    reviewView.put("approved", "approve".equals(review.get("verdict")));
    reviewView.put("verdict", review.get("verdict"));
    reviewView.put("reasons", review.get("reasons"));
    reviewView.put("revisions", state.<Integer>value("revisions").orElse(0));
    var proposed = new LinkedHashMap<String, Object>();
    proposed.put("companyName", company.get("name"));
    proposed.put("note", note);
    Map<String, Object> guardrail = state.<Map<String, Object>>value("flagged").orElseThrow();
    return response(
        "completed",
        ctx.trace,
        "company",
        companyView,
        "evidence",
        state.value("evidence").orElseThrow(),
        "recommendation",
        rec,
        "review",
        reviewView,
        "proposedTask",
        proposed,
        "guardrail",
        guardrail,
        "llmCalls",
        List.copyOf(ctx.llmCalls));
  }
}
