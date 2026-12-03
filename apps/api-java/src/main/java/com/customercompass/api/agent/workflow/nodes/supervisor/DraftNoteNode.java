package com.customercompass.api.agent.workflow.nodes.supervisor;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import com.customercompass.api.agent.workflow.nodes.accountreview.DraftNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code drafter}: the specialist that writes the follow-up note. It runs the
 * account-review graph's {@link DraftNode} (the task drafter agent, then the output guard).
 */
@AgentNode(AgentRole.TASK_DRAFTER)
@Component
public class DraftNoteNode implements GraphNode {

  private final DraftNode draft;

  public DraftNoteNode(DraftNode draft) {
    this.draft = draft;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    var update = new LinkedHashMap<String, Object>(draft.apply(state, ctx));
    update.put("ran", SupervisorRules.counted(state, "drafter"));
    return update;
  }
}
