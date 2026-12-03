package com.customercompass.api.agent.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunBudget;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.supervisor.SupervisorProperties;
import com.customercompass.api.agent.workflow.graphs.AccountReviewGraph;
import com.customercompass.api.agent.workflow.graphs.ApprovalGraph;
import com.customercompass.api.agent.workflow.graphs.SupervisorGraph;
import com.customercompass.api.agent.workflow.nodes.accountreview.AnalyzeNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.ClassifyNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.DraftNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.GatherEvidenceNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.PrepareRevisionNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.ReviewNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.SearchDocumentsNode;
import com.customercompass.api.agent.workflow.nodes.approval.HumanApprovalNode;
import com.customercompass.api.agent.workflow.nodes.approval.WriteNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.AnswerQuestionNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.CheckProposalNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ChooseNextNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.DraftNoteNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.LoadCrmFactsNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ProposeActionNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ResearchNode;
import java.time.Clock;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphRepresentation;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The shape of the three graphs, pinned: which node names and which edges. The node name strings
 * (the first argument of {@code addNode}) are written into Postgres checkpoints of paused runs and
 * appear in traces, in API responses and in tests, so a refactor must not change one. These are the
 * node and edge sets of the graphs before the agents, nodes and graphs were split into classes (ADR
 * 0055), read from the graphs themselves as Mermaid. No model; the approval graph needs a Postgres
 * for its saver, so this uses one throw-away container.
 */
@Testcontainers
class GraphShapeTests {

  @Container static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.11-alpine");

  private static final Pattern NODE = Pattern.compile("^\\s(\\w+)\\(\"(\\w+)\"\\)$");
  private static final Pattern EDGE =
      Pattern.compile("^\\s(\\w+):::\\w+ (-->|-\\.->(?:\\|\\w+\\|)?) (\\w+):::\\w+$");

  private static final AgentProperties LIMITS = new AgentProperties(8, 180, 1);

  private static RunContext context() {
    return new RunContext(null, LIMITS, new RunBudget(LIMITS, Clock.systemUTC()));
  }

  /** The node names, and the edges as {@code from --> to} or {@code from -.->|label| to}. */
  private static Set<String> shapeOf(CompiledGraph<FlowState> graph) {
    String mermaid =
        graph.stateGraph.getGraph(GraphRepresentation.Type.MERMAID, "shape", true).content();
    var shape = new TreeSet<String>();
    for (String line : mermaid.split("\n")) {
      String text = line.replace("\t", " ");
      Matcher node = NODE.matcher(text);
      if (node.matches()) {
        shape.add("node " + node.group(2));
      }
      Matcher edge = EDGE.matcher(text);
      if (edge.matches()) {
        shape.add("edge " + edge.group(1) + " " + edge.group(2) + " " + edge.group(3));
      }
    }
    return shape;
  }

  @Test
  void theAccountReviewGraphHasTheSameNodesAndEdgesAsBefore() throws Exception {
    var graph =
        new AccountReviewGraph(
                new ClassifyNode(null, null),
                new GatherEvidenceNode(null, null),
                new SearchDocumentsNode(null),
                new AnalyzeNode(),
                new ReviewNode(),
                new PrepareRevisionNode(),
                new DraftNode(null))
            .build(context());

    assertThat(shapeOf(graph))
        .containsExactlyInAnyOrder(
            "node classify",
            "node evidence",
            "node documents",
            "node analyze",
            "node review",
            "node prepare_revision",
            "node draft",
            "edge __START__ --> classify",
            "edge classify -.-> condition1",
            "edge condition1 -.->|end| __END__",
            "edge condition1 -.-> evidence",
            "edge evidence --> documents",
            "edge documents --> analyze",
            "edge analyze --> review",
            "edge review -.-> condition2",
            "edge condition2 -.-> draft",
            "edge condition2 -.->|revise| prepare_revision",
            "edge prepare_revision --> analyze",
            "edge draft --> __END__");
  }

  @Test
  void theSupervisorGraphHasTheSameNodesAndEdgesAsBefore() throws Exception {
    var classify = new ClassifyNode(null, null);
    var gather = new GatherEvidenceNode(null, null);
    var analyze = new AnalyzeNode();
    var review = new ReviewNode();
    var draft = new DraftNode(null);
    var graph =
        new SupervisorGraph(
                new ChooseNextNode(LIMITS, new SupervisorProperties(10)),
                new LoadCrmFactsNode(classify, gather),
                new ResearchNode(null, null),
                new ProposeActionNode(new PrepareRevisionNode(), analyze),
                new CheckProposalNode(review),
                new DraftNoteNode(draft),
                new AnswerQuestionNode(null))
            .build(context());

    var expected = new TreeSet<String>();
    for (String name :
        new String[] {
          "supervisor", "crm_facts", "researcher", "analyst", "reviewer", "drafter", "answerer"
        }) {
      expected.add("node " + name);
    }
    expected.add("edge __START__ --> supervisor");
    expected.add("edge supervisor -.-> condition1");
    expected.add("edge condition1 -.->|FINISH| __END__");
    for (String name :
        new String[] {"crm_facts", "researcher", "analyst", "reviewer", "drafter", "answerer"}) {
      expected.add("edge condition1 -.-> " + name);
      expected.add("edge " + name + " --> supervisor");
    }
    assertThat(shapeOf(graph)).isEqualTo(expected);
  }

  @Test
  void theApprovalGraphHasTheSameNodesAndEdgesAsBefore() {
    var dataSource = new org.postgresql.ds.PGSimpleDataSource();
    dataSource.setUrl(postgres.getJdbcUrl());
    dataSource.setUser(postgres.getUsername());
    dataSource.setPassword(postgres.getPassword());

    var graph = new ApprovalGraph(new HumanApprovalNode(), new WriteNode(null), dataSource).build();

    assertThat(shapeOf(graph))
        .containsExactlyInAnyOrder(
            "node human_approval",
            "node write",
            "edge __START__ --> human_approval",
            "edge human_approval -.-> condition1",
            "edge condition1 -.->|end| __END__",
            "edge condition1 -.-> write",
            "edge write --> __END__");
  }
}
