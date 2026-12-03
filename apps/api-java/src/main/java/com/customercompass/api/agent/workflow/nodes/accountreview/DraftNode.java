package com.customercompass.api.agent.workflow.nodes.accountreview;

import static com.customercompass.api.agent.workflow.nodes.Evidence.eventsOf;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.AnalystAgent.Recommendation;
import com.customercompass.api.agent.agents.TaskDrafterAgent;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.guard.PromptGuard;
import com.customercompass.api.guard.SecurityAudit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code draft}: the {@link TaskDrafterAgent} writes the follow-up note the user will be
 * asked to confirm. The output guard then scans every text the user will see (the same leak and
 * cross-customer scan the chat routes use), and the detections of the whole run are written to the
 * audit log here.
 */
@AgentNode(AgentRole.TASK_DRAFTER)
@Component
public class DraftNode implements GraphNode {

  private static final Logger log = LoggerFactory.getLogger(DraftNode.class);

  private final SecurityAudit audit;

  public DraftNode(SecurityAudit audit) {
    this.audit = audit;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    Recommendation recommendation =
        StateData.asRecommendation(
            state.<Map<String, Object>>value("recommendation").orElseThrow());
    ctx.spend();
    long started = System.nanoTime();
    TaskDrafterAgent.Reply reply = TaskDrafterAgent.run(ctx.llm, recommendation);
    ctx.noteCall("task_drafter", reply.result());
    ctx.trace.record("agent", "Task Drafter agent", recommendation.action(), reply.note(), started);

    String company = (String) state.<Map<String, Object>>value("company").orElseThrow().get("name");
    List<String> names = state.<List<String>>value("company_names").orElse(List.of());
    PromptGuard.Finding action = PromptGuard.scanOutput(recommendation.action(), company, names);
    PromptGuard.Finding rationale =
        PromptGuard.scanOutput(recommendation.rationale(), company, names);
    PromptGuard.Finding note = PromptGuard.scanOutput(reply.note(), company, names);
    var all = new ArrayList<>(state.<List<Map<String, Object>>>value("events").orElse(List.of()));
    all.addAll(eventsOf(action, "output: recommendation"));
    all.addAll(eventsOf(rationale, "output: rationale"));
    all.addAll(eventsOf(note, "output: task note"));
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
      log.warn("prompt_guard_flagged agent {}", reasons);
      audit.record("agent", events);
    }
    var guarded =
        new LinkedHashMap<String, Object>(
            state.<Map<String, Object>>value("recommendation").orElseThrow());
    guarded.put("action", action.neutralizedText());
    guarded.put("rationale", rationale.neutralizedText());
    var flagged = new LinkedHashMap<String, Object>();
    flagged.put("flagged", !reasons.isEmpty());
    flagged.put("reasons", reasons);
    return Map.of(
        "task_note", note.neutralizedText(), "recommendation", guarded, "flagged", flagged);
  }
}
