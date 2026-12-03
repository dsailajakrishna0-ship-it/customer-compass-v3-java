package com.customercompass.api.agent.workflow.nodes.accountreview;

import static com.customercompass.api.agent.workflow.nodes.Evidence.addItem;
import static com.customercompass.api.agent.workflow.nodes.Evidence.addScanned;
import static com.customercompass.api.agent.workflow.nodes.Evidence.text;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.crm.CrmFacts;
import com.customercompass.api.mcp.server.CrmTools;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code evidence}: evidence steps 1 and 2, the CRM facts and deals (a tool), then the
 * recent interactions (code). No agent.
 */
@PlainNode
@Component
public class GatherEvidenceNode implements GraphNode {

  static final int MAX_DEALS = 3;
  static final int MAX_INTERACTIONS = 5;

  private final CrmFacts facts;
  private final CrmTools tools;

  public GatherEvidenceNode(CrmFacts facts, CrmTools tools) {
    this.facts = facts;
    this.tools = tools;
  }

  @Override
  @SuppressWarnings("unchecked")
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    Map<String, Object> company = state.<Map<String, Object>>value("company").orElseThrow();
    String name = (String) company.get("name");
    int companyId = (Integer) company.get("id");
    var items = new ArrayList<Map<String, Object>>();
    var events =
        new ArrayList<>(state.<List<Map<String, Object>>>value("events").orElse(List.of()));

    ctx.spend();
    long started = System.nanoTime();
    Map<String, Object> summary = tools.getCompanySummary(name);
    var view = (Map<String, Object>) summary.getOrDefault("company", Map.of());
    addItem(
        items,
        "CRM facts",
        "%s: industry %s, status %s, %s won / %s lost deals."
            .formatted(
                text(view.get("name")),
                text(view.get("industry")),
                text(view.get("relationshipStatus")),
                text(view.get("wonDealsCount")),
                text(view.get("lostDealsCount"))));
    var deals = (List<Map<String, Object>>) view.getOrDefault("openDeals", List.of());
    for (Map<String, Object> deal : deals.subList(0, Math.min(MAX_DEALS, deals.size()))) {
      addItem(
          items,
          "open deal",
          "%s, %s, expected close %s."
              .formatted(
                  text(deal.get("name")),
                  text(deal.get("amount")),
                  text(deal.get("expectedCloseDate"))));
    }
    ctx.trace.record(
        "tool", "get_company_summary", name, items.size() + " evidence item(s)", started);

    ctx.spend();
    started = System.nanoTime();
    int before = items.size();
    for (CrmFacts.Interaction interaction : facts.recentInteractions(companyId, MAX_INTERACTIONS)) {
      String date =
          interaction.occurredAt().length() >= 10
              ? interaction.occurredAt().substring(0, 10)
              : interaction.occurredAt();
      addScanned(
          items,
          events,
          interaction.interactionType() + " " + date,
          interaction.subject() + ": " + interaction.summary(),
          "interaction: " + interaction.subject());
    }
    ctx.trace.record(
        "code",
        "get_recent_interactions",
        name,
        (items.size() - before) + " interaction(s)",
        started);
    return Map.of("evidence", items, "events", events);
  }
}
