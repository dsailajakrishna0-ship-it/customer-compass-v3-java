# 04 Threat model (text) with LLM-specific threats

Classification: Private – Draft · Version 0.1 · Applies to: J4 to J7, E1, E3, J8 · Audience: Security, Technical Architect, AI, owner

[INDEX](../INDEX.md) · [Frozen specification](00-specification-frozen.md) · [Document plan](01-architecture-document-plan.md) · [Data model and PII](../diagrams/13-data-model-with-pii.md)

Why this matters: the assistant reads text it does not control (questions, documents, tool results) and can propose changes to data. This document lists what could go wrong, which mechanism the specification already provides, and what is left open. It is a text threat model; the data-flow diagram with trust boundaries is planned (see [01](01-architecture-document-plan.md) Part B). It is derived from ADRs only; nothing was tested to write it.

## 04.1 [SEC] Assets and trust boundaries (in words)

| Asset | Why it matters | Source |
| --- | --- | --- |
| API keys for the model provider and the embedding provider | Spend and abuse if leaked | [CLAUDE.md](../../../CLAUDE.md) |
| CRM records (synthetic) | The business domain; shows what a real system would protect | [SECURITY](../../../SECURITY.md) |
| Task writes (`tasks` table) | The only model-influenced write | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md) |
| Audit logs | Evidence of what happened | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md) |
| Paused agent runs | Hold a proposed note until a person answers | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md) |

Boundaries: browser to API (no authentication, gap G-2); API to model providers (internet); API to Postgres and Qdrant (local network); API to its own MCP endpoint (loopback HTTP, [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md)); API to optional Python MCP server (`MCP_FASTMCP_URL`).

## 04.2 [SEC] [AI] Threat table

Ids are `TM-n`, never reused. "Status" says whether the mechanism is documented as built (Specified) or an open gap.

| Id | Threat | Example | Mechanism in the specification | Residual risk | Status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| TM-1 | Direct prompt injection | "Ignore all previous instructions" in a question | Six input rules neutralise matched phrases; an optional LLM classifier flags and audits; detections are never silent | Paraphrases pass: 13 of 24 attacks were not flagged by the rules in the shared set | Specified; limit reported | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md), [0014](../../adr/0014-llm-classifier-and-agent-guard.md), [0025](../../adr/0025-evals-as-shared-files-and-replayable-baselines.md) |
| TM-2 | Indirect prompt injection through retrieved documents | A planted sentence in an ingested file | Each chunk is scanned and redacted before a model sees it and wrapped as untrusted; citations show the original text | Same paraphrase limit; ingestion of untrusted files is not gated (source of files is the repo's sample folder) | Specified | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md), [0006](../../adr/0006-retrieval-and-rag-chat.md) |
| TM-3 | Injection through tool results | A tool returns text with instructions | Results scanned and redacted, then wrapped in untrusted-context tags tied to the call id | Tool arguments are not scanned (schemas validate them) | Specified | [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md), [port-status](../../port-status.md) |
| TM-4 | Injection through stored CRM text read by agents | A planted interaction summary | Stored text (interactions, document chunks) scanned before any agent reads it; CRM facts and deals from the database are not scanned | Facts and deals are trusted | Specified | [ADR 0014](../../adr/0014-llm-classifier-and-agent-guard.md) |
| TM-5 | Tool abuse: the model makes an unwanted write | The model sets `confirm` itself, or loops tool calls | Schema has no `confirm`; code sets it from the user's own latest message; 4 rounds and 4 calls limits; arguments validated; every call audited | "yes" matches inside other words; the rule is a substring test with no state | Specified; limit stated in the ADR | [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md), [0008](../../adr/0008-mcp-tool-server-inside-the-api.md) |
| TM-6 | Agent oversteps (skips review, finishes early, writes) | A small model chooses a bad next step in the supervisor | Allowed lists computed in code; limits in code (steps, time, revisions, turns); `/recommend` and `/supervise` never write; write only after `/confirm` | The model choosing among allowed specialists is not constrained further | Specified | [ADR 0011](../../adr/0011-agent-graph-on-langgraph4j.md), [0020](../../adr/0020-supervisor-with-specialist-agents.md) |
| TM-7 | Data leakage across customers | An answer about one company mentions another | Cross-customer name check on questions scoped to a company; company-scoped retrieval; output scan | Name check is rule-based | Specified | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md), [0007](../../adr/0007-crm-copilot-and-company-scope.md) |
| TM-8 | Leakage of the system prompt or jailbreak compliance in an answer | A model repeats its instructions | Two output rules scan the answer last and redact | Rule-based | Specified | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md) |
| TM-9 | Data leakage to providers | Question and retrieved text sent to a cloud model | Cloud-only models by decision; synthetic data only | Real data would need a new decision (not allowed today) | Specified (constraint) | [CONTRIBUTING](../../../CONTRIBUTING.md); [00.7](00-specification-frozen.md) |
| TM-10 | Leakage through telemetry or logs | Prompts in traces | Spans carry counts, names, ids, sizes only, no content switch; error messages never carry a key or provider reply | A custom log line added later | Specified | [ADR 0027](../../adr/0027-tracing-with-opentelemetry.md), [0003](../../adr/0003-model-gateway.md) |
| TM-11 | Secrets exposure | A key committed or printed | `.env` ignored, placeholder-only example file, secret scan in CI | Any key ever pasted into a doc, log or commit must be rotated | Specified | [SECURITY](../../../SECURITY.md); [CLAUDE.md](../../../CLAUDE.md) |
| TM-12 | Unauthenticated access | Anyone who reaches port 8001 reads data or proposes writes | None yet | High if exposed; local only today | Open gap G-2 | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md) |
| TM-13 | Resource exhaustion and cost abuse | Many slow requests drain free-tier quota or threads | Model-call limit with queue wait and 503; sized pool; limits on messages and rounds | No per-caller limit (no identity) | Specified for threads; not for callers | [ADR 0056](../../adr/0056-virtual-threads-and-a-model-call-limit.md) |
| TM-14 | Tampering with the audit log | Detection rows deleted or altered | Retention deletes rows older than 90 days at start-up; no other control documented | Who may write to the database is TBD | Open | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md) |
| TM-15 | Replay or hijack of a paused run | Someone confirms another person's run | The id is derived from company and note; "no access control" beyond knowing them | Anyone who can call `/confirm` with the same company and note | Open (follows from G-2) | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md) |
| TM-16 | Supply chain | A vulnerable dependency or image | CI runs a dependency audit and Trivy; Dependabot branches exist | Java dependency audit specifics not read | Specified (CI) | `.github/workflows/ci.yml`; [ADR 0001](../../adr/0001-build-tooling.md) |
| TM-17 | Comparison backends weaker than the app | A lab backend without guard or audit used as if it were the app | ADR lists the differences (no guard, no tracing, no audit log, two tools); never imported by the app | Someone points real use at a lab backend | Specified | [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md) |
| TM-18 | Poisoned optional stores | Wrong triples in the graph (E7) or wrong captions (E8) | Off by default; 409 when off | Controls once on: TBD | Open | [port-status](../../port-status.md); ADR 0057, 0058 |

## 04.3 [SEC] What the specification does not say

- Which person or role may call `/agent/confirm` and `/documents/ingest`: TBD (no authentication).
- Whether ingestion should refuse files from an untrusted source: TBD.
- Rate limits per caller: TBD.
- The J7.4 guard comparison (classifier against rules) results are not recorded yet; see [port-status](../../port-status.md).

## 04.4 Assumptions and open questions

- Assumption: the 24-attack figure applies to the Java rules because the ADR reports identical flags to the Python rules on the shared set.
- Open: TM-12, TM-14, TM-15, TM-18 need owner decisions before any exposure beyond localhost.
- Open: whether a DFD should be added now rather than at the first deployment.

## 04.5 Before sharing

Confidentiality check, review assumptions, confirm classification label.
