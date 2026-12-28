# Architecture documents: index

Classification: Private – Draft · Version 0.1 · Applies to: J0 to J8, E1, E3 · Audience: owner, Technical Architect, SRE, Security, AI, Product

This folder holds the architecture documents of the Java edition. They start from a frozen specification, and the specification decides which documents exist ([plan](non-diagrams/01-architecture-document-plan.md)). They describe only what is specific to the Java edition and link to the shared product specification in the Python edition [`customer-compass-v3`](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/tree/main/docs).

Why this matters: one page to find every document, see who owns it, and see which stage it covers.

Editable draw.io copies of the Mermaid diagrams: [drawio/README.md](drawio/README.md).

## How to read

1. [00 Frozen specification](non-diagrams/00-specification-frozen.md), what is Java-specific.
2. [01 Document plan](non-diagrams/01-architecture-document-plan.md), why these documents.
3. [10 C4 views](diagrams/10-c4-context-container-component.md), then [11 sequences](diagrams/11-sequence-diagrams.md), [12 state machines](diagrams/12-state-machines.md), [13 data model](diagrams/13-data-model-with-pii.md).
4. [02 NFR sheet](non-diagrams/02-nfr-sheet.md) and [04 threat model](non-diagrams/04-threat-model-llm.md).

Legend of tags and diagram colours: [03 Conventions](non-diagrams/03-conventions-and-colour-legend.md). Tags: `[APP]` business domain, `[SRE]` what on-call watches, `[AI]` models and agents, `[ARCH]` structure and contracts. The existing coloured squares for terms (concept, tool, data store, model) are a different code and are unchanged.

## Numbering rule

`NN` is a document and `NN.M` a section or diagram. Non-diagrams use 00 to 09, diagrams 10 to 19. Numbers are never reused; a withdrawn item is marked withdrawn. Next free: non-diagram 05, diagram 14 (planned for the DFD). Requirement ids `JFR-n` ([00](non-diagrams/00-specification-frozen.md)), `NFR-n` ([02](non-diagrams/02-nfr-sheet.md)), threat ids `TM-n` ([04](non-diagrams/04-threat-model-llm.md)), spec gaps `G-n` (00.12).

## Catalogue

Status: **Written** (in this folder), **Planned** (decided, not written), **Mentioned** (belongs to another owner, not written).

### Technical Architect

| Id | Document | Tag | Status |
| --- | --- | --- | --- |
| 00 | [Frozen specification, Java edition delta](non-diagrams/00-specification-frozen.md) | [ARCH] | Written |
| 01 | [Architecture document plan](non-diagrams/01-architecture-document-plan.md) | [ARCH] | Written |
| 02 | [NFR sheet](non-diagrams/02-nfr-sheet.md) | [ARCH] | Written |
| 03 | [Conventions and colour legend](non-diagrams/03-conventions-and-colour-legend.md) | [ARCH] | Written |
| 10 | [C4 context, containers, components, approach backends](diagrams/10-c4-context-container-component.md) (10.1 to 10.4) | [ARCH] | Written |
| 11 | [Sequence diagrams](diagrams/11-sequence-diagrams.md) (11.1 RAG, 11.2 tools, 11.3 agent pause, 11.4 supervisor) | [AI] | Written |
| 12 | [State machines](diagrams/12-state-machines.md) (12.1 to 12.6) | [ARCH] | Written |
| 13 | [Data model with PII register](diagrams/13-data-model-with-pii.md) | [ARCH] | Written |
| n/a | ADR index (below) | [ARCH] | Written |
| 14 | DFD with trust boundaries | [ARCH] | Planned (trigger: authentication design or deployment) |
| n/a | Deployment view | [ARCH] | Planned (trigger: first deployment) |
| n/a | Ingestion flow diagram | [AI] | Planned, optional |
| n/a | Standalone traceability matrix | [ARCH] | Planned (after shared FR numbers exist) |
| n/a | Risk register | [ARCH] | Mentioned (TA with Product) |

### Security

| Id | Document | Tag | Status |
| --- | --- | --- | --- |
| 04 | [Threat model with LLM-specific threats](non-diagrams/04-threat-model-llm.md) | [ARCH] | Written |
| n/a | Authentication and authorization design | [ARCH] | Mentioned |
| n/a | Secrets management and rotation | [SRE] | Mentioned |

### SRE

| Id | Document | Tag | Status |
| --- | --- | --- | --- |
| n/a | SLO/SLI sheet | [SRE] | Mentioned |
| n/a | Runbooks | [SRE] | Mentioned |
| n/a | Capacity and cost plan | [SRE] | Mentioned |
| n/a | Release and environment plan | [SRE] | Mentioned |
| n/a | Disaster recovery | [SRE] | Mentioned |

### AI

| Id | Document | Tag | Status |
| --- | --- | --- | --- |
| n/a | Evaluation and quality plan | [AI] | Planned (next; the evidence exists in ADRs 0019, 0022, 0025, 0026, 0028, 0054) |
| n/a | Model and prompt registry | [AI] | Mentioned |

### Product

| Id | Document | Tag | Status |
| --- | --- | --- | --- |
| n/a | Glossary | [APP] | Not needed here: shared with the Python edition's [A to Z terms](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/ai-terms.md) |

## Versions by stage

Which documents a stage affects. When a stage changes, update the listed documents and bump their version.

| Stage | Name | Documents affected |
| --- | --- | --- |
| J0 | Foundation | 00, 03 |
| J1 | Skeleton and CRM API | 00, 10.2, 10.3, 13 |
| J2 | Model layer | 00, 02 (NFR-2, NFR-7), 10.3, 11.1, 12.4 |
| J3 | Documents and RAG | 00, 10.3, 11.1, 13 (Qdrant stores), 02 (NFR-9, NFR-13) |
| J4 | Tools and MCP | 10.3, 11.2, 12.5, 04 (TM-3, TM-5) |
| J5 | The agent and durable pause | 10.3, 11.3, 12.1, 12.2, 13 (saver) |
| J6 | Guardrails and audit | 04, 10.3, 11.1, 13 (audit tables), 02 (NFR-4, NFR-12) |
| J7 | Evals and observability | 02 (NFR-4, NFR-9, NFR-10, NFR-8), 10.3 (tracing) |
| J8 | Each module built several ways | 10.4, 12.6, 02 (NFR-17), 04 (TM-17) |
| E1 | Multi-source RAG | 00, 10.3, 13 (knowledge-base collections), 11.4 note |
| E3 | Supervisor | 11.4, 12.3, 04 (TM-6) |
| E7, E8 (optional) | Graph RAG, Multimodal RAG | 13.3, 04 (TM-18); not yet drawn in 10 to 12 |

## Suggested next documents

1. Evaluation and quality plan (AI): consolidate the replayable evaluations; waits for the J7.4 and J7.5 recordings.
2. DFD with trust boundaries (14, Security): before any authentication work or exposure beyond localhost.
3. Standalone traceability matrix, after the shared FR numbers exist.
4. Deployment view, capacity and cost plan, SLO/SLI sheet, runbooks: together, when a deployment target is chosen.
5. E7 and E8 additions to 10.3 and 13 once their status is settled (gap G-3).

## ADR index

Generated from the first line of each file in [`docs/adr`](../adr). Decisions shared with the Python edition live in its own ADR folder.

| ADR | Title |
| --- | --- |
| [0001](../adr/0001-build-tooling.md) | Build tooling (Maven wrapper, Spotless, Checkstyle) |
| [0002](../adr/0002-crm-api-data-access.md) | How the Java CRM API reads data (Flyway, JdbcClient, Testcontainers) |
| [0003](../adr/0003-model-gateway.md) | The model gateway is our own small loop |
| [0004](../adr/0004-documents-and-vector-store.md) | documents, embeddings and the vector store (J3.1) |
| [0005](../adr/0005-reading-pdf-word-excel.md) | reading PDF, Word and Excel files (J3.2) |
| [0006](../adr/0006-retrieval-and-rag-chat.md) | retrieval and `POST /chat/rag` (J3.3) |
| [0007](../adr/0007-crm-copilot-and-company-scope.md) | the CRM copilot and the company scope (J3.4) |
| [0008](../adr/0008-mcp-tool-server-inside-the-api.md) | the MCP tool server runs inside the API (J4.1) |
| [0009](../adr/0009-tool-calling-in-the-model-layer.md) | tool calling in the model layer (J4.2) |
| [0010](../adr/0010-tools-chat-loop-and-confirm-rule.md) | the tools chat loop, the server registry and the confirm rule (J4.3) |
| [0011](../adr/0011-agent-graph-on-langgraph4j.md) | the agent graph runs on LangGraph4j (J5) |
| [0012](../adr/0012-durable-pause-postgres-saver.md) | the approval pause is saved in Postgres with the LangGraph4j saver (J5.2) |
| [0013](../adr/0013-rule-based-guard-and-audit-log.md) | a rule-based guard that neutralises and audits (J6.1) |
| [0014](../adr/0014-llm-classifier-and-agent-guard.md) | the optional LLM classifier and the agent's guard (J6.2) |
| [0015](../adr/0015-optional-reranker.md) | an optional hosted reranker, off by default (J3.5) |
| [0016](../adr/0016-hybrid-search-keyword-collection.md) | hybrid search with a second Qdrant collection of BM25 vectors (J3.6) |
| [0017](../adr/0017-knowledge-bases.md) | knowledge bases, each its own collection (E1.1) |
| [0018](../adr/0018-multi-source-routing-strategies.md) | three ways to decide where to search (E1.2) |
| [0019](../adr/0019-multi-source-strategy-results.md) | which way to decide where to search (E1.3 results) |
| [0020](../adr/0020-supervisor-with-specialist-agents.md) | a supervisor with specialist agents (E3.1) |
| [0021](../adr/0021-answer-team-and-supervisor-queries.md) | an answer team and supervisor-written search words (E3.2) |
| [0022](../adr/0022-supervisor-versus-pipeline-results.md) | the supervisor against the fixed pipeline (E3.3 results) |
| [0023](../adr/0023-per-corpus-similarity-floor.md) | a similarity floor for each knowledge base (E1.4) |
| [0024](../adr/0024-crm-similarity-floor-0-60.md) | the CRM similarity floor is 0.60 (E1.4 follow-up) |
| [0025](../adr/0025-evals-as-shared-files-and-replayable-baselines.md) | evals read the shared golden files and keep a replayable baseline (J7) |
| [0026](../adr/0026-retrieval-golden-set-over-http.md) | the retrieval golden set is scored over HTTP from a recording (J7.2) |
| [0027](../adr/0027-tracing-with-opentelemetry.md) | tracing with OpenTelemetry, off by default, never content (J7.3) |
| [0028](../adr/0028-guard-comparison-over-a-dry-run-route.md) | the guard comparison measures the app's own guard through a dry-run route (J7.4) |
| [0029](../adr/0029-comparison-backends-behind-one-http-face.md) | the comparison approaches are separate backends behind one shared HTTP face (J8.1a) |
| [0030](../adr/0030-tool-calling-with-spring-ai.md) | tool calling with Spring AI (J8.1b) |
| [0031](../adr/0031-tool-calling-with-langchain4j.md) | tool calling with LangChain4j (J8.1c) |
| [0032](../adr/0032-api-description-with-springdoc.md) | the API description, generated with springdoc |
| [0033](../adr/0033-rag-ingestion-comparison.md) | RAG ingestion, built several ways (J8.2) |
| [0034](../adr/0034-rag-ingestion-with-spring-ai.md) | RAG ingestion with Spring AI (J8.2b) |
| [0035](../adr/0035-rag-ingestion-with-langchain4j.md) | RAG ingestion with LangChain4j (J8.2c) |
| [0036](../adr/0036-rag-retrieval-comparison.md) | RAG retrieval, built several ways (J8.3) |
| [0037](../adr/0037-rag-retrieval-with-spring-ai.md) | RAG retrieval with Spring AI (J8.3b) |
| [0038](../adr/0038-rag-retrieval-with-langchain4j.md) | RAG retrieval with LangChain4j (J8.3c) |
| [0039](../adr/0039-observability-comparison.md) | observability, built several ways (J8.4) |
| [0040](../adr/0040-observability-with-spring-ai.md) | observability with Spring AI (J8.4b) |
| [0041](../adr/0041-observability-with-langchain4j.md) | observation with LangChain4j's own hooks (J8.4c) |
| [0042](../adr/0042-agent-with-approval-pause-comparison.md) | a simple agent with an approval pause, built several ways (J8.5) |
| [0043](../adr/0043-agent-with-langgraph4j.md) | a simple agent with an approval pause, with LangGraph4j (J8.5b) |
| [0044](../adr/0044-agent-with-langchain4j-agentic.md) | the agent with LangChain4j's agentic module (J8.5c) |
| [0045](../adr/0045-multi-agent-patterns-on-langgraph4j.md) | multi-agent patterns on LangGraph4j, frameworks by survey (J8.7) |
| [0046](../adr/0046-supervisor-on-langgraph4j-with-spring-ai.md) | the supervisor pattern on LangGraph4j with Spring AI (J8.7b) |
| [0047](../adr/0047-hierarchical-pattern-on-langgraph4j-with-spring-ai.md) | the hierarchical pattern on LangGraph4j with Spring AI (J8.7c) |
| [0048](../adr/0048-network-pattern-on-langgraph4j-with-spring-ai.md) | the network pattern on LangGraph4j with Spring AI (J8.7d) |
| [0049](../adr/0049-handoff-pattern-on-langgraph4j-with-spring-ai.md) | the handoff pattern on LangGraph4j with Spring AI (J8.7e) |
| [0050](../adr/0050-conversation-memory-comparison.md) | conversation memory in the lab, the shared contract and the hand-written path (J8.6a) |
| [0051](../adr/0051-conversation-memory-with-spring-ai.md) | conversation memory with Spring AI (J8.6b) |
| [0052](../adr/0052-conversation-memory-with-langchain4j.md) | conversation memory with LangChain4j (J8.6c) |
| [0053](../adr/0053-ingestion-embeds-before-it-replaces.md) | the application's ingestion embeds before it replaces, in batches of at most 100 |
| [0054](../adr/0054-tool-and-agent-golden-cases-over-http.md) | the tool and agent golden cases are scored over HTTP from a recording (J7.5) |
| [0055](../adr/0055-agents-nodes-graphs-layout.md) | agents, nodes, graphs and runs get their own packages, role-suffixed names, markers and a convention test |
| [0056](../adr/0056-virtual-threads-and-a-model-call-limit.md) | Tomcat on virtual threads, a model-call limit, and no blocking calls inside `synchronized` |
| [0057](../adr/0057-graph-rag-java.md) | Graph RAG on LangChain4j's graph modules and Neo4j (Java twin of Python ADR 0049) |
| [0058](../adr/0058-multimodal-rag-java.md) | Multimodal RAG by captions, on the existing model gateway (Java twin of Python ADR 0050) |

## Assumptions and open questions

- Assumption: statuses are as of 2026-12-22 and come from the documents named in each file; nothing was re-run.
- Open: owner decisions listed in each document's own open-questions section and the spec gaps G-1 to G-7 in [00](non-diagrams/00-specification-frozen.md).

## Before sharing

Confidentiality check, review assumptions, confirm classification label.
