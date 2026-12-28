# draw.io copies of the architecture diagrams

One diagram, one question. The Mermaid block in each `.md` file is the master; each `.drawio` file is an editable copy (open in diagrams.net). Change the Mermaid first, then the copy.

Colours follow the `classDef` and `box` colours of the Mermaid source.

| # | Diagram (Mermaid master) | draw.io | Question it answers |
| --- | --- | --- | --- |
| 1 | [10.1 [ARCH] Level 1: system context](../diagrams/10-c4-context-container-component.md#101-arch-level-1-system-context) | [drawio](10-c4-context-container-component-1-system-context.drawio) | Who and what does the Java edition talk to? |
| 2 | [10.2 [ARCH] Level 2: containers](../diagrams/10-c4-context-container-component.md#102-arch-level-2-containers) | [drawio](10-c4-context-container-component-2-containers.drawio) | What runs, and which data stores must an operator start and back up? |
| 3 | [10.3 [ARCH] Level 3: components of the API container](../diagrams/10-c4-context-container-component.md#103-arch-level-3-components-of-the-api-container) | [drawio](10-c4-context-container-component-3-api-components.drawio) | Which part of the API application is responsible for what? |
| 4 | [10.4 [ARCH] Approach backends behind one HTTP face](../diagrams/10-c4-context-container-component.md#104-arch-approach-backends-behind-one-http-face) | [drawio](10-c4-context-container-component-4-approach-backends.drawio) | How do several implementations sit behind one HTTP face? |
| 5 | [11.1 [AI] Grounded RAG chat (POST /chat/rag)](../diagrams/11-sequence-diagrams.md#111-ai-grounded-rag-chat-post-chatrag) | [drawio](11-sequence-diagrams-1-grounded-rag-chat.drawio) | Where are the question, documents and answer checked in the RAG flow? |
| 6 | [11.2 [ARCH] Tool-calling chat over MCP (POST /chat/tools)](../diagrams/11-sequence-diagrams.md#112-arch-tool-calling-chat-over-mcp-post-chattools) | [drawio](11-sequence-diagrams-2-tool-chat-mcp.drawio) | How does a model's tool call become a CRM read or a gated write? |
| 7 | [11.3 [APP] Agent recommends, a person confirms, the pause is durable](../diagrams/11-sequence-diagrams.md#113-app-agent-recommends-a-person-confirms-the-pause-is-durable) | [drawio](11-sequence-diagrams-3-agent-durable-pause.drawio) | How does a proposal survive a restart and get written only after a yes? |
| 8 | [11.4 [AI] Supervisor query (POST /agent/supervise)](../diagrams/11-sequence-diagrams.md#114-ai-supervisor-query-post-agentsupervise) | [drawio](11-sequence-diagrams-4-supervisor-query.drawio) | How is the model-led supervisor held inside code-enforced rules? |
| 9 | [12.1 [AI] Account follow-up agent run (first graph)](../diagrams/12-state-machines.md#121-ai-account-follow-up-agent-run-first-graph) | [drawio](12-state-machines-1-agent-run-states.drawio) | What is the life of one recommend run up to the approval gate? |
| 10 | [12.2 [ARCH] Approval pause (second graph, durable)](../diagrams/12-state-machines.md#122-arch-approval-pause-second-graph-durable) | [drawio](12-state-machines-2-approval-pause-states.drawio) | How does the durable approval pause move from paused to released? |
| 11 | [12.3 [AI] Supervisor turn cycle](../diagrams/12-state-machines.md#123-ai-supervisor-turn-cycle) | [drawio](12-state-machines-3-supervisor-turn-states.drawio) | Which moves does a supervised run make between specialists? |
| 12 | [12.4 [SRE] Model state in the gateway](../diagrams/12-state-machines.md#124-sre-model-state-in-the-gateway) | [drawio](12-state-machines-4-model-state-gateway.drawio) | What does the gateway do with one model that fails or is rate limited? |
| 13 | [12.5 [APP] Follow-up task write (tool path) and audit statuses](../diagrams/12-state-machines.md#125-app-follow-up-task-write-tool-path-and-audit-statuses) | [drawio](12-state-machines-5-followup-task-status.drawio) | Which statuses does create_followup_task record? |
| 14 | [12.6 [ARCH] Lab agent run (J8.5)](../diagrams/12-state-machines.md#126-arch-lab-agent-run-j85) | [drawio](12-state-machines-6-lab-agent-run-states.drawio) | Which states does a comparison backend agent run have? |
| 15 | [13.1 [ARCH] Entity-relationship diagram](../diagrams/13-data-model-with-pii.md#131-arch-entity-relationship-diagram) | [drawio](13-data-model-with-pii-1-logical-erd.drawio) | Which entities exist, how are they related, and where is the PII? |
