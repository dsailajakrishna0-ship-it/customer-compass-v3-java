# Code walkthrough: how LangGraph4j, Spring AI and LangChain4j are used in the Java app

> **Level:** intermediate; read the [J5 guide](stages/J5-agent.md) first for the plain-language story.
> **Reading time:** about 40 minutes. **Code layout:** the one introduced by [ADR 0055](adr/0055-agents-nodes-graphs-layout.md) (`apps/api-java/.../api/agent/` split into `agents`, `workflow.nodes`, `workflow.graphs`, `workflow.runs`, `runtime`). Locations below are **class and method names, not line numbers**, because lines drift. Read [agents-and-nodes.md](agents-and-nodes.md) for the map.
> **Decisions:** [ADR 0003](adr/0003-model-gateway.md), [0004](adr/0004-documents-and-vector-store.md), [0008](adr/0008-mcp-tool-server-inside-the-api.md), [0011](adr/0011-agent-graph-on-langgraph4j.md), [0012](adr/0012-durable-pause-postgres-saver.md), [0020](adr/0020-supervisor-with-specialist-agents.md), [0021](adr/0021-answer-team-and-supervisor-queries.md), [0030](adr/0030-tool-calling-with-spring-ai.md), [0031](adr/0031-tool-calling-with-langchain4j.md), [0044](adr/0044-agent-with-langchain4j-agentic.md), [0046](adr/0046-supervisor-on-langgraph4j-with-spring-ai.md), [0055](adr/0055-agents-nodes-graphs-layout.md)

Framework API names such as `StateGraph` are written in code font and are not coloured. The plain-words name next to each one is the coloured term.

---

**AI colour code:** 🟪 concept · 🟦 framework or tool · 🟩 data store or service · 🟧 model. Unmarked technical terms are ordinary software. (The marks in this file were applied by hand: unlike the Python edition, this repository has no `ai-terms` checker.)

## 1. Summary first: what the use case does

**Who uses it.** An account manager at a small business who works from a CRM (customer records, past interactions, tasks) and a pile of documents (contracts, notes, policies). All data in this project is fictional.

**What they do.** They type a request such as "Analyze Acme Fabrication and recommend a next action." They do not pick tools or steps. The **account follow-up 🟪agent** (`POST /api/v1/agent/recommend`) does these steps in order:

1. **Guard the request** and find which customer it is about (`ClassifyNode`).
2. **Collect evidence** from the CRM (facts, deals, interactions: `GatherEvidenceNode`) and from the documents (a search: `SearchDocumentsNode`). Each item gets a label, E1, E2 and so on.
3. **Analyse**: a model proposes one next action, citing the evidence it used (`AnalyzeNode` runs `AnalystAgent`).
4. **Review**: a second model plus two plain code rules check the proposal. If it fails, it goes back for **one** revision (`ReviewNode`, `PrepareRevisionNode`).
5. **Draft** a short follow-up note, and scan it before showing it (`DraftNode`).
6. **Pause for a human.** Nothing has been written yet. The user sees the evidence, the recommendation, the review, the step-by-step trace and the proposed note, and sends confirm or decline (`POST /api/v1/agent/confirm`).
7. **Write** the task, only after confirm (`WriteNode`).

One more feature uses the same frameworks and is covered below:

- **Supervisor with specialists** (`POST /api/v1/agent/supervise`, a Java-edition extension). A supervisor picks which specialist runs next (CRM facts, researcher, analyst, reviewer, drafter, answerer). Which specialist is *allowed* to run is decided by code rules, not by the model. In task mode it stops at the same approval gate.

**Is this an 🟪agent that decides, or a workflow?** Mostly a **workflow with model steps**: code fixes the order, and the analyst, reviewer and task drafter each make one model call and return text or a verdict. The parts that really decide are the **reviewer's approve or revise** (it sends the analyst back, at most `agent.max-revisions` times) and the **supervisor** (it chooses the next specialist, but only from a list that code allows). See [agents-and-nodes.md](agents-and-nodes.md#do-our-agents-decide-or-only-call-a-model).

**The one-sentence design.** 🟦LangGraph4j runs the *order of steps* and the *pause*; 🟦Spring AI supplies the *model, vector store and tool plumbing*; our own code decides *what is safe*; 🟦LangChain4j is used **only in `comparisons/`**, as a second implementation we measured against ours, never in the application.

```mermaid
flowchart LR
  U[Account manager] -->|POST /agent/recommend| C[AgentController]
  C --> R[AccountReviewRun]
  R --> G[AccountReviewGraph]
  G --> N1[classify, evidence, documents]
  N1 --> N2[analyze and review loop]
  N2 --> N3[draft]
  N3 --> P[ApprovalRun.pause: saved in Postgres]
  P -->|response: evidence, recommendation, trace, proposed note| U
  U -->|POST /agent/confirm| C2[AgentController]
  C2 --> AR[ApprovalRun.resume]
  AR --> AG[ApprovalGraph: human_approval, write]
  AG -->|only on yes| W[CrmTools.createFollowupTask]
```

---

## 2. Terminology

Each row: the plain-words term (coloured), the exact API name where there is one, one line on what it is, and where it lives in our code (class and method).

### 2.1 LangGraph4j terms (a core dependency of the application)

| Term | API name | What it is | Where in our code |
| --- | --- | --- | --- |
| **🟪State graph** | `StateGraph` | The object you add steps and arrows to, then compile into something runnable. | `AccountReviewGraph.build`, `SupervisorGraph.build`, `ApprovalGraph.build` |
| **State** | `AgentState` | The shared record every step reads and updates. Plain data (maps, lists, strings) under string keys, so it can be saved. | `FlowState` (`runtime`) |
| **Node** | `addNode` | One step: a function from the state to the keys it changed. In our code each node is one class in `workflow.nodes.<graph>`, implementing `GraphNode` and marked `@PlainNode` or `@AgentNode(...)`. | `NodeRunner.add` registers it; see section 2.4 |
| **Edge** | `addEdge` | A fixed arrow: after A, always B. | `AccountReviewGraph.build` (`evidence` to `documents`, and so on) |
| **🟪Conditional edge** | `addConditionalEdges` | An arrow chosen by a small function that reads the state and returns the next node name. | `AccountReviewGraph` (after `classify`, after `review`: `afterReview`), `SupervisorGraph` (reads `next`), `ApprovalGraph` (reads `approved`) |
| **Start and end** | `StateGraph.START`, `StateGraph.END` | The graph's entry point and the stop marker. | the first and last edges in each graph class |
| **Compile** | `compile(CompileConfig)` | Freezes the graph into a runnable `CompiledGraph`. A config with a 🟪checkpointer turns on saving. | `AccountReviewGraph.build` (none, compiled per run), `ApprovalGraph.build` (with a saver, built once) |
| **🟪Checkpointer** | `PostgresSaver` | Saves the state after every step so a run can stop and continue later, even after a restart. | `ApprovalGraph.build` |
| **🟪Thread id** | `RunnableConfig.threadId` | The key a saved run is stored under. Same id, same run. | `ApprovalRun.threadId`, `ApprovalRun.config` |
| **Interrupt** | `CompileConfig.interruptBefore("human_approval")` | Stops the run *before* this node, saves it, and returns to the caller. | `ApprovalGraph.build` |
| **Resume** | `graph.updateState(...)` then `invoke(GraphInput.resume(), config)` | Writes the user's answer into the saved state and continues the run. | `ApprovalRun.resumeRun` |
| **Release thread** | `releaseThread(true)` | A finished run is removed from the saver, so it can never be resumed twice. | `ApprovalGraph.build` |
| **🟪Recursion limit** | `RunnableConfig.recursionLimit` | A hard cap on node steps per run, a backstop against loops. | `SupervisorRun.runTeam` (100) |
| **Invoke** | `CompiledGraph.invoke` | Runs the graph to its end (or to an interrupt). | `AccountReviewRun.recommendRun`, `SupervisorRun.runTeam`, `ApprovalRun.pause` |
| **Run context** | (not a LangGraph4j feature) | Our own per-run helpers, kept out of the state because they cannot be saved: model call, limits, budget, trace. The node lambdas close over it, so the graph is compiled per run. | `RunContext` (`runtime`) |

### 2.2 Spring AI terms (a core dependency of the application)

| Term | API name | What it is | Where in our code |
| --- | --- | --- | --- |
| **🟪Chat model** | `OpenAiChatModel` | Spring AI's client for an OpenAI-compatible chat endpoint (here OpenRouter). Built lazily from the settings. | `SpringAiModelClient` (`llm.gateway`), behind our `ModelClient` interface |
| **🟪Embeddings interface** | `EmbeddingModel` | The shape Spring AI expects from an embedding model. | `FixedDimensionsEmbeddingModel`, `BatchedEmbeddings`, `PrecomputedEmbeddings` (`rag`) |
| **🟪Vector store** | `QdrantVectorStore` | Spring AI's wrapper over the 🟩Qdrant database for storing and searching vectors. | `VectorIndex` (`rag`), searched in `Retriever` |
| **Document** | `Document` | Spring AI's record of a chunk plus its metadata. | `DocumentIngestionService`, `Retriever` |
| **MCP tool** | `@McpTool`, `@McpToolParam` | Turns a method into a tool of the 🟦MCP server inside the API. | `CrmTools` (`getCompanySummary`, `searchDocuments`, `createFollowupTask`, ...) |
| **🟪Tool calling** | `ToolCallback` | The model asks for a function to be run, with arguments. | `SpringAiModelClient` (adapts our tool definitions), the J4 tools chat loop |

Spring AI does **not** provide the graph, the pause or the safety rules here. The model call itself goes through our own `ModelGateway` (fallback chain, retries, cool-down), which uses Spring AI only underneath ([ADR 0003](adr/0003-model-gateway.md)).

### 2.3 LangChain4j terms (`comparisons/` only)

LangChain4j is **not a dependency of `apps/api-java`**. It appears only in the comparison modules, each a separate small backend that behaves like the hand-written one so the two can be measured side by side ([J8 guide](stages/J8-approaches-compared.md)).

| Term | API name | What it is | Where |
| --- | --- | --- | --- |
| **🟪Chat model** | `ChatModel` | LangChain4j's model interface. | `comparisons/tool-calling/withLangchain4j` ([ADR 0031](adr/0031-tool-calling-with-langchain4j.md)) |
| **Tool** | `@Tool` | Turns a method into a tool a model can call. | the same module |
| **🟪Agentic module** | `langchain4j-agentic` (a beta) | Ready-made agent building blocks: sequential, loop, parallel, conditional. | `comparisons/agent-graph/withLangchain4jAgentic` ([ADR 0044](adr/0044-agent-with-langchain4j-agentic.md)) |
| **🟪Embedding store** | `EmbeddingStore` | LangChain4j's vector store interface. | `comparisons/rag-ingestion/withLangchain4j`, `rag-retrieval/withLangchain4j` |
| **🟪Chat memory** | `ChatMemory` | A message window per conversation. | `comparisons/memory/withLangchain4j` |

### 2.4 AI terms you will meet in the code

| Term | What it is | Where in our code |
| --- | --- | --- |
| **🟪RAG** | Retrieval-augmented generation: find relevant text first, then let the model answer from it. | `Retriever.retrieve`, used by `SearchDocumentsNode` through `CrmTools.searchDocuments` |
| **🟪Embeddings** | Lists of numbers that capture meaning, so similar text lands close together. | `rag` package, `VectorIndex` |
| **🟪Retrieval** | Finding the most relevant stored chunks for a question. | `Retriever` |
| **🟪Hybrid search** | Meaning-based and keyword-based search combined. | `Retriever.hybrid`, `KeywordIndex` |
| **🟪RRF** | Reciprocal rank fusion: merges two ranked lists into one. | `Retriever.rrfFuse` |
| **🟪Reranker** | A second, more careful model that re-orders the top hits (optional, off by default). | `Reranker` |
| **🟪Agent** | A role with its own prompt and one model call; some also choose actions. Ours choose from a fixed menu inside code limits. | `agent.agents` (one class per agent); see section 2.5 |
| **🟪Human approval** | A person confirms before anything is written. | `HumanApprovalNode`, `ApprovalRun`, `AgentController.confirm` |
| **🟪Guardrails** | Checks on what goes into and out of a model. | `InputGuard`, `PromptGuard` (`guard`), called inside nodes |
| **🟪Prompt injection** | Text that tries to give the model new orders. | `PromptGuard.scan`, `PromptGuard.scanOutput`, `Evidence.UNTRUSTED_CONTEXT_INSTRUCTION` |
| **Citations** | Labels (E1, E2) that tie each claim to a piece of evidence. | `Evidence.addItem`, `ReviewerAgent.unknownCitations` |
| **🟪Structured output** | The model returns data in a fixed shape, not free text. | `AnalystAgent.parse`, `ReviewerAgent.parse` (with a safe fallback) |
| **🟪LLM gateway** | One internal class every model call passes through (fallback, retries, usage). | `ModelGateway.generate` |
| **🟦MCP** | Model Context Protocol: a standard way to expose tools. | `CrmTools` with `@McpTool`, served at `/mcp` |

### 2.5 Nodes versus agents: how to tell

A node is a step of a graph. An agent is a role: a prompt, one model call and a reply parser. They are different things, and the same class is never both: a node may *run* an agent, but it is still a node. The name says which: **`Agent`** for agents, **`Node`** for nodes, **`Graph`** for graphs, **`Run`** for runs.

| | **Node** | **🟪Agent** | **Graph** |
| --- | --- | --- | --- |
| What it is | One step: `apply(FlowState, RunContext)` returning the keys it changed | A role with its own 🟪system prompt and one model call | The nodes joined by edges, compiled |
| Where | `agent.workflow.nodes.<graph>`, one class each | `agent.agents` | `agent.workflow.graphs` |
| How to recognise it | Name ends `Node`; implements `GraphNode`; `@PlainNode` or `@AgentNode(AgentRole.X)` | Name ends `Agent`; static `run(LlmCall, ...)`; prompt constant `SYSTEM_PROMPT` | Name ends `Graph`; `build(ctx)`; the `NodeRunner.add` lines and the edges |
| Example | `AnalyzeNode` runs the analyst; `ClassifyNode` is plain code | `AnalystAgent`, `ReviewerAgent` | `AccountReviewGraph` |

Nothing about a Java class makes it a node: it becomes one only when a graph registers it with `NodeRunner.add(graph, "name", node, ctx)`. So the name, the interface, the marker and a test (`AgentConventionTests`) all say it.

**Debugging a flow like `analyst -> analyst`.** The strings in `addNode` ("analyst", "analyze") are persisted names and are not renamed, so the logs and spans say the rest. Every node run writes one log line from the logger `agent.node`, and its step spans carry the same fields (never the API response):

```text
node_run node_class=AnalyzeNode node_kind=agent agent_role=analyst graph_node=analyze status=ok duration_ms=412
node_run node_class=ProposeActionNode node_kind=agent agent_role=analyst graph_node=analyst status=ok duration_ms=431
```

Span attributes: `agent.node.class`, `agent.node.kind` (`agent` or `plain`), `agent.node.agent_role`, `agent.node.graph_name`. A step in the trace that says `Analyst agent` was recorded by `AnalyzeNode` (look at `agent.node.class`); the same name `analyst` as a graph node is `ProposeActionNode`.

**How to tell which framework a class uses.** `org.bsc.langgraph4j.*` imports are LangGraph4j: only the three graph classes, `NodeRunner`, `FlowState`, `ApprovalRun` and the runs. `org.springframework.ai.*` imports are Spring AI: only `llm.gateway.SpringAiModelClient`, `rag`, `kb` and `mcp.server`. No class under `agent.agents` imports either. `dev.langchain4j.*` appears only under `comparisons/`.

The node **names** (the strings in `addNode`) are saved in Postgres with paused runs and appear in traces and API responses, so they are never renamed, even where the class name is clearer: the node `evidence` is run by `GatherEvidenceNode`, and the supervisor team's node `analyst` by `ProposeActionNode`.

**Which of the 🟪agents decide?** The reviewer (approve or revise) and the supervisor (picks the next specialist inside an allowed list). The analyst, task drafter and answerer write text; the order they run in is decided by code.

---

### 2.6 The file call flow: who calls whom

This is the account review use case from the HTTP request to the model call, one arrow per call. Classes are under `apps/api-java/src/main/java/com/customercompass/api/agent/`.

```text
POST /api/v1/agent/recommend
  -> AgentController.recommend                        the route: parses, decides agent vs simple question, binds the model
  -> workflow.runs.AccountReviewRun.recommend         the run: builds the graph, runs it under a time limit, handles the pause
  -> workflow.graphs.AccountReviewGraph.build         the graph: addNode and addEdge, the shape of the workflow
  -> LangGraph4j runs the nodes in the order of the graph:
       ClassifyNode                   plain node: is the request in scope, which company
       -> GatherEvidenceNode          plain node: CRM facts (tool), interactions
       -> SearchDocumentsNode         plain node: document search (tool)
       -> AnalyzeNode                 agent node -> agents.AnalystAgent.run       -> LlmCall -> ModelGateway
       -> ReviewNode                  agent node -> agents.ReviewerAgent.run      -> LlmCall -> ModelGateway
            "revise" -> PrepareRevisionNode -> back to AnalyzeNode (a limited loop)
       -> DraftNode                   agent node -> agents.TaskDrafterAgent.run   -> LlmCall -> ModelGateway
       -> END of part one
  -> workflow.runs.ApprovalRun.pause                  saves the state in Postgres, stops before human_approval
POST /api/v1/agent/confirm
  -> AgentController.confirm -> ApprovalRun.resume
  -> workflow.graphs.ApprovalGraph (built once, with the Postgres saver)
  -> HumanApprovalNode                  plain node: the pause point; the answer arrives here
  -> WriteNode                          plain node: creates the task, only after a yes (CrmTools.createFollowupTask)
```

How to read it:

- **Run class:** starts the graph and manages the pause. It contains no steps.
- **Graph class:** says which node follows which. It contains no model calls.
- **Node classes:** each does one step. The agent nodes hand over to one agent class each.
- **🟪Agent classes:** hold the prompt, the one model call (through `LlmCall`) and the reply parser.
- **Support classes:** `agent.runtime` holds the limits, the trace and the run context; `Evidence`, `StateData` and `SupervisorRules` (in `workflow.nodes`) hold helpers the nodes share.

The supervisor team follows the same pattern: `SupervisorController -> SupervisorRun -> SupervisorGraph -> ChooseNextNode / ProposeActionNode / CheckProposalNode ...`.

Read from the code at the commit of this change; the tests ran, the live model path did not.

## 3. Walkthrough, in execution order

### 3.1 The account follow-up agent (LangGraph4j)

**Entry.** `AgentController.recommend` parses the body (`AgentRequests.recommend`). First a plain-code check, `AgentIntent.needsAgent`, sends simple questions back with a message that points to the chat modes (`route: "direct"`); only analysis requests run the graph. The controller builds the model callable `LlmCall llm = (role, system, messages) -> gateway.generate(system, messages, request.model())`: this is the **one place** where the agent API meets the model. A missing key becomes a clear 503 (`LlmUnavailableException`), not a stack trace.

**Why two graphs.** `AccountReviewGraph` has **no 🟪checkpointer**: part 1 runs once and is thrown away. `ApprovalGraph` has one: part 2 holds only the gate and the write. Part 2 is saved under a 🟪thread id derived from the company and the note, because the API contract has no run id ([ADR 0012](adr/0012-durable-pause-postgres-saver.md)).

The shape of part 1, as written in `AccountReviewGraph.build`:

```java
graph.addEdge(StateGraph.START, "classify");
graph.addConditionalEdges("classify",
    edge_async(state -> state.value("company").isPresent() ? "evidence" : "end"),
    Map.of("evidence", "evidence", "end", StateGraph.END));
graph.addEdge("evidence", "documents");
graph.addEdge("documents", "analyze");
graph.addEdge("analyze", "review");
graph.addConditionalEdges("review", edge_async(state -> afterReview(state, ctx)),
    Map.of("draft", "draft", "revise", "prepare_revision"));
graph.addEdge("prepare_revision", "analyze");
graph.addEdge("draft", StateGraph.END);
```

| Step | What it does | State out | Code |
| --- | --- | --- | --- |
| Start | `AccountReviewRun.recommendRun` builds a `RunContext` (model, limits, step budget, trace) and runs part 1 with `invoke` on a virtual thread, under a time limit (`CompletableFuture.get` with `agent.timeout-seconds`). The context is captured by the node lambdas, so it is never saved in state. | in: `message` | `AccountReviewRun` |
| `classify` | Runs the input guard on the request, then finds the company. No company: `status = company_not_found`, stop. | `company`, `company_names`, `status`, `events` | `ClassifyNode.apply`, edge in `AccountReviewGraph.build` |
| `evidence` | Reads CRM facts and open deals (the tool `getCompanySummary`) and recent interactions. Each item gets a label (E1, E2, ...) and its text is scanned for injected instructions. The graph name is `evidence`; the class is `GatherEvidenceNode`. | `evidence`, `events` | `GatherEvidenceNode.apply`, `Evidence.addItem`, `Evidence.addScanned` |
| `documents` | 🟪Retrieves document 🟪chunks for the company (the tool `searchDocuments`) and adds them as more evidence. This is our retrieval over Spring AI's vector store, not a LangGraph4j feature. The class is `SearchDocumentsNode`. | `evidence` (more items) | `SearchDocumentsNode.apply` |
| `analyze` | The analyst 🟪agent proposes one action. It sees evidence only inside an "untrusted data" wrapper. It cannot call tools or choose the next step. | `recommendation` | `AnalyzeNode.apply` runs `AnalystAgent.run` |
| `review` | The reviewer agent returns approve or revise. Two **code** rules run too: an unknown citation, or no citation at all, forces revise. | `review` | `ReviewNode.apply` runs `ReviewerAgent.run`; `ReviewerAgent.unknownCitations` |
| `afterReview` | Approved, or revisions used up (limit 1): go to `draft`. Otherwise `prepare_revision` copies the reasons into `feedback`, counts the revision and loops back to `analyze`. | `feedback`, `revisions` | `AccountReviewGraph.afterReview`; `PrepareRevisionNode.apply` |
| `draft` | The task drafter writes the note. Output scans check the action, rationale and note (injection, other customers' names); detections go to the audit log. | `task_note`, `recommendation` (cleaned), `flagged` | `DraftNode.apply` runs `TaskDrafterAgent.run` |

Each node also spends from a step budget (`RunContext.spend` calls `RunBudget.spend`, which throws `BudgetExceededException` past `agent.max-steps` steps or `agent.timeout-seconds`). `Trace.record` writes each step to the trace the user sees and to a span.

**The pause.** When part 1 completes, `AccountReviewRun.recommendRun` calls `ApprovalRun.pause(finalState.data())`. It derives the thread id (`ApprovalRun.threadId`), and calls `invoke` on the approval graph. Because the graph was compiled with `interruptBefore("human_approval")`, LangGraph4j saves the state to Postgres through `PostgresSaver` and returns control **before** running `HumanApprovalNode`. Nothing has been written to the CRM. The HTTP response carries the evidence, recommendation, review, trace and proposed note (`AccountReviewRun.completed`).

**The 🟪thread id.** `ApprovalRun.threadId` hashes the company name and the note:

```java
String key = companyName.strip().toLowerCase(Locale.ROOT) + "|" + note.strip();
return "followup-" + HexFormat.of().formatHex(sha256(key)).substring(0, 32);
```

The confirm request already carries both, so the API needs no new field. Edit the note and the id changes, so the saved run is not found (see the fallback below).

**The resume.** `AgentController.confirm` scans the note again, then calls `ApprovalRun.resume`, which in `resumeRun` checks `isPaused` (the saved snapshot's next node is `human_approval`), writes the answer with `updateState(config, Map.of("approved", confirm))` and continues with `invoke(GraphInput.resume(), config)`. The conditional edge after `human_approval` goes to `write` on true and to the end on false. `WriteNode` is the **only** node that changes anything. If no saved run is found (restart without the database, edited note) the controller falls back to writing directly on confirm or declining, as it did before the pause existed.

**Where 🟪guardrails and the gate sit.** Guards are plain code called *inside* nodes: the input guard in `ClassifyNode`, text scans in `Evidence.addScanned`, output scans in `DraftNode`, and a second scan in `AgentController.confirm`. They are not graph features. The confirm gate is a graph pause, but the write also goes through a tool that takes `confirm=true` (`CrmTools.createFollowupTask`). Two layers, on purpose.

**Why this way.** LangGraph4j gives us the step order, the loop with a limit, the saved pause and the resume. It does *not* give us safety, and we did not hand safety to it. See [ADR 0011](adr/0011-agent-graph-on-langgraph4j.md).

### 3.2 The supervisor and specialists (LangGraph4j)

Classes: `SupervisorGraph`, the nodes in `workflow.nodes.supervisor`, `SupervisorRun` and `SupervisorRules` ([ADR 0020](adr/0020-supervisor-with-specialist-agents.md), [0021](adr/0021-answer-team-and-supervisor-queries.md)). A supervisor node picks the next specialist; every specialist hands control back to it. From `SupervisorGraph.build`, condensed:

```java
graph.addEdge(StateGraph.START, "supervisor");
graph.addConditionalEdges("supervisor",
    edge_async(state -> state.<String>value("next").orElse(FINISH)), routes);
for (String name : SPECIALISTS) {
  graph.addEdge(name, "supervisor"); // every specialist hands control back
}
```

The important part is `SupervisorRules.allowed`: the model may *choose*, but only among the specialists whose preconditions code says are met. The analyst needs evidence, the reviewer needs a recommendation, the drafter needs a reviewed recommendation that was approved or is out of revisions, and `FINISH` needs the note. The `supervisor` graph node (the class `ChooseNextNode`) works within that list; the model is asked through `SupervisorAgent.run`; an unreadable or disallowed answer is replaced by the next step of the fixed pipeline, and when only one choice is allowed no model call is made at all. `MAX_RESEARCH` caps extra research, and `SupervisorProperties.maxTurns` caps the turns. `SupervisorRun.runTeam` reuses `ApprovalRun.pause` and `AccountReviewRun.completed`, so task mode stops at the **same** approval gate and resumes through the same route. Answer mode (a plain question) ends in the `answerer`, with no gate because nothing is written.

The team's graph names (`analyst`, `reviewer`, `drafter`, `answerer`, `researcher`, `crm_facts`) are run by the classes `ProposeActionNode`, `CheckProposalNode`, `DraftNoteNode`, `AnswerQuestionNode`, `ResearchNode` and `LoadCrmFactsNode`. The first three **wrap** the account-review nodes (`AnalyzeNode`, `ReviewNode`, `DraftNode`), so the same prompts, parsers, code rules and guard apply.

### 3.3 Where Spring AI is used (and what it does not do)

- **The model call.** `ModelGateway.generate` is our own loop: the requested model first, then the fallback chain from `models.yaml`; a 429 moves on at once, timeouts and server errors are retried with doubling waits; a model that just failed is skipped for a while ([ADR 0003](adr/0003-model-gateway.md)). Underneath, `SpringAiModelClient` builds an `OpenAiChatModel` (pointed at OpenRouter) and calls it with a `Prompt`. Spring AI is the HTTP client and message types here, not the routing policy.
- **The vector store.** `VectorIndex` builds a `QdrantVectorStore` over an embedding model (Google `gemini-embedding-001`, wrapped by `FixedDimensionsEmbeddingModel` and `BatchedEmbeddings`); `Retriever` calls `similaritySearch` with a filter by company, optionally fuses a second keyword search with `rrfFuse`, and optionally reranks ([ADR 0004](adr/0004-documents-and-vector-store.md)).
- **The tools.** `CrmTools` is annotated with `@McpTool` and served at `/mcp`; the agent's nodes call the same methods directly, so one definition serves both ([ADR 0008](adr/0008-mcp-tool-server-inside-the-api.md)).
- **What Spring AI does not provide:** a graph, a pause, a step budget or the safety rules. In the comparison `multi-agent/supervisor/withLangGraph4jSpringAi`, LangGraph4j runs the graph and Spring AI is the model layer ([ADR 0046](adr/0046-supervisor-on-langgraph4j-with-spring-ai.md)).

### 3.4 LangChain4j: only in the comparisons

The application does not depend on LangChain4j. The modules under `comparisons/` build the same behaviour several ways (`handWritten`, `withSpringAi`, `withLangchain4j`, `withLangGraph4j`, and so on) behind the same HTTP face so they can be measured. For the agent, `comparisons/agent-graph/withLangchain4jAgentic` uses the agentic module (a beta), and the write-up ([ADR 0044](adr/0044-agent-with-langchain4j-agentic.md), [J8-5](stages/J8-5-agent-graph.md)) records what the library gave for free and what we had to write ourselves: the pause and resume, the record of runs and the safety rules stayed our code in every path. Measured numbers are in those documents; this one does not repeat them.

### 3.5 What is NOT a framework

These stay ordinary code, on purpose:

- **The 🟪LLM gateway** (`ModelGateway`): fallback, retries and usage.
- **🟪Retrieval, 🟪hybrid search, the 🟪reranker and ingestion** (`Retriever`, `KeywordIndex`, `Reranker`, `DocumentIngestionService`, `Chunker`), apart from the Spring AI vector store underneath.
- **🟪Guardrails** (`guard` package): detection, neutralising and output scans.
- **The step and time budget** and the **trace** (`RunBudget`, `Trace`).
- **The agents themselves** (`agent.agents`): a prompt string, one call through `LlmCall` and a parser, with no framework import.
- **The choice of specialists** (`SupervisorRules`): plain code.
- **Evals** (`evals/`).

---

## 4. Interview cheat sheet

Format: topic, what the framework gives, what we used.

1. **Ingest.** Frameworks give document loaders. We read PDF, Word and Excel ourselves (`rag.reader`) and chunk with our own `Chunker`; Spring AI's `Document` carries the chunk to the store.
2. **🟪Chunk.** Frameworks give text splitters. We wrote our own to match the Python edition and compared a LangChain4j path in `comparisons/rag-ingestion`.
3. **Embed.** Spring AI gives the `EmbeddingModel` interface. We implement it over Google's model and add batching and a fixed dimension.
4. **Store.** Spring AI gives `QdrantVectorStore`. We use it, with a second collection of keyword vectors for hybrid search.
5. **Search.** The store gives similarity search. We add the company filter, a similarity floor, the fusion (`rrfFuse`) and the optional reranker.
6. **Hybrid.** Not something we took from a framework: dense plus keyword, merged with RRF.
7. **Memory.** 🟦LangGraph4j gives state and the 🟪checkpointer, which is *run* memory, not chat memory. Conversation memory is plain code (compared with Spring AI and LangChain4j in `comparisons/memory`).
8. **Tools and 🟦MCP.** Spring AI gives `@McpTool` for the server side; we use it in `CrmTools`. The tool-calling loop is ours.
9. **🟪Agent and graph.** LangGraph4j gives `StateGraph`, 🟪conditional edges and a 🟪recursion limit. We use it for the account review, the approval pause and the supervisor team. The agents inside are plain classes: a prompt, one call, a parser.
10. **🟪Human approval.** LangGraph4j gives `interruptBefore`, `updateState`, `GraphInput.resume()` and a `PostgresSaver`. We derive the thread id from the company and the note, and the write also needs `confirm=true`.
11. **Agent versus node.** An agent is a role (prompt, one model call, parser); a node is a graph step that may run one. Say how you tell them in code: suffixes (`AnalystAgent`, `AnalyzeNode`), packages, the `@AgentNode` / `@PlainNode` markers and a convention test; and in a log, the `node_run` line.
12. **Workflow or agent?** Mostly a workflow with model steps: code decides the order. Only the reviewer's verdict and the supervisor's choice steer the run, and both are bounded by code.

---

## 5. Not verified in this document

- **Nothing was run end to end to write this text.** The classes were read; the application and the comparison modules were not started with a live model. The test suites ran against a scratch Postgres, and a before/after dump of every graph's nodes and edges was identical.
- **Behaviour claims** (what each node does) come from reading the code and its comments, and from the tests that pin them, not from a traced live run.
- **The colour marks** were applied by hand. This repository has no checker for them.
- **Not read in full:** `rag`, `kb`, `guard` and `mcp` internals. They are cited by class and method name only, to show they are plain code.
- **The `comparisons/` modules** are described from their guides and ADRs, not re-run for this document.
