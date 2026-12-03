# ADR 0055: agents, nodes, graphs and runs get their own packages, role-suffixed names, markers and a convention test

Status: accepted, 2026-12-03. The Java twin of ADR 0048 in the Python edition (`customer-compass-v3`, PR #122). Structure only, no behaviour change; the guide is [agents-and-nodes.md](../agents-and-nodes.md). Refines the class layout described in ADR 0011 (agent graph), ADR 0012 (durable pause), ADR 0020 (supervisor) and ADR 0027 (tracing); their decisions stand, only the class names changed.

## Context

Reading the LangGraph4j code, three things looked the same. `Agents` held three agents with their prompts and parsers; `AgentWorkflow` held the state, the run context, seven nodes, the edges, the run and the response; `SupervisorWorkflow` did the same for the team; `ApprovalGate` held the second graph, its nodes and the run. A node is only a method that a graph registers by name, so nothing about a class or a method said it was a node. While debugging a flow such as `analyst -> analyst` it was not possible to tell from a name whether it was a node, an agent or something else, and a path is not always in front of the reader (a log line or a stack trace carries only the name).

## Decision

1. **One package per kind of thing**, under `com.customercompass.api.agent`: `agents` (one class per agent), `runtime` (limits, budget, trace, run context, state, node info, response helpers) and `workflow` with `graphs` (one class per graph), `nodes.<graph>` (one class per node) and `runs` (one class per entry point).
2. **Standard Java names with a role suffix.** Agents `<Role>Agent`, nodes `<Verb>Node`, graphs `<Name>Graph`, runs `<Name>Run`, controllers `<Name>Controller`. No name has two kinds, and where an agent and a node could be mixed up they also use different words (`ProposeActionNode` runs `AnalyzeNode` runs `AnalystAgent`). Packages stay small: the largest has eight classes.
3. **Markers.** Every node implements `GraphNode` and carries exactly one of `@AgentNode(AgentRole.X)` and `@PlainNode` (runtime retention, no behaviour of their own). `NodeRunner.add` registers a node in a graph and calls it unchanged inside the run's tracing context.
4. **Graph node name strings are frozen.** The strings given to `addNode` are stored in Postgres checkpoints and appear in traces, API responses and tests, so they are not renamed even where the class is now named better (`"evidence"` is run by `GatherEvidenceNode`, `"analyst"` by `ProposeActionNode`). `GraphShapeTests` pins the nodes and edges of the three graphs.
5. **Debugging information, additive and out of the API.** Each node run writes one log line from the logger `agent.node` (`node_class`, `node_kind`, `agent_role`, `graph_node`, `status`, `duration_ms`), and the spans of the steps the node records carry `agent.node.class`, `agent.node.kind`, `agent.node.agent_role` and `agent.node.graph_name`. `Trace` steps (the `trace` array of every response) are unchanged.
6. **A convention test** (`AgentConventionTests`) enforces the suffixes, the packages, the markers, "agents reach the model only through `LlmCall`", "nodes call the model only through an agent" and "a graph registers exactly the nodes of its package". It reads the compiled classes, because ArchUnit is not a dependency and one test class did not justify adding it.
7. **Prompts are pinned** (`AgentPromptsTests`, length and SHA-256), so moving a prompt between files cannot change it.

## Consequences

- A reader opens `workflow/graphs/<Name>Graph` for the shape, `workflow/nodes/<graph>/<Verb>Node` for a step and `agents/<Role>Agent` for a prompt, and a name says which kind it is.
- More, smaller classes (45 classes in place of 6). Constructor wiring replaces calls between methods of one class, so a test that builds a graph builds its nodes.
- Resuming a run paused before this change still works in principle: the node names in the checkpoint are unchanged and only the data map of `FlowState` is saved, not the class. This was not tried against a pre-change checkpoint.
- One INFO log line per node run (seven in a normal account review, more for the supervisor team).
- Some classes still blend roles; they are listed in the guide and left for a later change, because this one must not alter behaviour.
- Earlier ADRs and stage guides name the old classes in their history; where they pointed to current code, the pointers were updated.
