package com.customercompass.api.agent.workflow.nodes.accountreview;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code prepare_revision}: the reviewer sent the proposal back, so count the revision
 * and hand the reviewer's reasons to the analyst (no agent).
 */
@PlainNode
@Component
public class PrepareRevisionNode implements GraphNode {

  @Override
  @SuppressWarnings("unchecked")
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    var reasons =
        (List<String>) state.<Map<String, Object>>value("review").orElseThrow().get("reasons");
    return Map.of(
        "revisions", state.<Integer>value("revisions").orElse(0) + 1, "feedback", reasons);
  }
}
