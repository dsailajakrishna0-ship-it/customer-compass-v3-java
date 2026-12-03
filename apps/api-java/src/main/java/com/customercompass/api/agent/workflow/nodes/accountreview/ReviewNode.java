package com.customercompass.api.agent.workflow.nodes.accountreview;

import static com.customercompass.api.agent.workflow.nodes.StateData.plus;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.AnalystAgent.Recommendation;
import com.customercompass.api.agent.agents.ReviewerAgent;
import com.customercompass.api.agent.agents.ReviewerAgent.Review;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.Evidence;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code review}: the {@link ReviewerAgent} checks the proposal. Code adds two rules no
 * model can waive: a citation that does not exist, and no citation at all, both send it back.
 */
@AgentNode(AgentRole.REVIEWER)
@Component
public class ReviewNode implements GraphNode {

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    Recommendation recommendation =
        StateData.asRecommendation(
            state.<Map<String, Object>>value("recommendation").orElseThrow());
    List<Map<String, Object>> evidence =
        state.<List<Map<String, Object>>>value("evidence").orElseThrow();
    Set<String> labels =
        evidence.stream().map(item -> (String) item.get("label")).collect(Collectors.toSet());
    ctx.spend();
    long started = System.nanoTime();
    ReviewerAgent.Reply reply =
        ReviewerAgent.run(ctx.llm, Evidence.evidenceText(evidence), recommendation);
    ctx.noteCall("reviewer", reply.result());
    Review verdict = reply.review();
    List<String> unknown = ReviewerAgent.unknownCitations(recommendation, labels);
    if (!unknown.isEmpty()) {
      verdict =
          new Review(
              "revise",
              plus(
                  verdict.reasons(),
                  "Cited evidence that does not exist: " + String.join(", ", unknown)));
    } else if (recommendation.evidence().isEmpty()) {
      verdict = new Review("revise", plus(verdict.reasons(), "No evidence was cited."));
    }
    ctx.trace.record(
        "agent",
        "Reviewer agent",
        recommendation.action(),
        verdict.verdict() + ": " + String.join("; ", verdict.reasons()),
        started);
    return Map.of("review", Map.of("verdict", verdict.verdict(), "reasons", verdict.reasons()));
  }
}
