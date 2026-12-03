package com.customercompass.api.agent.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.NodeInfo;
import com.customercompass.api.agent.runtime.RunBudget;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.NodeRunner;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.AnalyzeNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.ClassifyNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ChooseNextNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ProposeActionNode;
import com.customercompass.api.observability.Tracing;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * What the node runner adds to a node run (log line, span attributes) and what it must not change
 * (the node's result, the failure, the trace step fields). No Spring, no database, no model.
 */
class NodeRunnerTests {

  private static final AgentProperties LIMITS = new AgentProperties(8, 180, 1);

  @PlainNode
  static class PlainStep implements GraphNode {
    @Override
    public Map<String, Object> apply(FlowState state, RunContext ctx) {
      ctx.trace.record("code", "step", "in", "out", System.nanoTime());
      return Map.of("k", "v");
    }
  }

  @AgentNode(AgentRole.REVIEWER)
  static class AgentStep implements GraphNode {
    @Override
    public Map<String, Object> apply(FlowState state, RunContext ctx) {
      ctx.trace.record("agent", "Reviewer agent", "in", "out", System.nanoTime());
      return Map.of("verdict", "approve");
    }
  }

  @PlainNode
  static class FailingStep implements GraphNode {
    @Override
    public Map<String, Object> apply(FlowState state, RunContext ctx) {
      throw new IllegalStateException("boom");
    }
  }

  static class UnmarkedStep implements GraphNode {
    @Override
    public Map<String, Object> apply(FlowState state, RunContext ctx) {
      return Map.of();
    }
  }

  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private final Logger nodeLog = (Logger) LoggerFactory.getLogger("agent.node");
  private InMemorySpanExporter exporter;

  @BeforeEach
  void listen() {
    logs.start();
    nodeLog.addAppender(logs);
    exporter = InMemorySpanExporter.create();
    Tracing.install(exporter, "test", false);
  }

  @AfterEach
  void stop() {
    nodeLog.detachAppender(logs);
    Tracing.shutdown();
  }

  private static RunContext context() {
    return new RunContext(null, LIMITS, new RunBudget(LIMITS, Clock.systemUTC()));
  }

  private List<String> lines() {
    return logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
  }

  // ------------------------------------------------------------------ what the markers say

  @Test
  void theMarkersGiveTheKindTheAgentRoleAndTheGraphName() {
    assertThat(NodeRunner.infoOf(AnalyzeNode.class, "analyze"))
        .isEqualTo(new NodeInfo("AnalyzeNode", "agent", "analyst", "analyze"));
    assertThat(NodeRunner.infoOf(ClassifyNode.class, "classify"))
        .isEqualTo(new NodeInfo("ClassifyNode", "plain", "", "classify"));
    // the supervisor team's analyst step is a different class from the graph name "analyst"
    assertThat(NodeRunner.infoOf(ProposeActionNode.class, "analyst"))
        .isEqualTo(new NodeInfo("ProposeActionNode", "agent", "analyst", "analyst"));
    assertThat(NodeRunner.infoOf(ChooseNextNode.class, "supervisor").agentRole())
        .isEqualTo("supervisor");
    assertThat(NodeRunner.infoOf(UnmarkedStep.class, "x").kind()).isEqualTo("unmarked");
  }

  // ------------------------------------------------------------------ the log line

  @Test
  void everyNodeRunWritesOneLogLineWithClassKindRoleGraphNameStatusAndDuration() {
    NodeRunner.run(context(), "review", new AgentStep(), new FlowState(Map.of()));
    NodeRunner.run(context(), "classify", new PlainStep(), new FlowState(Map.of()));

    assertThat(lines()).hasSize(2);
    assertThat(lines().get(0))
        .startsWith(
            "node_run node_class=AgentStep node_kind=agent agent_role=reviewer graph_node=review"
                + " status=ok duration_ms=");
    assertThat(lines().get(1))
        .startsWith(
            "node_run node_class=PlainStep node_kind=plain agent_role=- graph_node=classify"
                + " status=ok duration_ms=");
  }

  @Test
  void aFailingNodeIsLoggedAsAnErrorAndTheSameFailureIsThrown() {
    var ctx = context();

    assertThatThrownBy(
            () -> NodeRunner.run(ctx, "draft", new FailingStep(), new FlowState(Map.of())))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("boom");

    assertThat(lines()).hasSize(1);
    assertThat(lines().get(0)).contains("graph_node=draft status=error");
  }

  @Test
  void aNodeWithoutAContextIsLoggedToo() {
    // the approval graph runs in a later request, with no run context
    NodeRunner.run(null, "write", new PlainStep2(), new FlowState(Map.of()));
    assertThat(lines()).singleElement().asString().contains("graph_node=write status=ok");
  }

  @PlainNode
  static class PlainStep2 implements GraphNode {
    @Override
    public Map<String, Object> apply(FlowState state, RunContext ctx) {
      return Map.of();
    }
  }

  // ------------------------------------------------------------------ the span attributes

  private static String text(SpanData span, String key) {
    return span.getAttributes().get(AttributeKey.stringKey(key));
  }

  @Test
  void theStepsANodeRecordsCarryItsClassKindRoleAndGraphName() {
    var ctx = context();

    NodeRunner.run(ctx, "review", new AgentStep(), new FlowState(Map.of()));

    SpanData span = exporter.getFinishedSpanItems().get(0);
    assertThat(span.getName()).isEqualTo("agent.Reviewer agent");
    assertThat(text(span, "agent.node.class")).isEqualTo("AgentStep");
    assertThat(text(span, "agent.node.kind")).isEqualTo("agent");
    assertThat(text(span, "agent.node.agent_role")).isEqualTo("reviewer");
    assertThat(text(span, "agent.node.graph_name")).isEqualTo("review");
  }

  @Test
  void aStepRecordedOutsideANodeCarriesNoNodeAttributes() {
    var ctx = context();
    NodeRunner.run(ctx, "classify", new PlainStep(), new FlowState(Map.of()));

    ctx.trace.record("gate", "awaiting_user_confirmation", "in", "out", System.nanoTime());

    SpanData gate = exporter.getFinishedSpanItems().get(1);
    assertThat(gate.getName()).isEqualTo("gate.awaiting_user_confirmation");
    assertThat(text(gate, "agent.node.class")).isNull();
    assertThat(text(exporter.getFinishedSpanItems().get(0), "agent.node.kind")).isEqualTo("plain");
  }

  // ------------------------------------------------------------------ what must not change

  @Test
  void theNodesResultAndTheTraceStepFieldsAreUntouched() {
    var ctx = context();

    Map<String, Object> result =
        NodeRunner.run(ctx, "review", new AgentStep(), new FlowState(Map.of()));

    assertThat(result).isEqualTo(Map.of("verdict", "approve"));
    assertThat(ctx.trace.toList()).hasSize(1);
    assertThat(ctx.trace.toList().get(0).keySet())
        .containsExactly(
            "index", "kind", "name", "input_summary", "output_summary", "status", "duration_ms");
  }
}
