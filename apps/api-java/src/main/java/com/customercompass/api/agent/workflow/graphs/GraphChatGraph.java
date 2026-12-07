package com.customercompass.api.agent.workflow.graphs;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.NodeRunner;
import com.customercompass.api.agent.workflow.nodes.graphchat.AnswerFromGraphNode;
import com.customercompass.api.agent.workflow.nodes.graphchat.ExpandGraphNode;
import com.customercompass.api.agent.workflow.nodes.graphchat.GuardQuestionNode;
import com.customercompass.api.agent.workflow.nodes.graphchat.RetrieveChunksNode;
import java.util.Map;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.springframework.stereotype.Component;

/**
 * The Graph RAG chat as a graph (the Python edition's {@code graph_chat_graph}, ADR 0057). This
 * class is the only place that says how the nodes are wired:
 *
 * <pre>guard -> retrieve -> expand -> answer
 *                  \-- (no chunks) --^</pre>
 *
 * <ul>
 *   <li>{@code retrieve}: the best chunks from Qdrant, with the existing search (unchanged);
 *   <li>{@code expand}: the entities those chunks mention and the relations around them, from
 *       Neo4j; fails open;
 *   <li>{@code answer}: one model call over the numbered sources (chunks, then graph relations).
 * </ul>
 *
 * The strings given to {@code addNode} are the node names in logs and traces and never change. The
 * graph is compiled per run because the nodes run inside that run's {@link RunContext}.
 */
@Component
public class GraphChatGraph {

  private final GuardQuestionNode guard;
  private final RetrieveChunksNode retrieve;
  private final ExpandGraphNode expand;
  private final AnswerFromGraphNode answer;

  public GraphChatGraph(
      GuardQuestionNode guard,
      RetrieveChunksNode retrieve,
      ExpandGraphNode expand,
      AnswerFromGraphNode answer) {
    this.guard = guard;
    this.retrieve = retrieve;
    this.expand = expand;
    this.answer = answer;
  }

  /** Wires the nodes. */
  public CompiledGraph<FlowState> build(RunContext ctx) throws GraphStateException {
    var graph = new StateGraph<>(FlowState::new);
    NodeRunner.add(graph, "guard", guard, ctx);
    NodeRunner.add(graph, "retrieve", retrieve, ctx);
    NodeRunner.add(graph, "expand", expand, ctx);
    NodeRunner.add(graph, "answer", answer, ctx);

    graph.addEdge(StateGraph.START, "guard");
    graph.addEdge("guard", "retrieve");
    graph.addConditionalEdges(
        "retrieve",
        edge_async(RetrieveChunksNode::after),
        Map.of("expand", "expand", "answer", "answer"));
    graph.addEdge("expand", "answer");
    graph.addEdge("answer", StateGraph.END);
    return graph.compile();
  }
}
