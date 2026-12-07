# Agents, nodes, graphs and runs: where they live and how to tell them apart

This is the map of `apps/api-java/src/main/java/com/customercompass/api/agent/`. It answers three questions a reader of the LangGraph4j code keeps asking:

1. **Which class is a node, which is an agent, which is the graph?**
2. **When a flow reads `analyst -> analyst`, which one is each?**
3. **Does an "agent" here make decisions, or does it only call a model with a prompt?**

The layout and names are decided in [ADR 0055](adr/0055-agents-nodes-graphs-layout.md). Behaviour did not change: the graph shapes, the prompts, the node names and every API response are the same. This is the Java twin of the Python edition's refactor (ADR 0048 there).

## The four things, and the suffix that names each

| Thing | What it is | Where it lives | Name | How to recognise it |
| --- | --- | --- | --- | --- |
| **Agent** | A role: one system prompt, one model call (through `LlmCall`) and a parser for the reply. It knows nothing about what runs before or after it. | `agent.agents` | `AnalystAgent`, entry point `AnalystAgent.run(...)` | suffix `Agent` |
| **Node** | One step of a graph: a class that reads the run's state and returns the part it changed. A node may run an agent, or may be plain code (a CRM lookup, a scan, a write). | `agent.workflow.nodes.<graph>`, one class per node | `AnalyzeNode`, method `apply(state, ctx)` | suffix `Node`, implements `GraphNode`, and exactly one marker: `@AgentNode(AgentRole.ANALYST)` or `@PlainNode` |
| **Graph** | The nodes joined by edges, compiled. It is the one place where the shape of a run is written down. | `agent.workflow.graphs` | `AccountReviewGraph`, method `build(ctx)` | suffix `Graph`; its constructor takes the node classes it wires |
| **Run** | The code around a graph: the per-run context, limits, timeout, the pause at the approval gate and the response shape. | `agent.workflow.runs` | `AccountReviewRun` | suffix `Run` |

Nothing about a Java class makes it a LangGraph4j node. A class becomes one only when a graph passes it to `addNode("name", ...)` (through `NodeRunner.add`). So the package, the suffix, the interface, the marker and a test all say it.

Controllers stay thin and keep the `Controller` suffix (`AgentController`, `SupervisorController`): they parse the request, bind the model and start a run.

## The call flow, in the repo's own names

```text
HTTP POST /api/v1/agent/recommend
  AgentController
    -> AccountReviewRun.recommend            builds the context, starts the graph, applies the time limit
      -> AccountReviewGraph.build(ctx)       the edges; node name strings are given here
        -> ClassifyNode -> GatherEvidenceNode -> SearchDocumentsNode      (plain nodes: code and tools)
        -> AnalyzeNode  -> AnalystAgent.run  -> LlmCall.call -> ModelGateway
        -> ReviewNode   -> ReviewerAgent.run -> LlmCall.call -> ModelGateway   (+ two code rules)
        -> PrepareRevisionNode                                              (the loop back to analyze)
        -> DraftNode    -> TaskDrafterAgent.run -> LlmCall.call -> ModelGateway (+ the output guard)
      -> ApprovalRun.pause                   saves the run in Postgres, stops before human_approval

HTTP POST /api/v1/agent/confirm
  AgentController
    -> ApprovalRun.resume                    sets the user's answer, continues the saved run
      -> ApprovalGraph (built once)          human_approval -> write (only on yes)
        -> HumanApprovalNode -> WriteNode -> CrmTools.createFollowupTask

HTTP POST /api/v1/agent/supervise
  SupervisorController
    -> SupervisorRun.run
      -> SupervisorGraph.build(ctx)          supervisor -> one specialist -> supervisor ... -> END
        -> ChooseNextNode  -> SupervisorAgent.run -> LlmCall.call -> ModelGateway   (when there is a choice)
        -> LoadCrmFactsNode | ResearchNode | ProposeActionNode | CheckProposalNode | DraftNoteNode | AnswerQuestionNode
      -> ApprovalRun.pause                   the same gate as /agent/recommend
```

`AgentController` is the only class that connects the agents to the gateway: it builds the `LlmCall` from `ModelGateway.generate`. Every agent calls the model only through that `LlmCall`; no node and no graph does.

## The tree

```text
agent/
  AgentController.java           POST /agent/recommend and /agent/confirm
  AgentIntent.java               "is this a task for the agent or a simple question?" (code, no model)
  AgentRequests.java             request parsing and validation
  supervisor/
    SupervisorController.java      POST /agent/supervise
    SupervisorProperties.java      supervisor.max-turns
  agents/                      the agents (a role + a prompt + a reply parser)
    AnalystAgent                 recommends ONE next action from the evidence
    ReviewerAgent                checks the proposal; verdict approve / revise; the grounding check
    TaskDrafterAgent             writes the follow-up note
    SupervisorAgent              proposes which specialist works next
    AnswererAgent                answers a plain question, citing the evidence
    ResponderAgent               answers from retrieved chunks, graph relations and picture captions (ADR 0057, 0058)
    VisionAgent                  reads one picture again with the question (Multimodal RAG, ADR 0058)
    AgentRole, LlmCall, AgentReplies   shared (not agents): the role enum, the model-call seam, JSON helpers
  runtime/                     infrastructure used by every run
    AgentProperties, RunBudget, BudgetExceededException   the limits (steps, time, revisions)
    Trace, NodeInfo              the user-visible trace; which node is running (for logs and spans)
    RunContext, FlowState        the per-run helpers and the saved state
    RunResponses                 response body, run span attributes, failure unwrapping
  workflow/
    graphs/
      AccountReviewGraph           classify -> evidence -> documents -> analyze <-> review -> draft
      SupervisorGraph              supervisor and six specialists
      ApprovalGraph                human_approval -> write (Postgres saver, pause before human_approval)
      GraphChatGraph               guard -> retrieve -> expand -> answer (Graph RAG, optional)
    nodes/
      AgentNode, PlainNode         the two markers
      GraphNode, NodeRunner        the node interface; registers nodes and writes the log line and span attributes
      Evidence, StateData, SupervisorRules   helpers the nodes share (not nodes)
      accountreview/               ClassifyNode, GatherEvidenceNode, SearchDocumentsNode, AnalyzeNode,
                                   ReviewNode, PrepareRevisionNode, DraftNode
      supervisor/                  ChooseNextNode, LoadCrmFactsNode, ResearchNode, ProposeActionNode,
                                   CheckProposalNode, DraftNoteNode, AnswerQuestionNode
      approval/                    HumanApprovalNode, WriteNode
      graphchat/                   GuardQuestionNode, RetrieveChunksNode, ExpandGraphNode, AnswerFromGraphNode
    runs/
      AccountReviewRun             recommend (the entry point), completed (the response)
      SupervisorRun                run
      ApprovalRun                  pause, resume, isPaused, threadId, declined
      GraphChatRun                 run (the Graph RAG chat)
```

What moved where: `Agents` became the `agents` package (one class per agent, the shared JSON helpers in `AgentReplies`); `AgentWorkflow` became `AccountReviewRun` + `AccountReviewGraph` + `workflow.nodes.accountreview`; `SupervisorWorkflow` became `SupervisorRun` + `SupervisorGraph` + `workflow.nodes.supervisor`; `ApprovalGate` became `ApprovalRun` + `ApprovalGraph` + `workflow.nodes.approval`; `control/*`, `Trace`, and the state and context classes moved into `runtime`.

## Names, and the graph names that are not Java names

Standard Java naming (PascalCase classes, lowercase packages, camelCase methods) **plus a role suffix**, so a name says which kind of thing it is in a log or a stack trace:

- Agents `<Role>Agent`; nodes `<Verb>Node` (`AnalyzeNode`, `HumanApprovalNode`); graphs `<Name>Graph`; runs `<Name>Run`; controllers `<Name>Controller`.
- No name has two kinds. Where an agent and a node could be mixed up they also use different words: the supervisor team's `analyst` step is `ProposeActionNode`, which runs `AnalyzeNode`, which runs `AnalystAgent`.

The strings passed to `addNode("analyze", ...)` (`"classify"`, `"evidence"`, `"documents"`, `"analyze"`, `"review"`, `"prepare_revision"`, `"draft"`, `"human_approval"`, `"write"`, `"supervisor"`, `"crm_facts"`, `"researcher"`, `"analyst"`, `"reviewer"`, `"drafter"`, `"answerer"`) are a different thing from the class names:

- they are written into the **Postgres checkpoints** of paused runs, so a run paused before a rename could not be resumed after it;
- they appear in **traces**, **API responses** and tests.

So the strings are never renamed, even where the class name is clearer (`"evidence"` is run by `GatherEvidenceNode`, `"analyst"` by `ProposeActionNode`). `GraphShapeTests` pins the node names and edges of all three graphs. Only the data map of the state is saved in a checkpoint, never `FlowState` itself, so moving that class did not affect saved runs.

## Debugging a flow: logs and spans say which node it is

Because the persisted names cannot carry the suffix, every node run says what it is in the logs and in the OpenTelemetry spans (never in an API response or in the trace the user sees).

One log line per node run, from the logger `agent.node`:

```text
node_run node_class=AnalyzeNode node_kind=agent agent_role=analyst graph_node=analyze status=ok duration_ms=412
node_run node_class=ProposeActionNode node_kind=agent agent_role=analyst graph_node=analyst status=ok duration_ms=431
node_run node_class=WriteNode node_kind=plain agent_role=- graph_node=write status=ok duration_ms=9
```

- `node_class`: the Java class. `node_kind`: `agent` or `plain`. `agent_role`: the agent the node runs, `-` for a plain node.
- `graph_node`: the persisted name string the graph registered it under.
- `status`: `ok` or `error` (the failure is rethrown unchanged).
- When one node runs another (`ProposeActionNode` runs `AnalyzeNode`), only the registered node is logged, under its graph name.

Each step span of an agent run (the spans created for the trace steps, such as `Analyst agent`) also carries `agent.node.class`, `agent.node.kind`, `agent.node.agent_role` and `agent.node.graph_name`. The `trace` array in the API response keeps its original fields.

## How the convention is enforced

`AgentConventionTests` (no database, no model) fails when:

- an agent is not named `*Agent`, or an `agent.agents` class is neither an agent nor a declared support type;
- a node class is not named `*Node`, does not implement `GraphNode`, or does not carry exactly one of `@AgentNode` and `@PlainNode`;
- a graph is not named `*Graph`, a run is not named `*Run`, or a reserved suffix (`Agent`, `Node`, `Graph`, `Run`) is used outside its package;
- the same simple name is used twice in the agent code, or a node shares its stem with an agent;
- an agent reaches the model other than through `LlmCall`, reaches the gateway, or reaches into the workflow;
- a node calls `LlmCall` or the gateway itself, a plain node calls an agent, or an `@AgentNode` calls no agent of its role (directly or by running another node of that role);
- a graph touches an agent, or a controller builds a graph or calls a node or an agent;
- a graph's constructor does not take exactly the node classes of its package, or a node is registered nowhere and run by no registered node.

The rules about what a class uses are checked on the compiled classes (the constant pool), because ArchUnit is not a dependency of this project. `GraphShapeTests` pins the node names and edges, `AgentPromptsTests` the prompts byte for byte (length and SHA-256), and `NodeRunnerTests` the log line, the span attributes and that the node's result and the trace step fields did not change.

## Adding a node or an agent

- **A node:** create `workflow/nodes/<graph>/<Verb>Node.java` implementing `GraphNode`, mark it `@PlainNode` or `@AgentNode(AgentRole.X)`, make it a `@Component`, add it to the constructor of the graph in `workflow/graphs/<Name>Graph.java` and register it with `NodeRunner.add(graph, "<graph_name>", node, ctx)` plus its edges, then add the name and edges to `GraphShapeTests`. Nobody edits an existing name string.
- **An agent:** create `agents/<Role>Agent.java` with the prompt constant, `run(LlmCall, ...)` (the one model call) and a parser that fails closed; add the role to `AgentRole`; call it from a node marked `@AgentNode(AgentRole.<ROLE>)`; pin its prompt in `AgentPromptsTests`.

## Do our agents decide, or only call a model?

Mostly they call a model once and parse the reply; the order of steps is decided by code. That is a **workflow with model steps**. A smaller part really decides:

| Piece | Does it decide? | What it decides | What limits it (code) |
| --- | --- | --- | --- |
| `AnalystAgent` | No: writes a proposal | The recommended action and its rationale | The reviewer, and a code rule that citations must exist (`ReviewNode`) |
| `ReviewerAgent` | **Yes, a verdict** | approve, or revise (sends the analyst back) | At most `agent.max-revisions` loops; an unreadable reply counts as revise |
| `TaskDrafterAgent` | No: writes text | The follow-up note | The output guard in `DraftNode`; nothing is written before the user confirms |
| `SupervisorAgent` | **Yes, a choice** | Which specialist works next, and the researcher's search words | Only specialists on the allowed list (`SupervisorRules.allowed`); a bad answer falls back to the pipeline's next step; the turn limit |
| `AnswererAgent` | No: writes text | The answer to a plain question | An answer citing no real evidence label is replaced by "could not find" |

Also deterministic and not an agent: choosing the team (`SupervisorRules.modeOf`), the approval gate and the write.

## Classes that still blend roles (noticed, not changed)

This was a behaviour-preserving move, so these were left as they were:

- **`AgentController.confirm`** is not thin: it scans the note with `PromptGuard`, asks `ApprovalRun.resume`, and when no paused run matches it writes the task itself through `CrmTools`. The fallback write and the guard scan belong in a run.
- **`ChooseNextNode`** builds the text summary of the state that the supervisor reads (`summary`). That is prompt construction and would sit better in `SupervisorAgent`.
- **`SupervisorRun`** reuses `AccountReviewRun.completed` for the response of a finished run; the two runs are coupled through that one static method.
- **`SupervisorRules`**, **`Evidence`** and **`StateData`** are helper classes in the `nodes` package, not nodes; the convention test lists them by name.

## Not verified

- Behaviour is checked by the existing suites and a before/after dump of every graph's nodes and edges (identical); nothing was run against a real model key.
- A run paused before this change was not resumed after it. The node names in its checkpoint are unchanged and `FlowState` is not serialised, so it should work; it was not tried.
- The new log line and span attributes were checked with a log appender and an in-memory span exporter, not in Langfuse or a real collector.
