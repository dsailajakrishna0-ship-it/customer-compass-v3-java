package com.customercompass.api.agent.workflow.nodes.accountreview;

import static com.customercompass.api.agent.workflow.nodes.Evidence.addScanned;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.mcp.server.CrmTools;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Graph node {@code documents}: evidence step 3, search the ingested documents (no agent). */
@PlainNode
@Component
public class SearchDocumentsNode implements GraphNode {

  static final int MAX_DOCS = 3;

  private final CrmTools tools;

  public SearchDocumentsNode(CrmTools tools) {
    this.tools = tools;
  }

  @Override
  @SuppressWarnings("unchecked")
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    String name = (String) state.<Map<String, Object>>value("company").orElseThrow().get("name");
    var items = new ArrayList<>(state.<List<Map<String, Object>>>value("evidence").orElseThrow());
    var events =
        new ArrayList<>(state.<List<Map<String, Object>>>value("events").orElse(List.of()));

    ctx.spend();
    long started = System.nanoTime();
    Map<String, Object> docs =
        tools.searchDocuments("recent history, requests and open issues", name);
    int before = items.size();
    var results = (List<Map<String, Object>>) docs.getOrDefault("results", List.of());
    for (Map<String, Object> doc : results.subList(0, Math.min(MAX_DOCS, results.size()))) {
      addScanned(
          items,
          events,
          "document: " + doc.get("title"),
          String.valueOf(doc.get("content")),
          "document: " + doc.get("title"));
    }
    ctx.trace.record(
        "tool", "search_documents", name, (items.size() - before) + " document chunk(s)", started);
    return Map.of("evidence", items, "events", events);
  }
}
