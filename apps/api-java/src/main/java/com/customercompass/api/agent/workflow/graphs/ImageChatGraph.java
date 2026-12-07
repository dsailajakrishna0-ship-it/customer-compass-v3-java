package com.customercompass.api.agent.workflow.graphs;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.NodeRunner;
import com.customercompass.api.agent.workflow.nodes.imagechat.AnswerFromImagesNode;
import com.customercompass.api.agent.workflow.nodes.imagechat.GuardImageQuestionNode;
import com.customercompass.api.agent.workflow.nodes.imagechat.LookAtImagesNode;
import com.customercompass.api.agent.workflow.nodes.imagechat.RetrieveWithImagesNode;
import java.util.Map;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.springframework.stereotype.Component;

/**
 * The Multimodal RAG chat as a graph (the Python edition's {@code image_chat_graph}, ADR 0058).
 * This class is the only place that says how the nodes are wired:
 *
 * <pre>guard -> retrieve -> look -> answer
 *                  \-- (no picture found) --^</pre>
 *
 * <ul>
 *   <li>{@code retrieve}: the best document chunks (the existing search, unchanged) and the best
 *       picture captions, from the collection the pictures were ingested into; the image search
 *       fails open;
 *   <li>{@code look}: a vision model reads the best one or two pictures again with the question;
 *       skipped when no picture was found, and failing open;
 *   <li>{@code answer}: one text model call over the numbered sources (chunks, then pictures with
 *       their captions and readings).
 * </ul>
 *
 * The strings given to {@code addNode} are the node names in logs and traces and never change. The
 * graph is compiled per run because the nodes run inside that run's {@link RunContext}.
 */
@Component
public class ImageChatGraph {

  private final GuardImageQuestionNode guard;
  private final RetrieveWithImagesNode retrieve;
  private final LookAtImagesNode look;
  private final AnswerFromImagesNode answer;

  public ImageChatGraph(
      GuardImageQuestionNode guard,
      RetrieveWithImagesNode retrieve,
      LookAtImagesNode look,
      AnswerFromImagesNode answer) {
    this.guard = guard;
    this.retrieve = retrieve;
    this.look = look;
    this.answer = answer;
  }

  /** Wires the nodes. */
  public CompiledGraph<FlowState> build(RunContext ctx) throws GraphStateException {
    var graph = new StateGraph<>(FlowState::new);
    NodeRunner.add(graph, "guard", guard, ctx);
    NodeRunner.add(graph, "retrieve", retrieve, ctx);
    NodeRunner.add(graph, "look", look, ctx);
    NodeRunner.add(graph, "answer", answer, ctx);

    graph.addEdge(StateGraph.START, "guard");
    graph.addEdge("guard", "retrieve");
    graph.addConditionalEdges(
        "retrieve",
        edge_async(RetrieveWithImagesNode::after),
        Map.of("look", "look", "answer", "answer"));
    graph.addEdge("look", "answer");
    graph.addEdge("answer", StateGraph.END);
    return graph.compile();
  }
}
