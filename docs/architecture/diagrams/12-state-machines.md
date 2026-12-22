# 12 State machines

Classification: Private – Draft · Version 0.1 · Applies to: J2 (gateway), J4 (tool write), J5 (agent and pause), E3 (supervisor), J8.5 (lab agent) · Audience: Technical Architect, SRE, AI

[INDEX](../INDEX.md) · [Conventions](../non-diagrams/03-conventions-and-colour-legend.md) · [Sequences](11-sequence-diagrams.md) · [C4 views](10-c4-context-container-component.md)

Why this matters: a state machine says which moves are legal. For a pause that survives a restart, a model that is benched after a failure, and a write that needs a yes, the legal moves are the design.

Rule for this file: only states and moves that a repository document defines are drawn. Where a document is silent the diagram leaves it out and the section "Left out on purpose" says so. Each section names its domain tag; state diagrams use Mermaid classDef colours for the states, with the same five domain colours as in [03.2](../non-diagrams/03-conventions-and-colour-legend.md). Moves are labelled with the event, and the table under each diagram traces them to requirements.

Legend: blue = [APP], green = [SRE], purple = [AI], amber = [ARCH], grey = terminal states or neutral.

## 12.1 [AI] Account follow-up agent run (first graph)

Purpose and audience: the life of one `/agent/recommend` run up to the point where it hands over to the approval gate. Audience: AI, Technical Architect. Source: [ADR 0011](../../adr/0011-agent-graph-on-langgraph4j.md) (nodes and limits), shared [api-reference](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md) (`status` values).

```mermaid
stateDiagram-v2
  classDef ai fill:#f3e8ff,stroke:#7e22ce,color:#111827
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  [*] --> Classify : R1 request arrives
  Classify --> Evidence : R2 account request
  Classify --> DirectAnswer : R3 simple question, route direct
  Evidence --> Documents : R4 facts and deals loaded
  Documents --> Analyze : R5 stored text and chunks scanned and read
  Analyze --> Review : R6 recommendation made
  Review --> PrepareRevision : R7 reviewer says revise, one revision allowed
  PrepareRevision --> Analyze : R8 second attempt
  Review --> Draft : R9 approved or out of revisions
  Draft --> Completed : R10 note drafted, handed to the approval gate
  Classify --> CompanyNotFound : R11 no customer found
  Evidence --> BudgetExceeded : R12 step budget used, default 8
  Analyze --> TimedOut : R13 time limit reached, default 180 s

  class Classify,Evidence,Documents,Analyze,Review,PrepareRevision,Draft ai
  class DirectAnswer,Completed arch
  class CompanyNotFound,BudgetExceeded,TimedOut neutral
```

Caption: Figure 12.1, the pipeline as nodes. The limit moves (R12, R13) are drawn from one node each for readability; the budget is checked before every step, so they can happen from any working state.

| Move | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 to R10 | Node names `classify`, `evidence`, `documents`, `analyze`, `review`, `prepare_revision`, `draft`, with a single bounded loop back to the analyst | JFR-9 | ADR 0011 |
| R3 | `route: direct` for simple questions | JFR-9 | shared api-reference, `/agent/recommend` |
| R7, R8 | At most 1 revision (`AGENT_MAX_REVISIONS`) | JFR-9 | ADR 0011 |
| R11, R12, R13 | `status` is one of `completed`, `company_not_found`, `budget_exceeded`, `timed_out`; the last three return a partial trace | JFR-9, NFR-3 | shared api-reference |

Left out on purpose: which node first detects "company not found" (R11 is drawn from `classify`; the ADR says only that the company is found in the cleaned text after `classify`, so the node is TBD); the order of `evidence` before `documents` follows the order the ADR lists the nodes; the conditions on the Review split follow ADR 0020's description of the reviewer's two code rules (details TBD). A run stopped by a time limit abandons the thread, which stops at its next step (ADR 0011).

## 12.2 [ARCH] Approval pause (second graph, durable)

Purpose and audience: the pause that survives a restart. Audience: Technical Architect, SRE, Security. Source: [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md), [J5 stage guide](../../stages/J5-agent.md) (J5.2 flow).

```mermaid
stateDiagram-v2
  classDef app fill:#dbeafe,stroke:#1d4ed8,color:#111827
  classDef sre fill:#dcfce7,stroke:#15803d,color:#111827
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  [*] --> Paused : R1 recommend completes, saved in Postgres under the derived id
  Paused --> Paused : R2 same company and note again, same id, still one run
  Paused --> AnswerRecorded : R3 confirm finds the run, updateState and resume
  AnswerRecorded --> Writing : R4 answer is yes, write node runs
  AnswerRecorded --> Ended : R5 answer is no, nothing written
  Writing --> Ended : R6 task created, audit row written
  Ended --> Released : R7 releaseThread removes the checkpoints
  [*] --> NoPausedRun : R8 confirm arrives, no saved run found
  NoPausedRun --> DirectWrite : R9 answer is yes, write directly
  NoPausedRun --> Ended : R10 answer is no, nothing written
  DirectWrite --> Ended : R11 task created

  class Paused sre
  class AnswerRecorded,NoPausedRun arch
  class Writing,DirectWrite app
  class Ended,Released neutral
```

Caption: Figure 12.2, the life of one proposal. A restart can happen while the state is `Paused`; the saved run is still there.

| Move | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 | Graph compiled with `interruptBefore("human_approval")` and the `PostgresSaver` | JFR-10, NFR-6 | ADR 0012 |
| R2 | "Pausing the same run twice reuses the same id, so it stays one run" | JFR-10 | ADR 0012 |
| R3 | Resume uses the config returned by `updateState`, not the old one | JFR-10 | ADR 0012 |
| R4 to R6 | The `write` node runs only when the answer is yes; it calls the same `CrmTools` method as before | JFR-8, NFR-16 | ADR 0012 |
| R7 | A finished run is released, so a repeated confirm finds nothing: a task is never written twice from one run | NFR-6, NFR-16 | ADR 0012 |
| R8 to R11 | Not found (restart without the saved run, note edited, other company): write directly as J5.1 did; declining writes nothing in both paths | JFR-10 | ADR 0012 |

Left out on purpose: whether a declined run is released (R5 to R7 assumes the run reaches its end; ADR 0012 says "once it reaches the end", TBD for the decline path); saver table names and checkpoint contents (TBD, gap G-7 in [00](../non-diagrams/00-specification-frozen.md)).

## 12.3 [AI] Supervisor turn cycle

Purpose and audience: the moves of a supervised run (E3). Audience: AI, Technical Architect. Source: [ADR 0020](../../adr/0020-supervisor-with-specialist-agents.md).

```mermaid
stateDiagram-v2
  classDef ai fill:#f3e8ff,stroke:#7e22ce,color:#111827
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  [*] --> Deciding : R1 START edge to the supervisor
  Deciding --> CrmFacts : R2 first turn, only crm_facts allowed
  Deciding --> Researcher : R3 at most twice, before the analyst
  Deciding --> Analyst : R4 evidence exists
  Deciding --> Reviewer : R5 recommendation not yet reviewed
  Deciding --> Drafter : R6 approved, or out of revisions
  CrmFacts --> Deciding : R7 back to the supervisor
  Researcher --> Deciding : R8 back to the supervisor
  Analyst --> Deciding : R9 back to the supervisor
  Reviewer --> Deciding : R10 back to the supervisor
  Drafter --> Deciding : R11 back to the supervisor
  Deciding --> Finished : R12 FINISH, note exists or no customer found
  Deciding --> LimitReached : R13 turn, time or revision limit

  class Deciding arch
  class CrmFacts,Researcher,Analyst,Reviewer,Drafter ai
  class Finished,LimitReached neutral
```

Caption: Figure 12.3, the standard supervisor topology: every specialist returns to the supervisor. The label on each move is the precondition code checks before allowing it.

| Move | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 to R12 | `START` to supervisor, conditional edge to each specialist or the end, edge from each specialist back | JFR-15 | ADR 0020 |
| R2 to R6 | Preconditions are computed in code; the first allowed entry is what the fixed pipeline would do next | JFR-15, NFR-16 | ADR 0020 |
| R3 | Research cap of two | JFR-15 | ADR 0020 |
| R12 | A completed run waits at the [approval gate](#122-arch-approval-pause-second-graph-durable) | JFR-10 | ADR 0020 |
| R13 | `SUPERVISOR_MAX_TURNS` default 10; a limit ends the run with `budget_exceeded` or `timed_out` and its trace | JFR-15 | ADR 0020 |

Left out on purpose: the answer team for plain questions (ADR 0021 describes it in words only); the exact "revise" loop with a second research round ("after a revise, whether to research again before the analyst's second try", ADR 0020) because it is a decision inside `Deciding`, not a separate state.

## 12.4 [SRE] Model state in the gateway

Purpose and audience: what the gateway does with one model in the chain. Audience: SRE, AI. Source: [ADR 0003](../../adr/0003-model-gateway.md), table "Behaviour". State is per process: a second replica would keep its own bench list.

```mermaid
stateDiagram-v2
  classDef sre fill:#dcfce7,stroke:#15803d,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  [*] --> Available : R1 in the chain
  Available --> Attempting : R2 a request needs a model, call permit held
  Attempting --> Available : R3 non-empty answer
  Attempting --> Available : R4 empty answer, counted as a failure, not benched
  Attempting --> Waiting : R5 timeout or 5xx, retries left
  Waiting --> Attempting : R6 wait 1 s then 2 s, doubling
  Attempting --> Benched : R7 429, no retry
  Attempting --> Benched : R8 retries used up
  Attempting --> Benched : R9 auth, bad request or other error
  Benched --> Available : R10 after LLM_COOLDOWN_SECONDS, default 30

  class Available,Attempting,Waiting sre
  class Benched neutral
```

Caption: Figure 12.4, one model's view. In every failure move the gateway tries the next model at once; when every model failed it raises one error naming the models tried.

| Move | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R2 | A fair semaphore limits concurrent calls (default 16); waiting longer than 30 s gives a "try again" error | NFR-7 | [ADR 0056](../../adr/0056-virtual-threads-and-a-model-call-limit.md) |
| R4 | Empty answer counts as a failure of that model without benching it | JFR-3, NFR-2 | ADR 0003 |
| R5, R6, R8 | `LLM_MAX_RETRIES` default 2, `LLM_RETRY_MIN_SECONDS` doubling | JFR-3 | ADR 0003 |
| R7, R9 | No retry; benched; next model | JFR-3 | ADR 0003 |
| R10 | Benched models are skipped, then tried again | JFR-3 | ADR 0003 |

## 12.5 [APP] Follow-up task write (tool path) and audit statuses

Purpose and audience: the statuses of `create_followup_task`. Audience: Security, Product. Source: [ADR 0008](../../adr/0008-mcp-tool-server-inside-the-api.md), [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md), shared api-reference (`GET /tool-audit-log`).

```mermaid
stateDiagram-v2
  classDef app fill:#dbeafe,stroke:#1d4ed8,color:#111827
  classDef sre fill:#dcfce7,stroke:#15803d,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  [*] --> Proposed : R1 tool called with confirm false, nothing written
  Proposed --> Confirmed : R2 the user's next message is affirmative, task written
  [*] --> Error : R3 refused or failed, for example company not found
  [*] --> Executed : R4 a read tool ran

  class Proposed,Confirmed app
  class Error sre
  class Executed neutral
```

Caption: Figure 12.5, audit statuses. Each move is one row in `tool_audit_log`; `Proposed` and `Confirmed` are two rows of a two-turn flow, not a stored object.

| Move | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1, R2 | A write happens only when `confirm` is true, set by code from the user's own latest message | JFR-8, NFR-16 | ADR 0008, 0010 |
| R3 | Refusals are audited too | NFR-12 | ADR 0008 |
| R4 | Read tools record `executed` | JFR-7 | shared api-reference |

## 12.6 [ARCH] Lab agent run (J8.5)

Purpose and audience: the state of a run in the comparison agent backends. Audience: Technical Architect. Source: [ADR 0042](../../adr/0042-agent-with-approval-pause-comparison.md). Not durable: a restart forgets every run, and only the most recent 100 are kept.

```mermaid
stateDiagram-v2
  classDef arch fill:#fef3c7,stroke:#b45309,color:#111827
  classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827

  [*] --> AwaitingApproval : R1 start returns after gather and recommend
  AwaitingApproval --> Completed : R2 resume with approve true, act runs as a dry run
  AwaitingApproval --> Declined : R3 resume with approve false
  Completed --> Completed : R4 second answer refused with 409
  Declined --> Declined : R5 second answer refused with 409

  class AwaitingApproval arch
  class Completed,Declined neutral
```

Caption: Figure 12.6, run statuses `awaiting_approval`, `completed`, `declined` of every approach.

| Move | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 to R3 | Four steps: `gather`, `recommend`, `approval`, `act` (a dry run) | JFR-16 | ADR 0042 |
| R4, R5 | "409 the run is not waiting (already answered)" | JFR-16, NFR-17 | ADR 0042 |

## 12.7 Left out on purpose

| Candidate | Why left out |
| --- | --- |
| Ingestion run status | The shared api-reference shows `status` of `completed` or `failed` for a run, but no document lists intermediate states; ADR 0004 says only "record the run, clear, store, record the result" |
| Knowledge base lifecycle | No states defined (ADR 0017 says only that an extra base is empty until first ingestion) |
| Conversation lifecycle (lab, J8.6) | Defined as limits (24 hours after last use, cap of 1,000, LRU eviction, [ADR 0050](../../adr/0050-conversation-memory-comparison.md)), not as named states |
| Graph RAG and multimodal switches | On or off by a setting; no further states ([port-status](../../port-status.md)) |
| Guard decision | Neutralise and audit, never block: no state to draw ([ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md)) |

## 12.8 Assumptions and open questions

- Assumption: the model states in 12.4 are conceptual (the ADR describes behaviour in a table, not as named states).
- Assumption: R9 of 12.1 summarises the reviewer's decision as "approved or out of revisions"; ADR 0011 describes the loop but not its exact guard condition.
- Open: the decline path release (12.2) and the first node that detects a missing company (12.1).

## 12.9 Before sharing

Confidentiality check, review assumptions, confirm classification label.
