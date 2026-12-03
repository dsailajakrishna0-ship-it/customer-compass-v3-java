package com.customercompass.api.agent.workflow.nodes.supervisor;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import com.customercompass.api.agent.workflow.nodes.accountreview.ClassifyNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.GatherEvidenceNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code crm_facts}: identify the customer and load its facts, deals and interactions.
 * It is the account-review graph's {@link ClassifyNode} and {@link GatherEvidenceNode} run one
 * after the other (no agent).
 */
@PlainNode
@Component
public class LoadCrmFactsNode implements GraphNode {

  private final ClassifyNode classify;
  private final GatherEvidenceNode gatherEvidence;

  public LoadCrmFactsNode(ClassifyNode classify, GatherEvidenceNode gatherEvidence) {
    this.classify = classify;
    this.gatherEvidence = gatherEvidence;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    var update = new LinkedHashMap<String, Object>(classify.apply(state, ctx));
    if (SupervisorRules.isAnswerMode(state)) {
      update.put("status", "completed"); // no customer named is fine for a plain question
    }
    if (update.containsKey("company")) {
      var after = new FlowState(SupervisorRules.merge(state, update));
      update.putAll(gatherEvidence.apply(after, ctx));
    }
    update.put("ran", SupervisorRules.counted(state, "crm_facts"));
    return update;
  }
}
