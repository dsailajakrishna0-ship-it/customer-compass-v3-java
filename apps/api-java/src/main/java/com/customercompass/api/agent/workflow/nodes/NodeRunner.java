package com.customercompass.api.agent.workflow.nodes;

import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.NodeInfo;
import com.customercompass.api.agent.runtime.RunContext;
import java.util.Map;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Registers nodes in a graph and runs them. It adds no behaviour to a node: it calls it unchanged
 * (inside the run's tracing context, as before) and only adds the debugging information, which is
 * additive and never part of an API response:
 *
 * <ul>
 *   <li>one log line per node run, logger {@code agent.node}: {@code node_run
 *       node_class=AnalyzeNode node_kind=agent agent_role=analyst graph_node=analyze status=ok
 *       duration_ms=412};
 *   <li>the same fields as attributes of the spans of the steps the node records ({@code
 *       agent.node.class}, {@code agent.node.kind}, {@code agent.node.agent_role}, {@code
 *       agent.node.graph_name}).
 * </ul>
 */
public final class NodeRunner {

  private static final Logger log = LoggerFactory.getLogger("agent.node");

  private NodeRunner() {}

  /**
   * Adds {@code node} to {@code graph} under {@code graphNode}. Pass the run's context so the node
   * runs inside its tracing context; pass null for a graph that has none (the approval graph).
   */
  public static void add(
      StateGraph<FlowState> graph, String graphNode, GraphNode node, RunContext ctx)
      throws GraphStateException {
    if (ctx == null) {
      graph.addNode(graphNode, node_async(state -> run(null, graphNode, node, state)));
    } else {
      graph.addNode(
          graphNode, node_async(state -> ctx.within(() -> run(ctx, graphNode, node, state))));
    }
  }

  /** Runs one node, logging its run; any failure is rethrown unchanged. */
  public static Map<String, Object> run(
      RunContext ctx, String graphNode, GraphNode node, FlowState state) {
    NodeInfo info = infoOf(node.getClass(), graphNode);
    long started = System.nanoTime();
    String status = "ok";
    if (ctx != null) {
      ctx.trace.enterNode(info);
    }
    try {
      return node.apply(state, ctx);
    } catch (RuntimeException | Error e) {
      status = "error";
      throw e;
    } finally {
      if (ctx != null) {
        ctx.trace.enterNode(null);
      }
      log.info(
          "node_run node_class={} node_kind={} agent_role={} graph_node={} status={} duration_ms={}",
          info.nodeClass(),
          info.kind(),
          info.agentRole().isEmpty() ? "-" : info.agentRole(),
          info.graphNode(),
          status,
          (System.nanoTime() - started) / 1_000_000);
    }
  }

  /** What the markers on a node class say. A class with neither is reported as "unmarked". */
  public static NodeInfo infoOf(Class<?> nodeClass, String graphNode) {
    AgentNode agent = nodeClass.getAnnotation(AgentNode.class);
    if (agent != null) {
      return new NodeInfo(nodeClass.getSimpleName(), "agent", agent.value().wireName(), graphNode);
    }
    if (nodeClass.isAnnotationPresent(PlainNode.class)) {
      return new NodeInfo(nodeClass.getSimpleName(), "plain", "", graphNode);
    }
    return new NodeInfo(nodeClass.getSimpleName(), "unmarked", "", graphNode);
  }
}
