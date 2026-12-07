package com.customercompass.api.agent.workflow.nodes.graphchat;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import com.customercompass.api.rag.retrieval.Retriever;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code retrieve}: the best chunks from Qdrant (the existing search, unchanged). Graph
 * RAG adds to this search; it never replaces it.
 */
@PlainNode
@Component
public class RetrieveChunksNode implements GraphNode {

  private final Retriever retriever;

  public RetrieveChunksNode(Retriever retriever) {
    this.retriever = retriever;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    List<RetrievedChunk> chunks = retriever.retrieve(state.<String>value("question").orElseThrow());
    return Map.of("found", chunks.stream().map(c -> StateData.asMap(c)).toList());
  }

  /** No chunks, nothing to expand from: go straight to the answer (it says nothing was found). */
  public static String after(FlowState state) {
    return state.<List<Map<String, Object>>>value("found").orElse(List.of()).isEmpty()
        ? "answer"
        : "expand";
  }
}
