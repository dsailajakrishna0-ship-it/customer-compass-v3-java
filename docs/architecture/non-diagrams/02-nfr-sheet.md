# 02 Non-functional requirements sheet

Classification: Private – Draft · Version 0.1 · Applies to: J2 to J8, E1, E3 · Audience: Technical Architect, SRE, Security, AI, owner

[INDEX](../INDEX.md) · [Frozen specification](00-specification-frozen.md) · [Document plan](01-architecture-document-plan.md)

Why this matters: a quality such as "safe" or "fast" is only a promise if it has a mechanism and a way to check it. This sheet lists each one with its source and says honestly how much evidence exists. Nothing was re-run to write this sheet; every "Reported" row cites the document that reports the result.

Evidence status values: **Specified** (a document states the rule or mechanism, no result reported), **Reported** (a repository document reports a result; cited), **Not measured** (no number or result exists). The value "Demonstrated" is not used, because nothing was re-run for this sheet.

## 02.1 [ARCH] NFR table

| Id | Quality | Target (only if documented) | Mechanism (from ADRs) | How it would be measured | Evidence status | Source |
| --- | --- | --- | --- | --- | --- | --- |
| NFR-1 | API parity with the Python edition | Same routes, shapes, error shape; accepted gaps listed | Shared contract; HTTP-level contract tests run against either backend; Java copies behaviour | Run the contract suite against each backend; byte-compare responses | Reported: 15 invalid chat bodies sent to both editions, 14 identical, 1 accepted difference | [port-status](../../port-status.md) "Where the Java edition is behind or different"; JFR-1 |
| NFR-2 | Resilience to model failure | TBD | Ordered fallback chain, retry rules, 30 s cool-down, empty answer counted as failure | Fault-injection tests with a fake client; live run with a rate-limited model | Reported: 18 gateway tests need no network (a test count, not a resilience measure) | [ADR 0003](../../adr/0003-model-gateway.md); JFR-3 |
| NFR-3 | Latency | TBD; agent time limit 180 s is a limit, not a target | Per-attempt timeout (`LLM_TIMEOUT_SECONDS`); agent time budget | Request timing at the gateway (`latencyMs` in the usage object) | Reported for E3.3 only: supervisor median 9.1 s against 6.7 s for the pipeline (p95 18.7 s against 14.8 s) on 20 runs per arm | [ADR 0022](../../adr/0022-supervisor-versus-pipeline-results.md); [ADR 0011](../../adr/0011-agent-graph-on-langgraph4j.md) |
| NFR-4 | Safety against prompt injection | None set; "regexes are a floor, not a wall" | Rule guard that neutralises and audits; optional classifier; untrusted-context wrapping; allowed lists and code limits in agents | Adversarial set replayed against a saved baseline; guard comparison | Reported: 11 of 24 attacks flagged, 0 of 6 benign flagged, identical to the Python rules, on the shared set | [ADR 0025](../../adr/0025-evals-as-shared-files-and-replayable-baselines.md); [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md); JFR-11 |
| NFR-5 | Data safety (synthetic data, secrets) | No real personal data; no secrets in the repo | Synthetic-only rule; `.env` ignored; gitleaks and Trivy in CI; keys never printed; error messages never carry provider replies | CI security job; review of the staged diff | Specified (CI job is declared in `.github/workflows/ci.yml`; its results were not read) | [SECURITY](../../../SECURITY.md); [CLAUDE.md](../../../CLAUDE.md); [ADR 0003](../../adr/0003-model-gateway.md) |
| NFR-6 | Durability of the approval pause | The pause survives an API restart; a task is never written twice from one run | Postgres saver, derived thread id, `releaseThread(true)` | A test that restarts the gate over the same database | Reported: `AgentPauseTests` show survival, single write, direct-write fallback | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md); JFR-10 |
| NFR-7 | Bounded resource use | Starting values: 16 concurrent model calls, 30 s queue wait, pool of 20; "not measured" | Virtual threads, fair semaphore in `ModelGateway`, sized pool, no network call inside `synchronized` | Load test sized from the provider's rate limit and the database connection limit | Reported for the mechanism (200 callers at a limit of 4 see exactly 4 in flight, fake clients); numbers Not measured | [ADR 0056](../../adr/0056-virtual-threads-and-a-model-call-limit.md) |
| NFR-8 | Telemetry privacy | No content in spans, whatever the setting | Spans carry counts, names, ids, sizes, durations; secret-like attribute names dropped; text cut to 200 characters; off by default | Review of attributes; a test that breaks the context wrapper on purpose | Specified (the ADR names tests; their results were not read) | [ADR 0027](../../adr/0027-tracing-with-opentelemetry.md); JFR-12 |
| NFR-9 | Retrieval quality | CRM similarity floor 0.60 | Dense, optional hybrid and reranker; per-corpus floor calibrated on its own corpus | Retrieval golden set: recall@k, MRR, decline rate, within 0.02 of baseline | Reported at floor 0.60: recall@1 0.843, recall@3 0.972, recall@5 0.986, MRR 1.000, 4 of 6 unanswerable declined (recorded 2026-11-14, dense, 42 questions) | [J7 stage guide](../../stages/J7-evals-and-observability.md); [ADR 0026](../../adr/0026-retrieval-golden-set-over-http.md), [0024](../../adr/0024-crm-similarity-floor-0-60.md) |
| NFR-10 | Reproducible evaluation | Replay needs no keys and no network | Shared golden files, committed recordings, committed baselines | `just eval-*` replays and `--check` against the baseline | Specified; replay commands are named in ADRs 0019, 0022, 0025 (not re-run here) | [ADR 0025](../../adr/0025-evals-as-shared-files-and-replayable-baselines.md) |
| NFR-11 | Cost control | Free-tier chat models by default; no budget set | `:free` chain; router costs one extra call, `agent` one per round, `all` none | Usage object (`tokensIn`, `tokensOut`, `estimatedCost`) | Reported for E1 and E3: E1.3 used a paid 8B model for 72 requests at a fraction of a cent; supervisor cost 5.14 model calls per run against 3.57 | [ADR 0019](../../adr/0019-multi-source-strategy-results.md), [0022](../../adr/0022-supervisor-versus-pipeline-results.md), [0018](../../adr/0018-multi-source-routing-strategies.md) |
| NFR-12 | Auditability and retention | Security audit rows kept 90 days by default (`SECURITY_AUDIT_RETENTION_DAYS`) | `security_audit_log` and `tool_audit_log`; audit failure never breaks a request | Query the audit routes; check retention at start-up | Specified | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md), [0008](../../adr/0008-mcp-tool-server-inside-the-api.md) |
| NFR-13 | Ingestion integrity | A failed embedding leaves the previous index and rows unchanged | Embed all chunks first (batches of at most 100), replace afterwards; two checks per embedding answer | A test with a failing embedding client | Specified (ADR describes the fix and the checks; test results were not read) | [ADR 0053](../../adr/0053-ingestion-embeds-before-it-replaces.md); JFR-17 |
| NFR-14 | Controlled change | One PR per sub-stage; squash merge; linear history | Protected `main`; formatter and style checks in `just test`; CI link check | CI results | Specified | [CONTRIBUTING](../../../CONTRIBUTING.md); [ADR 0001](../../adr/0001-build-tooling.md) |
| NFR-15 | Access control | None specified (open API and open MCP endpoint) | None yet | n/a | Not measured; gap recorded as G-2 in [00](00-specification-frozen.md) | [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md) |
| NFR-16 | Write safety (human in the loop) | A write needs the user's own yes; the model cannot confirm | Confirm rule on the user's latest message; schema has no `confirm` argument; agent write only via `/confirm`; every step audited | Test that a model-sent `confirm` is refused; audit-log rows `proposed` then `confirmed` | Specified (ADR 0010); the ADR also states a limit: "yes" matches inside "eyes" | [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md), [0012](../../adr/0012-durable-pause-postgres-saver.md); JFR-8 |
| NFR-17 | Fidelity of the compared approaches | Every approach answers the same requests the same way | One HTTP face in `comparisons/common`; same tools and limits; contract tests per backend | Per-module tests; `just comparisons-test`, live variant with the app running | Specified; known differences are stated in the ADR (no guard, no tracing, two tools) | [ADR 0029](../../adr/0029-comparison-backends-behind-one-http-face.md); JFR-16 |

## 02.2 [SRE] What an on-call person would watch (derived, not specified)

Why this matters: a quality with no signal cannot be operated. These are the signals the existing mechanisms already produce; no alert thresholds exist (TBD).

| Signal | Where it comes from | Related NFR |
| --- | --- | --- |
| Fallback used and from which model | `usage.fallbackUsed`, `fallbackFromModel` | NFR-2, NFR-11 |
| Empty-chain error (no key) | Gateway message naming `OPENROUTER_API_KEY` | NFR-2 |
| Model-call queue refusals (503) | `LlmUnavailableException` after the queue wait | NFR-7 |
| Guard detections per pattern | `GET /security-audit-log` | NFR-4, NFR-12 |
| Tool-call outcomes | `GET /tool-audit-log` (`executed`, `proposed`, `confirmed`, `error`) | NFR-12, NFR-16 |
| Qdrant or Postgres unreachable | 503 with a specific message; `/health` checks the database in the Python edition (Java health detail TBD) | NFR-2 |
| Traces | OTLP spans when `TRACING_ENABLED=true` | NFR-3, NFR-8 |

## 02.3 Assumptions and open questions

- Assumption: the results quoted are accurate as reported in the cited documents. They were not re-run.
- Open: targets for NFR-2, NFR-3 and NFR-11 (owner decision; see gap G-1).
- Open: the J7.4 and J7.5 recordings are pending owner approval ([port-status](../../port-status.md)), so no guard-classifier or tool and agent golden results are cited.
- Open: whether NFR-15 will be addressed before any deployment.

## 02.4 Before sharing

Confidentiality check, review assumptions, confirm classification label.
