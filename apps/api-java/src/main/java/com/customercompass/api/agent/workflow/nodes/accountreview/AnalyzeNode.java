package com.customercompass.api.agent.workflow.nodes.accountreview;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.AnalystAgent;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.Evidence;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code analyze}: the {@link AnalystAgent} proposes a next action (again, with the
 * reviewer's reasons, on a revision).
 */
@AgentNode(AgentRole.ANALYST)
@Component
public class AnalyzeNode implements GraphNode {

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    int revisions = state.<Integer>value("revisions").orElse(0);
    List<Map<String, Object>> evidence =
        state.<List<Map<String, Object>>>value("evidence").orElseThrow();
    ctx.spend();
    long started = System.nanoTime();
    AnalystAgent.Reply reply =
        AnalystAgent.run(
            ctx.llm,
            Evidence.evidenceText(evidence),
            state.<List<String>>value("feedback").orElse(null));
    ctx.noteCall("analyst", reply.result());
    ctx.trace.record(
        "agent",
        "Analyst agent" + (revisions > 0 ? " (revision)" : ""),
        evidence.size() + " evidence item(s)",
        reply.recommendation().action(),
        started);
    return Map.of("recommendation", StateData.asMap(reply.recommendation()));
  }
}
