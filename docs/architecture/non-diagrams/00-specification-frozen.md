# 00 Frozen specification: Java edition delta

Classification: Private – Draft · Version 0.1 · Applies to: J0 to J8, E1, E3 (E7, E8 noted as in review) · Audience: owner, Technical Architect, SRE, Security, AI, Product

[INDEX](../INDEX.md) · [Document plan](01-architecture-document-plan.md) · [NFR sheet](02-nfr-sheet.md) · [Conventions](03-conventions-and-colour-legend.md)

Frozen as of 2026-12-22. This document is written from specification-level material only (READMEs, roadmap, port status, ADRs, stage guides, contracts). No source code was read to write it; where a fact exists only in code it is written `TBD` and listed in section 00.12.

## 00.0 How to read this

Why this matters: the product is specified once, in the Python edition. This file only says what is different or specific in the Java edition, so nobody has to keep two copies of the same specification in step.

Shared product specification (not repeated here), in the Python edition `customer-compass-v3`:

| Shared document | Link |
| --- | --- |
| Product overview | [README.md](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/README.md) |
| Roadmap (stages) | [docs/roadmap.md](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/roadmap.md) |
| Technology choices | [docs/tech-stack.md](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/tech-stack.md) |
| Architecture overview | [docs/architecture.md](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/architecture.md) |
| API reference (the contract) | [docs/api-reference.md](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md) |
| Decisions | [docs/adr/](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/tree/main/docs/adr) |

The Python files were read on the sibling checkout at commit `c5f937c`, which can differ from `main` on GitHub today. Anything this document says about them is "as read at that commit".

## 00.1 [ARCH] Purpose

Why this matters: a one-line purpose stops scope drift.

Provide the same CRM and AI assistant as the Python edition, built on Java (Spring Boot, Spring AI, Flyway, Postgres, Qdrant), so that one web app and one set of contract tests run against either backend and the two implementations can be read side by side. It is a learning project with synthetic data only. Source: [README](../../../README.md), [SECURITY](../../../SECURITY.md).

## 00.2 [ARCH] Scope

Why this matters: reviewers can tell quickly whether a question belongs here.

| In scope | Out of scope |
| --- | --- |
| Every route and tool of the shared contract, served by a Java backend ([port-status](../../port-status.md)) | Changing the shared contract (made first in the Python edition, [CLAUDE.md](../../../CLAUDE.md)) |
| Java-only extensions E1 (multi-source RAG) and E3 (supervisor) ([java-extensions](../../java-extensions.md)) | E2 (second vector database): reserved, not started ([java-extensions](../../java-extensions.md), "E2 (reserved)") |
| J8: seven modules each built several ways in `comparisons/` ([roadmap](../../roadmap.md), "Stage J8") | Future scope of J8: model layer, prompts and structured output, guardrails, long-term memory, streaming, multimodal ([roadmap](../../roadmap.md)) |
| Optional E7 Graph RAG and E8 Multimodal RAG, off by default, status "in review" ([port-status](../../port-status.md)) | Deployment anywhere: "not deployed anywhere" ([SECURITY](../../../SECURITY.md)) |
| Local run with Docker for Postgres and Qdrant ([testing-guide](../../testing-guide.md)) | Real personal data and local chat models (cloud-only, see 00.7) |

## 00.3 [APP] Functional requirements (Java edition)

Why this matters: each row is something a reviewer can check against a document. Ids are `JFR-n`, local to this repository.

| Id | Requirement | Source |
| --- | --- | --- |
| JFR-1 | Parity: the Java API serves the same routes, request and response shapes and error shape as the Python edition; the same React app and the same contract tests run against either backend. | [README](../../../README.md); [CLAUDE.md](../../../CLAUDE.md); [port-status](../../port-status.md) |
| JFR-2 | CRM API: company list and detail, tasks, health, in the shared shapes; schema and demo data equal to the Python edition's. | [roadmap](../../roadmap.md) J1; [ADR 0002](../../adr/0002-crm-api-data-access.md) |
| JFR-3 | Model gateway: ordered fallback chain across models, retry rules (no retry on 429, growing waits on timeout and 5xx, cool-down, empty answer counted as failure), usage footer, `/llm/models`, `/chat`. | [ADR 0003](../../adr/0003-model-gateway.md) |
| JFR-4 | Documents and RAG: ingest Markdown, PDF, Word, Excel with the same chunk counts as Python (19 documents, 33 chunks); grounded chat with citations; "nothing found" means no model call. | [ADR 0004](../../adr/0004-documents-and-vector-store.md), [0005](../../adr/0005-reading-pdf-word-excel.md), [0006](../../adr/0006-retrieval-and-rag-chat.md); [port-status](../../port-status.md) |
| JFR-5 | Retrieval options: hybrid search through a second keyword collection, optional hosted reranker, a similarity floor per corpus (CRM floor 0.60). | [ADR 0015](../../adr/0015-optional-reranker.md), [0016](../../adr/0016-hybrid-search-keyword-collection.md), [0023](../../adr/0023-per-corpus-similarity-floor.md), [0024](../../adr/0024-crm-similarity-floor-0-60.md) |
| JFR-6 | CRM copilot: company-scoped retrieval plus structured CRM facts. | [ADR 0007](../../adr/0007-crm-copilot-and-company-scope.md) |
| JFR-7 | Tool calling over MCP: an MCP server inside the API at `/mcp`; the chat loop is an MCP client of it; a server registry (`springboot`, optional `fastmcp`); arguments validated before any tool runs; limits of 4 rounds and 4 calls per reply. | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md), [0009](../../adr/0009-tool-calling-in-the-model-layer.md), [0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md); `contracts/mcp-tools.json` |
| JFR-8 | Confirm rule: a write (`create_followup_task`) happens only when the user's own latest message is affirmative; the model cannot set `confirm`; every tool call is audited. | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md), [0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md) |
| JFR-9 | Account follow-up agent: `/agent/recommend` never writes; `/agent/confirm` is the only write path; the run is a LangGraph4j graph with limits in code (defaults 8 steps, 180 s, 1 revision). | [ADR 0011](../../adr/0011-agent-graph-on-langgraph4j.md) |
| JFR-10 | Durable approval pause: a completed run waits in Postgres (LangGraph4j saver), survives an API restart, is resumed by `/confirm`, writes at most once; direct-write fallback when no paused run is found. | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md) |
| JFR-11 | Guardrails: rule-based prompt guard that neutralises and audits (never blocks), scan of question, chunks, tool results and answer; audit log with retention; optional LLM classifier (`GUARD_MODE`) that fails open; the same guard inside the agent. | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md), [0014](../../adr/0014-llm-classifier-and-agent-guard.md) |
| JFR-12 | Observability: OpenTelemetry spans (request, model call, retrieval, tool, guard, agent step), off by default, counts and names only, never content; the request id is the trace id. | [ADR 0027](../../adr/0027-tracing-with-opentelemetry.md) |
| JFR-13 | Evaluation: shared golden files, replayable recordings and saved baselines, scored over HTTP; adversarial set, retrieval golden set, guard comparison, tool and agent golden cases. | [ADR 0025](../../adr/0025-evals-as-shared-files-and-replayable-baselines.md), [0026](../../adr/0026-retrieval-golden-set-over-http.md), [0028](../../adr/0028-guard-comparison-over-a-dry-run-route.md), [0054](../../adr/0054-tool-and-agent-golden-cases-over-http.md) |
| JFR-14 | E1 multi-source RAG: a knowledge-base registry with one Qdrant collection each; `POST /chat/multi` with strategies `route`, `all`, `agent`. | [ADR 0017](../../adr/0017-knowledge-bases.md), [0018](../../adr/0018-multi-source-routing-strategies.md), [0019](../../adr/0019-multi-source-strategy-results.md) |
| JFR-15 | E3 supervisor: `POST /agent/supervise` with five specialists, allowed lists enforced in code, `SUPERVISOR_MAX_TURNS` (default 10), the same approval gate; plain questions run an answer team that fails closed on citations. | [ADR 0020](../../adr/0020-supervisor-with-specialist-agents.md), [0021](../../adr/0021-answer-team-and-supervisor-queries.md), [0022](../../adr/0022-supervisor-versus-pipeline-results.md) |
| JFR-16 | J8 approach backends: each compared module is a separate Maven module under `comparisons/`, never a dependency of the main app, serving a shared HTTP face; the web app has an "Approach" chooser. | [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md); [roadmap](../../roadmap.md) "Choosing an approach" |
| JFR-17 | Ingestion integrity: all chunks are embedded in batched calls first and the index is replaced only afterwards, so a failed embedding leaves the previous index intact. | [ADR 0053](../../adr/0053-ingestion-embeds-before-it-replaces.md) |
| JFR-18 | API description generated from the controllers (`/v3/api-docs`, `/swagger-ui.html`), switchable off. | [ADR 0032](../../adr/0032-api-description-with-springdoc.md) |
| JFR-19 | Optional features E7 Graph RAG (`/chat/graph`, `GRAPH_RAG`) and E8 Multimodal RAG (`/chat/images`, `MULTIMODAL_RAG`): off by default, 409 when off. | [port-status](../../port-status.md); [ADR 0057](../../adr/0057-graph-rag-java.md), [0058](../../adr/0058-multimodal-rag-java.md) |

### Mapping to the shared functional requirements (by title)

The sibling task that writes the Python edition's specification may number its FR-n differently, so this table maps by title and leaves the number as TBD. Titles are taken from the route headings of the shared [api-reference](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md).

| Shared FR title | Shared FR-n | Java JFR |
| --- | --- | --- |
| Health check | TBD | JFR-2 |
| Company list and detail | TBD | JFR-2 |
| General chat | TBD | JFR-3 |
| RAG chat with citations | TBD | JFR-4, JFR-5 |
| CRM copilot chat | TBD | JFR-6 |
| Tool-calling chat and MCP server list | TBD | JFR-7, JFR-8 |
| Agent recommend and confirm | TBD | JFR-9, JFR-10 |
| Security audit log, guardrail object | TBD | JFR-11 |
| Model catalog, usage object | TBD | JFR-3 |
| Document ingest, search, list, ingestion runs | TBD | JFR-4, JFR-17 |
| Tasks and tool audit log | TBD | JFR-8 |
| Conversation memory (Python extension E4.1) | TBD | Not in the Java application; lab only (J8.6, [ADR 0050](../../adr/0050-conversation-memory-comparison.md)) |
| Error shape and request id header | TBD | JFR-1 |
| Java-only (no shared FR) | n/a | JFR-12 to JFR-16, JFR-18, JFR-19 |

## 00.4 [ARCH] Quality attributes

Why this matters: these decide the mechanisms. Targets are in the [NFR sheet](02-nfr-sheet.md); a number appears only when a document gives it.

Parity (NFR-1), resilience to model failure (NFR-2), safety against prompt injection (NFR-4), durability of the approval pause (NFR-6), bounded resource use (NFR-7), privacy of telemetry (NFR-8), replayable evaluation (NFR-10), auditability (NFR-12), integrity of ingestion (NFR-13). No availability, latency or throughput targets are specified anywhere (spec gap G-1).

## 00.5 [ARCH] Parity rule

Why this matters: it is the one rule that makes the two editions comparable.

1. The API contract is shared with the Python edition. It is not changed in this repository; a change is made first in `customer-compass-v3`, then ported ([CLAUDE.md](../../../CLAUDE.md), "How work is done").
2. The same HTTP-level contract tests run against both backends; the Java edition "copies the behaviour, not the document" where the Python reference and the Python code differ ([port-status](../../port-status.md), "Contract gaps").
3. Java ports a Python stage only after that stage is merged there and the contract is stable ([roadmap](../../roadmap.md), "Rules for this plan").
4. Extensions (E1, E3, E7, E8, J7.3 tracing details, J8) add routes and settings but never change or remove a shared route or tool ([java-extensions](../../java-extensions.md)).
5. Accepted gaps are listed in [port-status](../../port-status.md): an invalid-JSON body error position, and `GET /documents/vector-search-info` not built.

## 00.6 [ARCH] Stack choices specific to Java

Why this matters: this is the main difference from the Python edition, and each choice has an ADR.

| Concern | Python edition | Java edition | Source |
| --- | --- | --- | --- |
| Language and framework | FastAPI, asyncpg, Alembic | Java 21 LTS, Spring Boot 4.1.x, JDBC, Flyway, Maven | [CLAUDE.md](../../../CLAUDE.md); [ADR 0001](../../adr/0001-build-tooling.md), [0002](../../adr/0002-crm-api-data-access.md) |
| Model gateway | LiteLLM Router | Own `ModelGateway` loop of about 120 lines over a one-method `ModelClient`; Spring AI client to OpenRouter | [ADR 0003](../../adr/0003-model-gateway.md) |
| Vector store | Qdrant client | Spring AI `VectorStore` on Qdrant; own collection `java_document_chunks`; hybrid via second collection | [ADR 0004](../../adr/0004-documents-and-vector-store.md), [0016](../../adr/0016-hybrid-search-keyword-collection.md) |
| Embeddings | `gemini-embedding-001`, 768 dimensions | Same model, through Spring AI | [ADR 0004](../../adr/0004-documents-and-vector-store.md) |
| MCP tool server | Two servers (FastMCP, a Spring Boot one) | One server inside the API at `/mcp`; `fastmcp` optional | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md), [0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md) |
| Agent engine and pause | LangGraph with a Postgres checkpointer | LangGraph4j 1.9.9 with the Postgres saver; two graphs (run and approval gate) | [ADR 0011](../../adr/0011-agent-graph-on-langgraph4j.md), [0012](../../adr/0012-durable-pause-postgres-saver.md) |
| Concurrency | Async | Tomcat on virtual threads, model-call limit, sized pool | [ADR 0056](../../adr/0056-virtual-threads-and-a-model-call-limit.md) |
| Tracing | OpenTelemetry and Langfuse with an optional content switch | OpenTelemetry directly; no content switch at all | [ADR 0027](../../adr/0027-tracing-with-opentelemetry.md) |
| Chat models | Cloud only | Cloud only: OpenRouter `:free` chat models | [CLAUDE.md](../../../CLAUDE.md) |
| Web app | React and Vite | Copy of the Python edition's, with an added Approach chooser | [shared-assets](../../shared-assets.md); [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md) |

Versions quoted come from the ADRs and CLAUDE.md on the date they were written and were not re-checked.

## 00.7 [ARCH] Constraints

Why this matters: constraints are decisions nobody wants to relitigate.

- Synthetic data only; never commit secrets or real personal data ([CONTRIBUTING](../../../CONTRIBUTING.md), [SECURITY](../../../SECURITY.md)).
- Cloud-only models: a Google key (`GOOGLE_API_KEY`, embeddings) and an OpenRouter key (`OPENROUTER_API_KEY`, chat). Without a chat key the chat routes answer with a clear message ([CLAUDE.md](../../../CLAUDE.md); [ADR 0003](../../adr/0003-model-gateway.md)).
- Free-tier limits apply and are checked on each provider's page before adopting anything ([CLAUDE.md](../../../CLAUDE.md)).
- One pull request per sub-stage, squash-merged by the owner; `main` is protected ([CONTRIBUTING](../../../CONTRIBUTING.md)).
- No second AI framework enters the main application; frameworks under comparison live in `comparisons/` ([ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md)).
- No authentication on the API or the MCP endpoint yet; "a later stage (roadmap 6.1)" ([ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md)). The Java roadmap has no stage 6.1 (its J6 is guardrails and audit), so the reference is unclear (gap G-2).

## 00.8 [ARCH] Decisions already taken

Why this matters: later documents cite these instead of re-arguing them. All 58 ADRs are listed in the [INDEX](../INDEX.md). The ones that shape this specification:

| ADR | Decision in one line |
| --- | --- |
| [0003](../../adr/0003-model-gateway.md) | Own small gateway loop, not Resilience4j or a routing proxy |
| [0008](../../adr/0008-mcp-tool-server-inside-the-api.md) | MCP server inside the API, no separate service |
| [0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md) | The user's words, not the model's, confirm a write |
| [0011](../../adr/0011-agent-graph-on-langgraph4j.md), [0012](../../adr/0012-durable-pause-postgres-saver.md) | LangGraph4j graph; pause saved in Postgres under a derived thread id |
| [0013](../../adr/0013-rule-based-guard-and-audit-log.md), [0014](../../adr/0014-llm-classifier-and-agent-guard.md) | Neutralise and audit, never block; classifier flags only and fails open |
| [0017](../../adr/0017-knowledge-bases.md), [0018](../../adr/0018-multi-source-routing-strategies.md) | One collection per knowledge base; three routing strategies |
| [0020](../../adr/0020-supervisor-with-specialist-agents.md) | Supervisor is a model; its choices are enforced by allowed lists in code |
| [0027](../../adr/0027-tracing-with-opentelemetry.md) | Tracing off by default; spans never carry content |
| [0029](../../adr/0029-comparison-backends-behind-one-http-face.md) | Approach backends are separate modules behind one HTTP face |
| [0045](../../adr/0045-multi-agent-patterns-on-langgraph4j.md) | J8.7 multi-agent patterns on LangGraph4j with Spring AI as the model layer |
| [0053](../../adr/0053-ingestion-embeds-before-it-replaces.md) | Embed first, replace the index afterwards |
| [0055](../../adr/0055-agents-nodes-graphs-layout.md) | Agents, nodes, graphs and runs get their own packages and role-suffixed names |
| [0056](../../adr/0056-virtual-threads-and-a-model-call-limit.md) | Virtual threads plus an explicit model-call limit |

## 00.9 [ARCH] Version lineage

Why this matters: it tells a reader which stage introduced which capability, so documents can say "applies to J5 and later".

| Stage | What it adds | Ports (Python) | Status | Source |
| --- | --- | --- | --- | --- |
| J0 | Repo, shared assets, CI | Stage 0 | Merged | [roadmap](../../roadmap.md) |
| J1 | Spring Boot skeleton, Postgres and Flyway, CRM API | Stage 0 base | Merged | roadmap |
| J2 | Model layer, `/llm/models`, `/chat`, HTTP contract tests | Stage 1, 3.1 | Merged | roadmap |
| J3 | Documents and RAG (J3.1 to J3.6: Markdown, PDF/Word/Excel, retrieval, CRM copilot, reranker, hybrid) | Stage 4 | Merged | roadmap |
| J4 | Tools and MCP | Stage 2 | Merged | roadmap |
| J5 | Agent graph and durable pause (J5.1, J5.2) | Stage 3.2 | Merged | roadmap |
| J6 | Guard and audit (J6.1), agent guard and classifier (J6.2) | V2 base | Merged | roadmap |
| J7 | Evals and tracing: J7.1 to J7.4 merged; J7.5 harness built, recording pending owner approval | Stage 5 | Partly open | roadmap; [port-status](../../port-status.md) |
| J8 | Seven modules built several ways (J8.1 to J8.7), first round merged | none | First round merged | roadmap |
| E1 | Multi-source RAG (E1.1 to E1.4) | none | Merged | [java-extensions](../../java-extensions.md) |
| E3 | Supervisor (E3.1 to E3.3) | none | Merged | java-extensions |
| E7, E8 | Graph RAG, Multimodal RAG | Python ADRs 0049, 0050 | In review per port-status; roadmap says E7 merged (PR #95) | port-status; roadmap (conflict, gap G-3) |

Comparison approaches (J8): `handWritten`, `withSpringAi`, `withLangchain4j`, `withLangGraph4j`; J8.7 uses `multi-agent/{supervisor, hierarchical, network, handoff}/withLangGraph4jSpringAi`. An approach exists only where its library has the feature ([roadmap](../../roadmap.md), "Stage J8").

Open ports (from [port-status](../../port-status.md)): J7.4 and J7.5 recordings need approval; E7 and E8 in review; `GET /documents/vector-search-info` not built (accepted gap); invalid-JSON body error position differs (accepted gap); the Python-edition columns of the table were last checked on 2026-11-07 and not re-checked on 2026-11-28.

## 00.10 [ARCH] Spec traits

Why this matters: these traits are the input to the [document plan](01-architecture-document-plan.md). Each trait that is present triggers architecture documents.

| Trait | Present? | Detail | Source |
| --- | --- | --- | --- |
| Data stores | Yes | Postgres 17 (relational, audit, saver tables), Qdrant (document vectors and keyword vectors); Neo4j only if E7 is on | [CLAUDE.md](../../../CLAUDE.md); ADR 0004, 0016, 0057 |
| Async or long-running flows | Yes | Agent runs up to 180 s; a run pauses for a person and survives a restart; model fallback and retries | ADR 0011, 0012, 0003 |
| External integrations | Yes | OpenRouter (chat), Google Gemini (embeddings), optional hosted reranker, optional OTLP receiver (Langfuse), optional Python FastMCP server, optional Neo4j | ADR 0003, 0004, 0015, 0027, 0010, 0057 |
| PII | Present by design, synthetic | Contacts (name, email, job title), interaction text, user questions stored as short audit excerpts | [shared api-reference](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md); ADR 0013; [SECURITY](../../../SECURITY.md) |
| AI components | Yes | Chat models, embeddings, reranker, guard classifier, three-agent pipeline, supervisor with five specialists, router | ADR 0003, 0011, 0014, 0018, 0020 |
| Untrusted text reaching a model | Yes | Questions, retrieved chunks, tool results, CRM interactions | ADR 0013, 0014 |
| Model-driven actions with side effects | Yes, gated | `create_followup_task` only after the user's yes; agent write only after `/confirm` | ADR 0010, 0012 |
| Multiple implementations behind one HTTP face | Yes | Approach backends in `comparisons/`; two editions behind the shared contract | ADR 0029; [README](../../../README.md) |
| Authentication and authorization | No (gap) | Open API, open MCP endpoint | ADR 0008 |
| Multi-tenant | No | One CRM; knowledge bases are corpora, not tenants (ADR 0017 rejects a tenant concept) | ADR 0017 |
| Deployment target | None | "not deployed anywhere"; local Docker | [SECURITY](../../../SECURITY.md) |
| Public API consumers beyond the web app | MCP clients possible | The MCP endpoint speaks a standard protocol | ADR 0010 |
| Evaluation and quality gates | Yes | Replayable baselines | ADR 0025 |

## 00.11 Priorities

Not specified in any document read (no MoSCoW or release ordering beyond stage order). TBD.

## 00.12 Spec gaps found while writing this document

| Id | Gap |
| --- | --- |
| G-1 | No availability, latency, throughput or cost targets exist for the Java API (only unmeasured starting values in ADR 0056 and agent limits in ADR 0011). |
| G-2 | ADR 0008 defers authentication to "roadmap 6.1"; the Java roadmap has no such stage (J6 is guardrails and audit), so where authentication is planned is unclear. |
| G-3 | E7 status differs: [port-status](../../port-status.md) says "In review (this PR)"; [roadmap](../../roadmap.md) says "Merged (PR #95)". |
| G-4 | The shared FR numbers are not available (mapped by title). |
| G-5 | Library versions in ADRs and CLAUDE.md (Spring Boot 4.1.x, Spring AI 2.0.x, LangGraph4j 1.9.9) were not checked against the build files, which are outside the allowed inputs. |
| G-6 | Database column lists are not specified in a Java document; only the shared response shapes and ADR mentions exist (see [13](../diagrams/13-data-model-with-pii.md)). |
| G-7 | Saver table names and columns (LangGraph4j Postgres saver, `createTables(true)`) are not documented in the repo documents read. |

## 00.13 Assumptions and open questions

- Assumption: the Python edition at commit `c5f937c` is the intended shared specification.
- Assumption: "J7.5 harness built" in the roadmap and port-status is current as of 2026-12-22; both say status as of 2026-11-28 or later and were not re-run.
- Open: is E7 merged or in review (G-3)?
- Open: is there an intended authentication stage for the Java edition (G-2)?
- Open: which availability or latency numbers, if any, does the owner want (G-1)?

## 00.14 Before sharing

Confidentiality check, review assumptions, confirm classification label.
