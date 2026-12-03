package com.customercompass.api.agent.workflow.nodes.supervisor;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.Evidence;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import com.customercompass.api.kb.KbChunk;
import com.customercompass.api.kb.KnowledgeBases;
import com.customercompass.api.kb.MultiSourceSearch;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code researcher}: search every knowledge base for background (the E1 extension);
 * chunks already in the evidence are skipped. No agent: the supervisor may only supply the search
 * words.
 */
@PlainNode
@Component
public class ResearchNode implements GraphNode {

  static final int RESEARCH_CHUNKS = 4;

  private final MultiSourceSearch search;
  private final KnowledgeBases bases;

  public ResearchNode(MultiSourceSearch search, KnowledgeBases bases) {
    this.search = search;
    this.bases = bases;
  }

  @Override
  @SuppressWarnings("unchecked")
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    ctx.spend();
    long started = System.nanoTime();
    String message = state.<String>value("message").orElse("");
    var items =
        new ArrayList<>(state.<List<Map<String, Object>>>value("evidence").orElse(List.of()));
    var events =
        new ArrayList<>(state.<List<Map<String, Object>>>value("events").orElse(List.of()));
    // a second visit looks for what the reviewer found missing
    String query = message;
    String chosen = state.<String>value("research_query").orElse("");
    var review = state.<Map<String, Object>>value("review");
    if (!chosen.isBlank()) {
      query = chosen; // the supervisor wrote its own search words
    } else if (review.isPresent()
        && review.get().get("reasons") instanceof List<?> reasons
        && !reasons.isEmpty()) {
      query = message + " " + String.join(" ", (List<String>) reasons);
    }
    List<KbChunk> found = search.searchAll(query, bases.all(), RESEARCH_CHUNKS);
    var existing = new HashSet<String>();
    items.forEach(item -> existing.add(String.valueOf(item.get("text"))));
    int added = 0;
    for (KbChunk kc : found) {
      String text = kc.chunk().content();
      if (existing.contains(text)) {
        continue;
      }
      String title = "[" + kc.knowledgeBase() + "] " + kc.chunk().documentTitle();
      Evidence.addScanned(items, events, "document: " + title, text, "document: " + title);
      added++;
    }
    ctx.trace.record(
        "tool",
        "search_knowledge_bases",
        query,
        added
            + " new chunk(s) from "
            + found.stream().map(KbChunk::knowledgeBase).distinct().toList(),
        started);
    return Map.of(
        "evidence", items, "events", events, "ran", SupervisorRules.counted(state, "researcher"));
  }
}
