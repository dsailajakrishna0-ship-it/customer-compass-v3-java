package com.customercompass.api.agent.workflow.graphs;

import static com.customercompass.api.agent.workflow.nodes.SupervisorRules.FINISH;
import static com.customercompass.api.agent.workflow.nodes.SupervisorRules.SPECIALISTS;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.NodeRunner;
import com.customercompass.api.agent.workflow.nodes.supervisor.AnswerQuestionNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.CheckProposalNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ChooseNextNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.DraftNoteNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.LoadCrmFactsNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ProposeActionNode;
import com.customercompass.api.agent.workflow.nodes.supervisor.ResearchNode;
import java.util.LinkedHashMap;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.StateGraph;
import org.springframework.stereotype.Component;

/**
 * The supervisor team as a graph (a Java-edition extension, ADR 0020): where the account-review
 * graph runs a fixed pipeline, here a supervisor decides, turn by turn, which specialist works
 * next, and every specialist hands control back:
 *
 * <pre>
 *   START -> supervisor -> crm_facts | researcher | analyst | reviewer | drafter | answerer -> supervisor ... -> END
 * </pre>
 *
 * The strings given to {@code addNode} are the names the specialists have in traces, in the
 * supervisor's own decisions and in tests, and they never change. The classes behind them are in
 * {@code workflow.nodes.supervisor}.
 *
 * <p>The graph is compiled per run because the nodes close over that run's {@link RunContext}.
 */
@Component
public class SupervisorGraph {

  private final ChooseNextNode chooseNext;
  private final LoadCrmFactsNode loadCrmFacts;
  private final ResearchNode research;
  private final ProposeActionNode proposeAction;
  private final CheckProposalNode checkProposal;
  private final DraftNoteNode draftNote;
  private final AnswerQuestionNode answerQuestion;

  public SupervisorGraph(
      ChooseNextNode chooseNext,
      LoadCrmFactsNode loadCrmFacts,
      ResearchNode research,
      ProposeActionNode proposeAction,
      CheckProposalNode checkProposal,
      DraftNoteNode draftNote,
      AnswerQuestionNode answerQuestion) {
    this.chooseNext = chooseNext;
    this.loadCrmFacts = loadCrmFacts;
    this.research = research;
    this.proposeAction = proposeAction;
    this.checkProposal = checkProposal;
    this.draftNote = draftNote;
    this.answerQuestion = answerQuestion;
  }

  /** Wires the supervisor and the specialists. */
  public CompiledGraph<FlowState> build(RunContext ctx) throws GraphStateException {
    var graph = new StateGraph<>(FlowState::new);
    NodeRunner.add(graph, "supervisor", chooseNext, ctx);
    NodeRunner.add(graph, "crm_facts", loadCrmFacts, ctx);
    NodeRunner.add(graph, "researcher", research, ctx);
    NodeRunner.add(graph, "analyst", proposeAction, ctx);
    NodeRunner.add(graph, "reviewer", checkProposal, ctx);
    NodeRunner.add(graph, "drafter", draftNote, ctx);
    NodeRunner.add(graph, "answerer", answerQuestion, ctx);

    graph.addEdge(StateGraph.START, "supervisor");
    var routes = new LinkedHashMap<String, String>();
    for (String name : SPECIALISTS) {
      routes.put(name, name);
    }
    routes.put(FINISH, StateGraph.END);
    graph.addConditionalEdges(
        "supervisor", edge_async(state -> state.<String>value("next").orElse(FINISH)), routes);
    for (String name : SPECIALISTS) {
      graph.addEdge(name, "supervisor"); // every specialist hands control back
    }
    return graph.compile();
  }
}
