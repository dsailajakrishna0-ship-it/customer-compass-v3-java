package com.customercompass.api.agent.workflow.nodes.graphchat;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.graphrag.GraphExpander;
import com.customercompass.api.graphrag.GraphFact;
import com.customercompass.api.graphrag.GraphRagProperties;
import com.customercompass.api.graphrag.GraphSchema;
import com.customercompass.api.observability.Tracing;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code expand}: the relations around the things the best chunks mention (Neo4j). It
 * FAILS OPEN: if Neo4j cannot be reached or the query fails, the answer is written from the chunks
 * alone and the response says the graph was unavailable (never why in detail: a driver message can
 * carry an address).
 */
@PlainNode
@Component
public class ExpandGraphNode implements GraphNode {

  private static final Logger log = LoggerFactory.getLogger("com.customercompass.api.graphrag");

  private final GraphExpander expander;
  private final GraphRagProperties properties;

  public ExpandGraphNode(GraphExpander expander, GraphRagProperties properties) {
    this.expander = expander;
    this.properties = properties;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    int hops = properties.hops();
    List<String> keys =
        state.<List<Map<String, Object>>>value("found").orElse(List.of()).stream()
            .map(StateData::asChunk)
            .map(c -> GraphSchema.chunkKey(c.sourcePath(), c.chunkIndex()))
            .toList();
    try (var span =
        Tracing.span(
            "graph.expand",
            "retriever",
            Tracing.attrs("graph.hops", hops, "graph.chunks", keys.size()))) {
      try {
        List<GraphFact> facts = expander.expand(keys);
        String status = facts.isEmpty() ? "empty" : "ok";
        span.set(Tracing.attrs("graph.status", status, "graph.facts", facts.size()));
        return Map.of(
            "facts",
            facts.stream().map(StateData::asMap).toList(),
            "graph",
            Map.of("status", status, "hops", hops));
      } catch (RuntimeException e) {
        // fail open, whatever the graph side did
        log.warn("graph_expand_failed error={}", e.getClass().getSimpleName());
        span.set(Tracing.attrs("graph.status", "unavailable"));
        var graph = new LinkedHashMap<String, Object>();
        graph.put("status", "unavailable");
        graph.put("hops", hops);
        graph.put("reason", e.getClass().getSimpleName());
        return Map.of("facts", List.<Map<String, Object>>of(), "graph", graph);
      }
    }
  }
}
