package com.customercompass.api.agent.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Which node is running: its class, its kind ("agent" or "plain"), the agent role it plays (empty
 * for a plain node) and the name the graph gives it. It is only for debugging: it goes into one log
 * line per node run and into the attributes of the spans of the steps that node records. It is
 * never part of an API response or of the saved state.
 *
 * @param nodeClass the simple class name, for example {@code AnalyzeNode}
 * @param kind {@code agent} (the node calls one agent, so one model call) or {@code plain}
 * @param agentRole the agent's wire name (for example {@code analyst}), or empty for a plain node
 * @param graphNode the name the node has in its graph, for example {@code analyze}; this string is
 *     saved in checkpoints and traces, so it never changes
 */
public record NodeInfo(String nodeClass, String kind, String agentRole, String graphNode) {

  /** The span attributes of a step recorded by this node. */
  public Map<String, Object> spanAttributes() {
    var attributes = new LinkedHashMap<String, Object>();
    attributes.put("agent.node.class", nodeClass);
    attributes.put("agent.node.kind", kind);
    attributes.put("agent.node.agent_role", agentRole);
    attributes.put("agent.node.graph_name", graphNode);
    return attributes;
  }
}
