package com.customercompass.api.agent.workflow.nodes.approval;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code human_approval}: the run stops <em>before</em> this node and is saved in
 * Postgres; it only carries the user's answer (the {@code approved} flag, set when the run is
 * resumed) through to the edge that follows. It changes nothing itself (no agent).
 */
@PlainNode
@Component
public class HumanApprovalNode implements GraphNode {

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    return Map.of();
  }
}
