package com.customercompass.api.agent.workflow.nodes.approval;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.mcp.server.CrmTools;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code write}: the only node that changes anything. It creates the task the user
 * approved, and it runs only when the user said yes (no agent).
 */
@PlainNode
@Component
public class WriteNode implements GraphNode {

  private final CrmTools tools;

  public WriteNode(CrmTools tools) {
    this.tools = tools;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    String company = (String) state.<Map<String, Object>>value("company").orElseThrow().get("name");
    String note = state.<String>value("task_note").orElseThrow();
    return Map.of("result", tools.createFollowupTask(company, note, true));
  }
}
