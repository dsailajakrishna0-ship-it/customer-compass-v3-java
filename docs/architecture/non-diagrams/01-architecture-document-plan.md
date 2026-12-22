# 01 Architecture document plan (the decision file)

Classification: Private – Draft · Version 0.1 · Applies to: J0 to J8, E1, E3 · Audience: owner, Technical Architect, SRE, Security, AI, Product

[INDEX](../INDEX.md) · [Frozen specification](00-specification-frozen.md) · [NFR sheet](02-nfr-sheet.md) · [Conventions](03-conventions-and-colour-legend.md)

This is the file that decides which architecture documents this project needs and why. It works from the specification traits in [00.10](00-specification-frozen.md), not from code. Owners: TA = Technical Architect, SRE, SEC = Security, AI, PRD = Product.

## 01.1 [ARCH] Part A: decision rules (spec trait to document)

Why this matters: the same rules can be reused on the next project. A trait in the specification triggers a document; no trait, no document.

| Spec trait | Architecture document it triggers | Kind | Owner |
| --- | --- | --- | --- |
| Any system with users and external parties | C4 L1 context | Diagram | TA |
| More than one deployable or data store | C4 L2 containers | Diagram | TA |
| One container with several internal responsibilities that reviewers will ask about | C4 L3 components | Diagram | TA |
| Flows that cross three or more parties, or have failure paths that matter | Sequence diagrams | Diagram | TA |
| An object with a lifecycle and rules about moves (pause, resume, cool-down) | State machines | Diagram | TA |
| Persistent data | Data model (ERD) | Diagram | TA |
| Personal data present | PII register and data classification, retention | Diagram section plus non-diagram | SEC, TA |
| A deployment target | Deployment view | Diagram | TA, SRE |
| Untrusted input, external callers, or model-driven actions | Threat model, DFD, LLM-specific threats (prompt injection, data leakage, tool abuse) | Non-diagram, plus DFD diagram | SEC |
| A contract shared with consumers or another team | API and event contract summary | Non-diagram | TA |
| Several implementations behind one interface | Approach comparison architecture | Diagram section | TA |
| Quality goals that drive design | NFR sheet | Non-diagram | TA |
| Cost-bearing or rate-limited dependencies, or a deployment | Capacity and cost plan | Non-diagram | SRE |
| A service that must be operated | SLO/SLI sheet, runbooks, observability design | Non-diagram | SRE |
| Models, prompts, retrieval or agents | Evaluation and quality plan; model and prompt registry | Non-diagram | AI |
| Stored data that must survive failure | Disaster recovery | Non-diagram | SRE |
| More than one environment or a release process | Release and environment plan | Non-diagram | SRE |
| Many decisions over time | ADR index | Non-diagram | TA |
| Words that different people use differently | Glossary | Non-diagram | PRD |
| Open uncertainties with impact | Risk register | Non-diagram | TA, PRD |
| Requirements that must be checked against design | Traceability matrix | Non-diagram | TA |

## 01.2 [ARCH] Part B: decision for this project

Why this matters: each line says whether to spend effort now, later, or never, and which trait justifies it.

Legend: **Now** = Required now; **Later** = Required later (with trigger); **No** = Not needed (with reason). "Written" means included in this pull request.

| Candidate | Decision | Justification (trait, source) | Where |
| --- | --- | --- | --- |
| C4 L1 context | Now, written | Users and several external parties (OpenRouter, Gemini, optional reranker, receiver): [00.10](00-specification-frozen.md) | [10.1](../diagrams/10-c4-context-container-component.md) |
| C4 L2 containers | Now, written | Several containers: web app, API, Postgres, Qdrant, comparison backends | [10.2](../diagrams/10-c4-context-container-component.md) |
| C4 L3 components (API) | Now, written | The API holds gateway, guard, retrieval, MCP, agents, tracing; reviewers ask how they connect (ADR 0055 layout) | [10.3](../diagrams/10-c4-context-container-component.md) |
| Approach comparison architecture | Now, written | Several implementations behind one HTTP face (ADR 0029), JFR-16 | [10.4](../diagrams/10-c4-context-container-component.md) |
| Sequence diagrams | Now, written | Four flows with failure or guard paths: grounded chat, tools over MCP, agent confirm with durable pause, supervisor | [11](../diagrams/11-sequence-diagrams.md) |
| State machines | Now, written | Pause and resume (ADR 0012), run limits (ADR 0011), supervisor turns (ADR 0020), model cool-down (ADR 0003), tool-call status | [12](../diagrams/12-state-machines.md) |
| Data model with PII | Now, written | Two stores, personal data fields (contacts, interactions, audit excerpts) | [13](../diagrams/13-data-model-with-pii.md) |
| NFR sheet | Now, written | Quality attributes drive ADRs 0003, 0012, 0027, 0056 | [02](02-nfr-sheet.md) |
| Threat model (text) with LLM-specific threats | Now, written | Untrusted text reaches models; a model can propose writes; no authentication (ADR 0008, 0013) | [04](04-threat-model-llm.md) |
| Data classification and retention | Now, written as a section | Personal data fields exist (synthetic); only one retention rule is documented (90 days, ADR 0013) | [13.2](../diagrams/13-data-model-with-pii.md) PII register (proposal) |
| ADR index | Now, written | 58 ADRs with no index file | [INDEX](../INDEX.md) section "ADR index" |
| Traceability matrix | Now, partial | Delivered as "traces to" columns in 00, 02 and every diagram table; a standalone matrix is later | 00, 02, 10 to 13 |
| Evaluation and quality plan (AI) | Now, deferred | Models, retrieval, agents are central; the substance is in ADR 0025, 0026, 0028, 0054, 0019, 0022 and the testing guides, so a consolidating plan is next, owner AI | Part D |
| DFD (data flow diagram with trust boundaries) | Later | Trigger: authentication is designed, or any deployment, or the MCP endpoint is exposed beyond localhost | Planned 14 |
| Deployment view | Later | Trigger: first deployment target. Today "not deployed anywhere" ([SECURITY](../../../SECURITY.md)) | Planned |
| API and event contract summary | No (revisit) | The contract is the shared api-reference plus `contracts/`; Java-only routes are in [java-extensions](../../java-extensions.md); a generated description exists (ADR 0032). Revisit if Java-only routes grow or the Python edition changes | n/a |
| Ingestion flow diagram | Later (optional) | Trigger: a change to ingestion order or batching; ADR 0053 describes it in words | Planned |
| Observability design | No | Covered by ADR 0027 and the J8.4 ADRs 0039 to 0041; revisit with a deployment | n/a |
| Capacity and cost plan | Later | Trigger: deployment or a paid model; ADR 0056 numbers are "not measured" | Mentioned (Part C) |
| SLO/SLI sheet | Later | Trigger: deployment; there are no targets (gap G-1) | Mentioned |
| Runbooks | Later | Trigger: deployment. A smoke test and a testing guide exist for developers | Mentioned |
| Model and prompt registry (AI) | Later | Trigger: a second person changes prompts or models, or paid models are used. Prompts are the Python edition's "word for word" (ADR 0011) | Mentioned |
| Disaster recovery | No | Data is synthetic and re-creatable by Flyway and re-ingestion; the only live state is paused runs, which fall back to a direct write (ADR 0012). Revisit with real data | n/a |
| Release and environment plan | No | One environment (local Docker), releases not defined in the Java repo. Revisit when a deployment exists | n/a |
| Glossary | No | Shared with the Python edition's [A to Z terms](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/ai-terms.md); not duplicated | n/a |
| Risk register | Later | Trigger: before any real data or deployment; risks are currently spread over ADR "Consequences" sections. Owner TA with PRD | Mentioned |

## 01.3 [SRE] [SEC] [AI] [PRD] Part C: supporting documents that are only mentioned

Why this matters: these belong to other owners. They are listed so nothing is forgotten; none is written here.

| Document | Owner | Status | Trigger or note |
| --- | --- | --- | --- |
| SLO/SLI sheet | SRE | Not started | Deployment |
| Runbooks (model chain exhausted, Qdrant down, paused runs stuck) | SRE | Not started | Deployment; failure messages already exist in ADR 0008 |
| Capacity and cost plan | SRE | Not started | Deployment or paid models; use measured numbers, not ADR 0056 starting values |
| Observability design | SRE | Covered by ADR 0027 | Revisit with deployment |
| Release and environment plan | SRE | Not started | Deployment |
| Disaster recovery plan | SRE | Not started | Real data |
| Authentication and authorization design | SEC | Not started | Gap G-2; must precede any exposure |
| Secrets management and rotation | SEC | Partly in [CLAUDE.md](../../../CLAUDE.md) and [SECURITY](../../../SECURITY.md) | Deployment |
| DFD with trust boundaries | SEC | Planned (14) | See Part B |
| Red-team set growth beyond the 24 attack prompts | AI | Partly: [ADR 0025](../../adr/0025-evals-as-shared-files-and-replayable-baselines.md) | 13 of 24 attacks were not flagged by rules |
| Evaluation and quality plan | AI | Deferred (Part D) | Next document |
| Model and prompt registry | AI | Not started | See Part B |
| Judged answer quality evaluation | AI | Python ADR 0023 (judged evals); not in the Java edition yet ([ADR 0025](../../adr/0025-evals-as-shared-files-and-replayable-baselines.md): "decided after those" slices) | Owner decision |
| User guide and release notes | PRD | Stage guides in [docs/stages](../../stages/J1-skeleton-and-crm-api.md) cover learners | Optional |
| Risk register | TA, PRD | Not started | Real data or deployment |

## 01.4 [ARCH] Part D: written in this pull request, and deferred

Why this matters: it shows exactly how much of the "Required now" list is done.

| Document | Required now? | In this PR? | Reason if deferred |
| --- | --- | --- | --- |
| 00 Frozen specification | Yes | Written | n/a |
| 01 This plan | Yes | Written | n/a |
| 02 NFR sheet | Yes | Written | n/a |
| 03 Conventions and colour legend | Yes | Written | n/a |
| 04 Threat model (text, LLM-specific) | Yes | Written | n/a |
| 10 C4 context, container, component, approach view | Yes | Written | n/a |
| 11 Sequence diagrams (4) | Yes | Written | n/a |
| 12 State machines | Yes | Written | n/a |
| 13 Data model with PII register | Yes | Written | n/a |
| ADR index | Yes | Written inside the INDEX | n/a |
| Traceability matrix (standalone) | Partly | Partial only | The "traces to" columns cover it now; a standalone matrix is better made after the shared FR numbers exist (gap G-4) |
| Evaluation and quality plan | Yes | Deferred | Needs the owner's decision on the open J7.4 and J7.5 recordings; the evidence already exists in ADRs |

One document was dropped from the planned diagram set: none. A DFD was not written because Part B marks it Later.

## 01.5 What is shared with the Python edition (not repeated here)

| Shared topic | Where it lives | Link |
| --- | --- | --- |
| Product requirements, stages, API contract | Python `docs/roadmap.md`, `docs/api-reference.md` | [roadmap](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/roadmap.md), [api-reference](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md) |
| Overall system picture and "why two databases", "why cloud-only models" | Python `docs/architecture.md` | [architecture](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/architecture.md) |
| Technology alternatives | Python `docs/tech-stack.md` | [tech-stack](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/tech-stack.md) |
| Shared decisions (for example cloud-only models, knowledge bases, memory) | Python ADRs | [adr](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/tree/main/docs/adr) |
| Conventions, colour legend, document plan structure | The Python edition's architecture folder, being prepared in parallel | TBD (link when merged) |

The Java documents under `docs/architecture/` therefore describe only the Java stack, the parity rule, the extensions and the approach folders, and link to the shared specification for everything else.

## 01.6 Assumptions and open questions

- Assumption: "Required now" means needed for a reviewer to understand and judge the specification, not for production.
- Assumption: no deployment is planned soon, because [SECURITY](../../../SECURITY.md) says the project is not deployed anywhere.
- Open: does the owner want the evaluation and quality plan next, or the DFD, as the next document?
- Open: should the Python edition's plan reach the same decisions for the shared traits (a sibling plan exists; not compared).

## 01.7 Before sharing

Confidentiality check, review assumptions, confirm classification label.
