# 10 C4 views: context, containers, components, approach backends

Classification: Private – Draft · Version 0.1 · Applies to: J1 to J8, E1, E3 (E7 and E8 optional, shown in notes only) · Audience: Technical Architect, SRE, Security, AI, new developers

[INDEX](../INDEX.md) · [Conventions and colours](../non-diagrams/03-conventions-and-colour-legend.md) · [Frozen specification](../non-diagrams/00-specification-frozen.md)

Sources: [README](../../../README.md), [CLAUDE.md](../../../CLAUDE.md), [shared-assets](../../shared-assets.md), [port-status](../../port-status.md), ADRs 0003, 0004, 0008, 0010, 0012, 0013, 0027, 0029, 0055, 0056, and the shared [architecture overview](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/architecture.md). No source code was read: class names below are the ones the ADRs name, and anything finer is TBD.

Legend for all diagrams in this file: [APP] blue = business domain, [SRE] green = what on-call watches, [AI] purple = models, agents, retrieval, [ARCH] amber = structural mechanism or contract, grey = people and external systems. Every arrow is numbered `Rn` and carries the interaction and protocol. Rows of the table under each diagram say which requirement the arrow traces to.

## 10.1 [ARCH] Level 1: system context

Level: C4 L1. Audience: anyone new to the project. Why this matters: it shows who and what the system talks to, so a reviewer sees every outside dependency at once.

```mermaid
flowchart LR
  classDef app fill:#dbeafe,stroke:#1d4ed8,color:#111827
  classDef sre fill:#dcfce7,stroke:#15803d,color:#111827
  classDef ai fill:#f3e8ff,stroke:#7e22ce,color:#111827
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  user["Person: CRM user<br/>asks questions, reviews drafted tasks"]:::neutral
  sys["System: Customer Compass Java edition<br/>CRM API and AI assistant"]:::arch
  or["External: OpenRouter<br/>hosted chat models"]:::neutral
  gem["External: Google Gemini<br/>embedding model"]:::neutral
  rr["External, optional: hosted reranker<br/>Voyage or Cohere"]:::neutral
  otlp["External, optional: OTLP receiver<br/>Langfuse"]:::neutral
  py["External, optional: Python FastMCP server<br/>second tool server"]:::neutral

  user -->|"R1 uses via web app, HTTP JSON"| sys
  sys -->|"R2 chat completions, HTTPS JSON"| or
  sys -->|"R3 embed texts, HTTPS JSON"| gem
  sys -.->|"R4 rerank candidates, HTTPS JSON"| rr
  sys -.->|"R5 export spans, OTLP over HTTP"| otlp
  sys -.->|"R6 list and call tools, MCP over HTTP"| py
```

Caption: Figure 10.1, the Java edition in its surroundings. Dashed arrows are optional and off unless configured.

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 | The user reaches the API through the React web app | JFR-1 | [shared-assets](../../shared-assets.md) |
| R2 | Chat answers come from OpenRouter `:free` models through the gateway chain | JFR-3 | [ADR 0003](../../adr/0003-model-gateway.md) |
| R3 | Embeddings come from `gemini-embedding-001` | JFR-4 | [ADR 0004](../../adr/0004-documents-and-vector-store.md) |
| R4 | Optional reranker, settings `RERANK_PROVIDER` | JFR-5 | [ADR 0015](../../adr/0015-optional-reranker.md) |
| R5 | Optional tracing to an OTLP endpoint, off by default | JFR-12 | [ADR 0027](../../adr/0027-tracing-with-opentelemetry.md) |
| R6 | Optional second tool server when `MCP_FASTMCP_URL` is set | JFR-7 | [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md) |

Not drawn: Neo4j (only if E7 Graph RAG is on, [ADR 0057](../../adr/0057-graph-rag-java.md)); the Python edition itself, which can take port 8001 instead of this API ([shared-assets](../../shared-assets.md)).

## 10.2 [ARCH] Level 2: containers

Level: C4 L2. Audience: Technical Architect, SRE. Why this matters: it names the things that run and the data stores, which is what an operator has to start, watch and back up.

```mermaid
flowchart LR
  classDef app fill:#dbeafe,stroke:#1d4ed8,color:#111827
  classDef sre fill:#dcfce7,stroke:#15803d,color:#111827
  classDef ai fill:#f3e8ff,stroke:#7e22ce,color:#111827
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  user["Person: CRM user"]:::neutral
  web["Container: web app<br/>React and Vite, approach chooser"]:::app
  api["Container: API application<br/>Spring Boot 4, port 8001, MCP at /mcp"]:::arch
  pg[("Data store: Postgres 17<br/>CRM, audit, saver tables")]:::sre
  qd[("Data store: Qdrant<br/>document and keyword vectors")]:::ai
  cmp["Container: approach backends<br/>separate JDK processes, comparisons/"]:::arch
  or["External: OpenRouter"]:::neutral
  gem["External: Gemini embeddings"]:::neutral

  user -->|"R1 browser, HTTP"| web
  web -->|"R2 shared API contract, HTTP JSON"| api
  web -->|"R3 tool-calling route only when an approach is chosen, HTTP JSON"| cmp
  api -->|"R4 relational data and agent pause, JDBC"| pg
  api -->|"R5 vector and keyword search, gRPC"| qd
  api -->|"R6 chat completions, HTTPS"| or
  api -->|"R7 embeddings, HTTPS"| gem
  cmp -->|"R8 read CRM routes, HTTP JSON"| api
  cmp -->|"R9 chat completions, HTTPS"| or
```

Caption: Figure 10.2, what runs and what is stored. Postgres is a stateful container (watched by [SRE]); Qdrant holds the retrieval index ([AI]).

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1, R2 | Web app calls one fixed base address (port 8001); the Python edition can be run there instead | JFR-1 | [shared-assets](../../shared-assets.md) |
| R3 | Only the tool-calling route changes address when an approach is chosen; all other calls still go to the API | JFR-16 | [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md) |
| R4 | CRM tables, audit tables, `ingestion_runs`, and the saver's own tables | JFR-2, JFR-10, JFR-11 | [ADR 0002](../../adr/0002-crm-api-data-access.md), [0012](../../adr/0012-durable-pause-postgres-saver.md) |
| R5 | Spring AI vector store plus a second keyword collection; the port setting is named `QDRANT_GRPC_PORT` | JFR-4, JFR-5 | [ADR 0016](../../adr/0016-hybrid-search-keyword-collection.md); [justfile](../../../justfile) recipe comments |
| R6, R7 | Providers called from the API (gateway and ingestion) | JFR-3, JFR-4 | [ADR 0003](../../adr/0003-model-gateway.md), [0004](../../adr/0004-documents-and-vector-store.md) |
| R8, R9 | Backends never import the app; they read its CRM routes over HTTP and call a model directly | JFR-16 | [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md) |

Notes: the MCP server runs inside the API container, not as its own container ([ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md)). Deployment (hosts, networks, images) is not specified: TBD, see [01](../non-diagrams/01-architecture-document-plan.md) Part B.

## 10.3 [ARCH] Level 3: components of the API container

Level: C4 L3 for the API application. Audience: developers, Technical Architect, AI. Why this matters: it shows which part is responsible for what, so a change request can be pointed at the right place. Names are the class names the ADRs use; the package layout follows [ADR 0055](../../adr/0055-agents-nodes-graphs-layout.md) (agents, nodes, graphs, runs, runtime).

```mermaid
flowchart TB
  classDef app fill:#dbeafe,stroke:#1d4ed8,color:#111827
  classDef sre fill:#dcfce7,stroke:#15803d,color:#111827
  classDef ai fill:#f3e8ff,stroke:#7e22ce,color:#111827
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  ctl["Component: route controllers<br/>chat, agent, documents, CRM, tools, request id"]:::arch
  guard["Component: guard<br/>InputGuard, PromptGuard, ChatGuard, audit"]:::sre
  gw["Component: ModelGateway<br/>fallback chain, retries, call limit"]:::ai
  ret["Component: Retriever and VectorIndex<br/>dense, hybrid, floor, reranker"]:::ai
  ing["Component: ingestion services<br/>documents and knowledge bases"]:::ai
  tools["Component: ToolCallRunner<br/>MCP client, confirm rule"]:::arch
  mcp["Component: MCP server and CrmTools<br/>four tools, audit"]:::app
  agents["Component: agent runs<br/>AccountReviewRun, SupervisorRun, ApprovalRun"]:::ai
  trace["Component: Tracing facade<br/>OpenTelemetry, off by default"]:::sre

  pg[("Postgres")]:::sre
  qd[("Qdrant")]:::ai
  prov["Model providers"]:::neutral

  ctl -->|"R1 scan question and answer, in-process call"| guard
  ctl -->|"R2 generate answer, in-process call"| gw
  ctl -->|"R3 search chunks, in-process call"| ret
  ctl -->|"R4 tools chat loop, in-process call"| tools
  ctl -->|"R5 start or resume a run, in-process call"| agents
  ctl -->|"R6 ingest documents, in-process call"| ing
  tools -->|"R7 list and call tools, MCP streamable HTTP over loopback"| mcp
  agents -->|"R8 model calls and facts, in-process call"| gw
  agents -->|"R9 write task after yes, in-process call"| mcp
  gw -->|"R10 chat completions, HTTPS"| prov
  ret -->|"R11 similarity search, gRPC"| qd
  ing -->|"R12 embed then replace, gRPC and HTTPS"| qd
  guard -->|"R13 write audit rows, JDBC"| pg
  agents -->|"R14 save and resume pause, JDBC"| pg
  mcp -->|"R15 CRM reads and task writes, JDBC"| pg
  gw -.->|"R16 emit spans, in-process"| trace
```

Caption: Figure 10.3, components of the API and what each talks to. Tracing receives spans from the gateway, retriever, tools, guards and agent steps; only the gateway edge is drawn to keep the diagram readable.

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 | Every chat route ends with one guard call; question, chunks, tool results and answer are scanned | JFR-11, NFR-4 | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md) |
| R2 | One gateway for all model calls, including the classifier and router | JFR-3, NFR-2, NFR-7 | [ADR 0003](../../adr/0003-model-gateway.md), [0014](../../adr/0014-llm-classifier-and-agent-guard.md), [0056](../../adr/0056-virtual-threads-and-a-model-call-limit.md) |
| R3 | The same retriever serves `/chat/rag`, `/chat/crm`, the MCP `search_documents` tool and every knowledge base | JFR-4, JFR-5, JFR-14 | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md), [0017](../../adr/0017-knowledge-bases.md) |
| R4, R7 | The loop is an MCP client even of its own server: one loopback round trip per tool call | JFR-7, JFR-8 | [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md) |
| R5, R8, R9 | Agents call the same gateway and the same `CrmTools` methods the MCP server serves, so audit rows are identical | JFR-9, JFR-10, JFR-15 | [ADR 0011](../../adr/0011-agent-graph-on-langgraph4j.md), [0012](../../adr/0012-durable-pause-postgres-saver.md) |
| R6, R12 | Embed first in batches, then replace; knowledge-base ingestion never touches CRM tables | JFR-17, JFR-14 | [ADR 0053](../../adr/0053-ingestion-embeds-before-it-replaces.md), [0017](../../adr/0017-knowledge-bases.md) |
| R10 | The Spring AI client sits behind the one-method `ModelClient`; retries live in the gateway | JFR-3 | [ADR 0003](../../adr/0003-model-gateway.md) |
| R11 | Spring AI `VectorStore` search with a similarity threshold | JFR-4 | [ADR 0006](../../adr/0006-retrieval-and-rag-chat.md) |
| R13 | Guard failures never break a request; rows older than the retention are deleted at start-up | NFR-12 | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md) |
| R14 | LangGraph4j Postgres saver; tables created by the saver itself | JFR-10, NFR-6 | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md) |
| R15 | Tool audit table `tool_audit_log` | JFR-8, NFR-12 | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md) |
| R16 | One class knows OpenTelemetry; others call a static facade | JFR-12, NFR-8 | [ADR 0027](../../adr/0027-tracing-with-opentelemetry.md) |

Not drawn and TBD: the CRM data-access classes (ADR 0002 names JdbcClient and Flyway only), the exact controller list, the knowledge-base registry class names, and the E7 and E8 components.

## 10.4 [ARCH] Approach backends behind one HTTP face

Purpose: show how several implementations of one module sit behind one interface. Audience: Technical Architect, developers. Why this matters: it is the structural idea of J8. Readers can compare approaches because every approach answers the same requests the same way, and the main app never takes on the extra frameworks.

```mermaid
flowchart LR
  classDef app fill:#dbeafe,stroke:#1d4ed8,color:#111827
  classDef sre fill:#dcfce7,stroke:#15803d,color:#111827
  classDef ai fill:#f3e8ff,stroke:#7e22ce,color:#111827
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  web["Web app<br/>Approach chooser, approaches.ts"]:::app
  app["Main API<br/>the application itself, default"]:::arch
  face["Shared HTTP face<br/>comparisons/common: one route plus health"]:::arch
  hw["handWritten<br/>JDK and Jackson only, port 18101"]:::ai
  sa["withSpringAi<br/>Spring AI building blocks, port 18102"]:::ai
  lc["withLangchain4j<br/>LangChain4j, port 18103"]:::ai
  crm["CRM routes of the main API<br/>company summary and deals"]:::app

  web -->|"R1 default choice, HTTP JSON"| app
  web -->|"R2 chosen approach address, HTTP JSON"| face
  face -->|"R3 Chat.ToolChat call, in-process"| hw
  face -->|"R4 Chat.ToolChat call, in-process"| sa
  face -->|"R5 Chat.ToolChat call, in-process"| lc
  hw -->|"R6 read tools, HTTP JSON"| crm
  sa -->|"R7 read tools, HTTP JSON"| crm
  lc -->|"R8 read tools, HTTP JSON"| crm
```

Caption: Figure 10.4, the tool-calling module (J8.1) as the template. Each approach is its own backend process serving the same face; the face is shared code, drawn once.

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 | The default is the application; nothing changes when it is chosen | JFR-16 | [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md) |
| R2 | The chooser changes only the address of the tool-calling route | JFR-16 | ADR 0029, decision 5 |
| R3 to R5 | An approach implements one interface; everything approaches differ in is behind it | JFR-16, NFR-17 | ADR 0029, decision 2 |
| R6 to R8 | The same two read-only tools for every approach, reading the app's CRM routes | JFR-16 | ADR 0029, decision 3 |

Other modules follow the same pattern with their own face and ports: RAG ingestion (18111 to 18113) and RAG retrieval (18121 to 18123) per the [justfile](../../../justfile) comments, observability (18131 to 18133), agent graph (18141 to 18143, [ADR 0042](../../adr/0042-agent-with-approval-pause-comparison.md)), memory (18161 to 18163, [ADR 0050](../../adr/0050-conversation-memory-comparison.md)). Ports of J8.7 (18151 to 18154) are in the justfile comments; which pattern uses which port is TBD. `withLangGraph4j` exists only for graph and agent modules; a missing folder means the library has nothing there ([roadmap](../../roadmap.md), "Stage J8"). Known differences from the application's route (no guard, no tracing, no audit log, no model fallback, two tools): [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md).

## 10.5 Assumptions and open questions

- Assumption: ports 18101 to 18103 and the other ports are those named in the justfile comments and ADRs; they were not checked by running anything.
- Assumption: the Qdrant transport is gRPC because the setting is named `QDRANT_GRPC_PORT`; the ADRs do not say it in so many words. TBD.
- Open: container boundaries for deployment (none specified).
- Open: component list of the CRM data-access layer.

## 10.6 Before sharing

Confidentiality check, review assumptions, confirm classification label.
