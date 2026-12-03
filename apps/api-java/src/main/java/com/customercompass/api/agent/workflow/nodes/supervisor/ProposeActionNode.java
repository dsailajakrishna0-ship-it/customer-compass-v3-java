package com.customercompass.api.agent.workflow.nodes.supervisor;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import com.customercompass.api.agent.workflow.nodes.accountreview.AnalyzeNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.PrepareRevisionNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code analyst}: the specialist that proposes (or, after a "revise", proposes again
 * with the reviewer's reasons). It runs the account-review graph's {@link AnalyzeNode}, which calls
 * the analyst agent; the graph's name for this node is {@code analyst}, the class is not.
 */
@AgentNode(AgentRole.ANALYST)
@Component
public class ProposeActionNode implements GraphNode {

  private final PrepareRevisionNode prepareRevision;
  private final AnalyzeNode analyze;

  public ProposeActionNode(PrepareRevisionNode prepareRevision, AnalyzeNode analyze) {
    this.prepareRevision = prepareRevision;
    this.analyze = analyze;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    var update = new LinkedHashMap<String, Object>();
    FlowState current = state;
    if (state.value("recommendation").isPresent()) {
      // revisions + 1 and the reviewer's reasons
      update.putAll(prepareRevision.apply(state, ctx));
      current = new FlowState(SupervisorRules.merge(state, update));
    }
    update.putAll(analyze.apply(current, ctx));
    update.put("rec_version", SupervisorRules.intOf(state, "rec_version", 0) + 1);
    update.put("ran", SupervisorRules.counted(state, "analyst"));
    return update;
  }
}
