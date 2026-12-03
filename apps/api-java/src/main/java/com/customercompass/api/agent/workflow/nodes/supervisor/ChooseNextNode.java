package com.customercompass.api.agent.workflow.nodes.supervisor;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.SupervisorAgent;
import com.customercompass.api.agent.agents.SupervisorAgent.Proposal;
import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.BudgetExceededException;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.supervisor.SupervisorProperties;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code supervisor}: one turn. It works out what is allowed (code), asks the {@link
 * SupervisorAgent} when there is a choice, and enforces the rules: an unreadable or disallowed
 * answer is replaced by the next step the fixed pipeline would take. When only one specialist is
 * allowed no model call is made at all.
 */
@AgentNode(AgentRole.SUPERVISOR)
@Component
public class ChooseNextNode implements GraphNode {

  private final AgentProperties limits;
  private final SupervisorProperties supervisorLimits;

  public ChooseNextNode(AgentProperties limits, SupervisorProperties supervisorLimits) {
    this.limits = limits;
    this.supervisorLimits = supervisorLimits;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    var turns = new ArrayList<>(state.<List<Map<String, Object>>>value("turns").orElse(List.of()));
    if (turns.size() >= supervisorLimits.maxTurns()) {
      throw new BudgetExceededException("turn limit reached (" + supervisorLimits.maxTurns() + ")");
    }
    ctx.spend();
    long started = System.nanoTime();
    List<String> allowed = SupervisorRules.allowed(state, limits);
    String required = allowed.get(0); // the next step of the fixed pipeline comes first

    String next = required;
    String query = null;
    String source = "code";
    String reason = allowed.size() == 1 ? "only one choice allowed" : "";
    String proposed = null;
    if (allowed.size() > 1) {
      Proposal proposal = ask(state, ctx, allowed);
      if (proposal.next() != null && allowed.contains(proposal.next())) {
        next = proposal.next();
        source = "supervisor";
        reason = proposal.reason();
        query = next.equals("researcher") ? SupervisorRules.cleanQuery(proposal.query()) : null;
      } else {
        proposed = proposal.next();
        reason =
            proposal.next() == null
                ? "the supervisor's answer could not be read; the pipeline's next step was used"
                : "\""
                    + proposal.next()
                    + "\" is not allowed now; the pipeline's next step was used";
      }
    }
    var turn = new LinkedHashMap<String, Object>();
    turn.put("turn", turns.size() + 1);
    turn.put("next", next);
    turn.put("source", source);
    turn.put("reason", reason);
    turn.put("allowed", allowed);
    if (proposed != null) {
      turn.put("proposed", proposed);
    }
    if (query != null) {
      turn.put("query", query);
    }
    turns.add(turn);
    ctx.trace.record(
        "supervisor", "supervisor", String.join(", ", allowed), next + ": " + reason, started);
    var update = new LinkedHashMap<String, Object>();
    update.put("next", next);
    update.put("turns", turns);
    update.put("research_query", query == null ? "" : query);
    return update;
  }

  private Proposal ask(FlowState state, RunContext ctx, List<String> allowed) {
    String message = state.<String>value("message").orElse("");
    SupervisorAgent.Reply reply = SupervisorAgent.run(ctx.llm, message, summary(state), allowed);
    ctx.noteCall("supervisor", reply.result());
    return reply.proposal();
  }

  @SuppressWarnings("unchecked")
  private String summary(FlowState state) {
    var lines = new ArrayList<String>();
    var company = state.<Map<String, Object>>value("company");
    lines.add(
        "- customer: " + (company.isPresent() ? company.get().get("name") : "not identified yet"));
    lines.add(
        "- evidence items: "
            + state.<List<Map<String, Object>>>value("evidence").orElse(List.of()).size());
    lines.add("- researcher runs: " + SupervisorRules.ran(state, "researcher"));
    var rec = state.<Map<String, Object>>value("recommendation");
    lines.add("- recommendation: " + (rec.isPresent() ? rec.get().get("action") : "none yet"));
    var review = state.<Map<String, Object>>value("review");
    lines.add(
        "- review: "
            + (review.isPresent() && SupervisorRules.reviewCurrent(state)
                ? review.get().get("verdict") + " " + review.get().get("reasons")
                : "none yet"));
    if (SupervisorRules.isAnswerMode(state)) {
      lines.add("- kind of request: a plain question (the answerer writes the answer)");
      lines.add("- answer: " + (state.value("answer").isPresent() ? "written" : "not written"));
    } else {
      lines.add("- kind of request: an account follow-up");
      lines.add(
          "- task note: " + (state.value("task_note").isPresent() ? "written" : "not written"));
    }
    return String.join("\n", lines);
  }
}
