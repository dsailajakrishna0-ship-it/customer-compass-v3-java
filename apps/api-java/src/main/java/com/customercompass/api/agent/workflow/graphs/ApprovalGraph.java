package com.customercompass.api.agent.workflow.graphs;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.workflow.nodes.NodeRunner;
import com.customercompass.api.agent.workflow.nodes.approval.HumanApprovalNode;
import com.customercompass.api.agent.workflow.nodes.approval.WriteNode;
import java.util.Map;
import javax.sql.DataSource;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.checkpoint.PostgresSaver;
import org.bsc.langgraph4j.serializer.std.ObjectStreamStateSerializer;
import org.springframework.stereotype.Component;

/**
 * The human-approval graph (the Python edition's second small graph): {@code human_approval} then,
 * only when the user said yes, {@code write}. A run that reaches it stops before {@code
 * human_approval} and is saved in Postgres, so it survives an API restart; {@code /agent/confirm}
 * later resumes it. It is a second small graph because the id a paused run is saved under comes
 * from the drafted note, which does not exist until the first graph has run (ADR 0012).
 *
 * <p>Unlike the other two graphs it is compiled once, with a Postgres saver, not per run. Its node
 * names are in the saved checkpoints of paused runs, so they must never change.
 */
@Component
public class ApprovalGraph {

  private final HumanApprovalNode humanApproval;
  private final WriteNode write;
  private final DataSource dataSource;

  public ApprovalGraph(HumanApprovalNode humanApproval, WriteNode write, DataSource dataSource) {
    this.humanApproval = humanApproval;
    this.write = write;
    this.dataSource = dataSource;
  }

  /** Builds the graph with its Postgres saver (creating the saver's tables on first use). */
  public CompiledGraph<FlowState> build() {
    try {
      PostgresSaver saver =
          PostgresSaver.builder()
              .datasource(dataSource)
              .createTables(true)
              .stateSerializer(new ObjectStreamStateSerializer<>(FlowState::new))
              .build();
      var gate = new StateGraph<>(FlowState::new);
      // The pause happens before this node; it only carries the user's answer through to the edge.
      NodeRunner.add(gate, "human_approval", humanApproval, null);
      NodeRunner.add(gate, "write", write, null);
      gate.addEdge(StateGraph.START, "human_approval");
      gate.addConditionalEdges(
          "human_approval",
          edge_async(
              state ->
                  Boolean.TRUE.equals(state.value("approved").orElse(false)) ? "write" : "end"),
          Map.of("write", "write", "end", StateGraph.END));
      gate.addEdge("write", StateGraph.END);
      return gate.compile(
          CompileConfig.builder()
              .checkpointSaver(saver)
              .interruptBefore("human_approval")
              .releaseThread(true) // a finished run is removed, so it can never be resumed twice
              .build());
    } catch (Exception e) {
      throw new IllegalStateException("The approval gate could not be set up.", e);
    }
  }
}
