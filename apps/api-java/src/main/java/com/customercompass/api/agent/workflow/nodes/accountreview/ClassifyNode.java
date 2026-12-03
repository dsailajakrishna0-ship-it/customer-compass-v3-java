package com.customercompass.api.agent.workflow.nodes.accountreview;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.Evidence;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.crm.CompanySummary.CompanyRef;
import com.customercompass.api.crm.CrmFacts;
import com.customercompass.api.guard.InputGuard;
import com.customercompass.api.guard.PromptGuard;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Graph node {@code classify}: find which CRM company the request is about (no agent). */
@PlainNode
@Component
public class ClassifyNode implements GraphNode {

  private final CrmFacts facts;
  private final InputGuard inputGuard;

  public ClassifyNode(CrmFacts facts, InputGuard inputGuard) {
    this.facts = facts;
    this.inputGuard = inputGuard;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    long started = System.nanoTime();
    String message = state.<String>value("message").orElseThrow();
    // The request is guarded first; the company is found in the cleaned text.
    PromptGuard.Finding question = inputGuard.guard(message);
    CompanyRef company = CompanyRef.findMentioned(question.neutralizedText(), facts.companies());
    ctx.trace.record(
        "code",
        "identify_company",
        message,
        company == null ? "no company found" : company.name(),
        started,
        company == null ? "error" : "ok");
    List<Map<String, Object>> events = Evidence.eventsOf(question, "user_input");
    if (company == null) {
      return Map.of("status", "company_not_found", "events", events);
    }
    return Map.of(
        "company",
        Map.of("id", company.id(), "name", company.name()),
        "status",
        "completed",
        "company_names",
        facts.companies().stream().map(CompanyRef::name).toList(),
        "events",
        events);
  }
}
