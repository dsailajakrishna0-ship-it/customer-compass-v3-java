package com.customercompass.api.agent.workflow.graphs;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.NodeRunner;
import com.customercompass.api.agent.workflow.nodes.accountreview.AnalyzeNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.ClassifyNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.DraftNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.GatherEvidenceNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.PrepareRevisionNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.ReviewNode;
import com.customercompass.api.agent.workflow.nodes.accountreview.SearchDocumentsNode;
import java.util.Map;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.springframework.stereotype.Component;

/**
 * The "Account Follow-up Recommender" as a graph (the Python edition's account-review graph, on
 * LangGraph4j). This class is the only place that says how the nodes are wired:
 *
 * <pre>classify -> evidence -> documents -> analyze &lt;-> review -> draft</pre>
 *
 * Each box is a node class in {@code workflow.nodes.accountreview}; the string given to {@code
 * addNode} is the node's name in checkpoints, traces and tests, and never changes. The edges,
 * including the one loop (the reviewer can send the analyst back, a bounded number of times), are
 * declared in {@link #build}, so the shape of the agent is visible in one place.
 *
 * <p>The graph is compiled per run because the nodes close over that run's {@link RunContext}.
 */
@Component
public class AccountReviewGraph {

  private final ClassifyNode classify;
  private final GatherEvidenceNode evidence;
  private final SearchDocumentsNode documents;
  private final AnalyzeNode analyze;
  private final ReviewNode review;
  private final PrepareRevisionNode prepareRevision;
  private final DraftNode draft;

  public AccountReviewGraph(
      ClassifyNode classify,
      GatherEvidenceNode evidence,
      SearchDocumentsNode documents,
      AnalyzeNode analyze,
      ReviewNode review,
      PrepareRevisionNode prepareRevision,
      DraftNode draft) {
    this.classify = classify;
    this.evidence = evidence;
    this.documents = documents;
    this.analyze = analyze;
    this.review = review;
    this.prepareRevision = prepareRevision;
    this.draft = draft;
  }

  /** Wires the nodes. */
  public CompiledGraph<FlowState> build(RunContext ctx) throws GraphStateException {
    var graph = new StateGraph<>(FlowState::new);
    NodeRunner.add(graph, "classify", classify, ctx);
    NodeRunner.add(graph, "evidence", evidence, ctx);
    NodeRunner.add(graph, "documents", documents, ctx);
    NodeRunner.add(graph, "analyze", analyze, ctx);
    NodeRunner.add(graph, "review", review, ctx);
    NodeRunner.add(graph, "prepare_revision", prepareRevision, ctx);
    NodeRunner.add(graph, "draft", draft, ctx);

    graph.addEdge(StateGraph.START, "classify");
    graph.addConditionalEdges(
        "classify",
        edge_async(state -> state.value("company").isPresent() ? "evidence" : "end"),
        Map.of("evidence", "evidence", "end", StateGraph.END));
    graph.addEdge("evidence", "documents");
    graph.addEdge("documents", "analyze");
    graph.addEdge("analyze", "review");
    graph.addConditionalEdges(
        "review",
        edge_async(state -> afterReview(state, ctx)),
        Map.of("draft", "draft", "revise", "prepare_revision"));
    graph.addEdge("prepare_revision", "analyze");
    graph.addEdge("draft", StateGraph.END);
    return graph.compile();
  }

  /** Approved, or out of revisions: go on. Otherwise send the analyst back with the reasons. */
  static String afterReview(FlowState state, RunContext ctx) {
    var review = state.<Map<String, Object>>value("review").orElseThrow();
    if ("approve".equals(review.get("verdict"))) {
      return "draft";
    }
    return state.<Integer>value("revisions").orElse(0) >= ctx.limits.maxRevisions()
        ? "draft"
        : "revise";
  }
}
