package com.customercompass.api.agent.workflow.nodes.supervisor;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.AnswererAgent;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.Evidence;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import com.customercompass.api.guard.PromptGuard;
import com.customercompass.api.guard.SecurityAudit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code answerer}: the {@link AnswererAgent} answers a plain question from the evidence
 * (the E3.2 extension). The code rule (an answer that cites no evidence label that exists is
 * replaced by the fixed "could not find" text) is in the agent's parser; the output guard scans
 * what is left.
 */
@AgentNode(AgentRole.ANSWERER)
@Component
public class AnswerQuestionNode implements GraphNode {

  private static final Logger log = LoggerFactory.getLogger(AnswerQuestionNode.class);

  private final SecurityAudit audit;

  public AnswerQuestionNode(SecurityAudit audit) {
    this.audit = audit;
  }

  @Override
  @SuppressWarnings("unchecked")
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    ctx.spend();
    long started = System.nanoTime();
    String question = state.<String>value("message").orElse("");
    var evidence = state.<List<Map<String, Object>>>value("evidence").orElse(List.of());
    var labels = new HashSet<String>();
    evidence.forEach(item -> labels.add(String.valueOf(item.get("label"))));
    AnswererAgent.Reply reply =
        AnswererAgent.run(ctx.llm, question, Evidence.evidenceText(evidence), labels);
    ctx.noteCall("answerer", reply.result());
    AnswererAgent.Answer answer = reply.answer();

    var company = state.<Map<String, Object>>value("company");
    List<String> names = state.<List<String>>value("company_names").orElse(List.of());
    PromptGuard.Finding output =
        PromptGuard.scanOutput(
            answer.text(), company.map(c -> (String) c.get("name")).orElse(null), names);
    var all = new ArrayList<>(state.<List<Map<String, Object>>>value("events").orElse(List.of()));
    all.addAll(Evidence.eventsOf(output, "output: answer"));
    var events = new ArrayList<PromptGuard.Event>();
    var reasons = new ArrayList<String>();
    for (Map<String, Object> e : all) {
      events.add(
          new PromptGuard.Event(
              (String) e.get("source"),
              (String) e.get("pattern"),
              (String) e.get("location"),
              (String) e.get("snippet")));
      reasons.add(e.get("pattern") + " (" + e.get("location") + ")");
    }
    if (!events.isEmpty()) {
      log.warn("prompt_guard_flagged supervise {}", reasons);
      audit.record("agent", events);
    }
    ctx.trace.record("agent", "Answerer agent", question, output.neutralizedText(), started);
    var flagged = new LinkedHashMap<String, Object>();
    flagged.put("flagged", !reasons.isEmpty());
    flagged.put("reasons", reasons);
    var update = new LinkedHashMap<String, Object>();
    update.put("answer", output.neutralizedText());
    update.put("cited", answer.cited());
    update.put("grounded", answer.grounded());
    update.put("flagged", flagged);
    update.put("ran", SupervisorRules.counted(state, "answerer"));
    return update;
  }
}
