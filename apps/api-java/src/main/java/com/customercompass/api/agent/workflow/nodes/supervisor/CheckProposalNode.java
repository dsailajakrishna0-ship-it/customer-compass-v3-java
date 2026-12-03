package com.customercompass.api.agent.workflow.nodes.supervisor;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.SupervisorRules;
import com.customercompass.api.agent.workflow.nodes.accountreview.ReviewNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code reviewer}: the specialist that checks the proposal. It runs the account-review
 * graph's {@link ReviewNode} (the reviewer agent and the two code rules) and records which version
 * of the recommendation was reviewed.
 */
@AgentNode(AgentRole.REVIEWER)
@Component
public class CheckProposalNode implements GraphNode {

  private final ReviewNode review;

  public CheckProposalNode(ReviewNode review) {
    this.review = review;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    var update = new LinkedHashMap<String, Object>(review.apply(state, ctx));
    update.put("review_version", SupervisorRules.intOf(state, "rec_version", 0));
    update.put("ran", SupervisorRules.counted(state, "reviewer"));
    return update;
  }
}
