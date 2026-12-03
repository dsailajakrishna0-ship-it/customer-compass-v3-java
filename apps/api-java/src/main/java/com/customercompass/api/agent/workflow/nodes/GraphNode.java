package com.customercompass.api.agent.workflow.nodes;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import java.util.Map;

/**
 * One step of a graph: it reads the run's state and returns only the pieces it changed. Every node
 * class implements this and carries exactly one marker, {@link AgentNode} or {@link PlainNode}.
 * Graphs register nodes under a name with {@link NodeRunner#add}; the name is saved in checkpoints
 * and traces and never changes.
 */
@FunctionalInterface
public interface GraphNode {

  /**
   * @param ctx the run's process-local helpers (model call, limits, trace); null for the approval
   *     graph, which runs in a later request than the run that started it
   */
  Map<String, Object> apply(FlowState state, RunContext ctx);
}
