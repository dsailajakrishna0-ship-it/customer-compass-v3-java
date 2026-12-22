# 11 Sequence diagrams

Classification: Private – Draft · Version 0.1 · Applies to: J3 (RAG), J4 (tools), J5 (agent), J6 (guard), E3 (supervisor) · Audience: Technical Architect, AI, Security, SRE

[INDEX](../INDEX.md) · [Conventions](../non-diagrams/03-conventions-and-colour-legend.md) · [C4 views](10-c4-context-container-component.md) · [State machines](12-state-machines.md)

Sources: ADRs 0003, 0006, 0008, 0010, 0011, 0012, 0013, 0014, 0020, 0021, the shared [api-reference](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md). No source code was read. Mermaid sequence diagrams cannot colour boxes by domain reliably, so each participant name carries its domain tag in text: `[APP]`, `[SRE]`, `[AI]`, `[ARCH]`; people and external systems are untagged. Every message is numbered `Rn` and names the interaction and protocol. Participants are limited to about 8 per diagram.

Legend: solid arrow = call, dashed arrow = reply, `alt` and `opt` blocks mark the failure or guard path. Colours of the five domains: see [03.2](../non-diagrams/03-conventions-and-colour-legend.md).

## 11.1 [AI] Grounded RAG chat (`POST /chat/rag`)

Purpose and audience: the main read flow, for AI and security reviewers. Why this matters: it shows where the question, the documents and the answer are checked, and the two exits that avoid a model call or a bad answer.

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant C as ARCH Controller
  participant G as SRE Guard
  participant R as AI Retriever
  participant Q as AI Qdrant
  participant M as AI ModelGateway
  participant P as Providers

  U->>C: R1 question and history, HTTP JSON
  C->>G: R2 scan question, in-process
  C->>R: R3 retrieve with the original question, in-process
  R->>P: R4 embed question, HTTPS JSON to Gemini
  R->>Q: R5 nearest chunks, gRPC
  Q-->>R: R6 candidates with scores
  alt no chunk reaches the similarity floor
    R-->>C: R7 nothing found
    C-->>U: R8 fixed sentence, empty citations, no usage, no model call
  else chunks found
    C->>G: R9 scan and redact each chunk, wrap as untrusted, in-process
    C->>M: R10 numbered sources plus question, in-process
    M->>P: R11 chat completion, HTTPS JSON to OpenRouter, next model on failure
    alt every model in the chain fails
      M-->>C: R12 one error naming models tried, never a key
      C-->>U: R13 503 with error and detail
    else answer produced
      M-->>C: R14 answer and usage
      C->>G: R15 scan answer last, write audit rows, in-process and JDBC
      C-->>U: R16 answer, citations with original text, usage, guardrail
    end
  end
```

Caption: Figure 11.1, grounded chat with the guard at three points and two early exits.

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R2, R9, R15 | Question, each chunk and the answer are scanned; text is neutralised, never blocked; detections audited | JFR-11, NFR-4 | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md) |
| R3, R4 | Retrieval uses the original question because redacting first would hurt the embedding | JFR-4 | ADR 0013 |
| R5, R6, R7 | Floor of 0.60 for the CRM corpus; below it a chunk is dropped | JFR-5, NFR-9 | [ADR 0024](../../adr/0024-crm-similarity-floor-0-60.md) |
| R8 | Nothing found: fixed sentence, no model call | JFR-4 | [ADR 0006](../../adr/0006-retrieval-and-rag-chat.md) |
| R11, R12, R13 | Fallback chain, retries, then one error; failures name models and error kinds only | JFR-3, NFR-2 | [ADR 0003](../../adr/0003-model-gateway.md) |
| R16 | Citations keep the original chunk text; the response carries usage and guardrail objects | JFR-1 | ADR 0013; shared [api-reference](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md) |

Not drawn: the index-model check (a search is refused when the configured embedding model differs from the one that built the index, ADR 0006); hybrid search and reranker branches (ADR 0015, 0016); the optional LLM classifier on the question (ADR 0014).

## 11.2 [ARCH] Tool-calling chat over MCP (`POST /chat/tools`)

Purpose and audience: how a model's tool call becomes a CRM read or a gated write. Audience: Security and Technical Architect. Why this matters: it is the one place where a model can ask for a write, and the confirm rule decides, not the model.

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant L as ARCH ToolCallRunner
  participant M as AI ModelGateway
  participant S as APP MCP server and CrmTools
  participant A as SRE tool_audit_log

  U->>L: R1 message, HTTP JSON
  L->>S: R2 list tools, MCP streamable HTTP, loopback
  loop at most 4 rounds, at most 4 calls per reply
    L->>M: R3 messages and tool schemas, in-process
    M-->>L: R4 reply, answer or tool calls
    alt tool call with invalid arguments or an extra confirm argument
      L-->>M: R5 error text as a tool result, model may correct itself
    else valid call
      L->>L: R6 set confirm only if the user's latest message is affirmative
      L->>S: R7 call tool, MCP streamable HTTP
      S->>A: R8 record executed, proposed, confirmed or error, JDBC
      S-->>L: R9 result
      L->>L: R10 scan result, redact, wrap as untrusted data
    end
  end
  L->>M: R11 last call with tool choice none after the 4th round
  L-->>U: R12 answer, tools used, usage, guardrail
```

Caption: Figure 11.2, the tools chat loop. The loop is an MCP client of the server inside the same API.

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R2, R7 | Discovery and execution go through the protocol, one local round trip per call | JFR-7 | [ADR 0010](../../adr/0010-tools-chat-loop-and-confirm-rule.md) |
| R5 | Problems come back as tool results in Pydantic's wording, never as a server error; a failed call is not counted as used | JFR-7 | ADR 0010 |
| R6 | The tool schema for `create_followup_task` has no `confirm` argument; the code adds it | JFR-8, NFR-16 | ADR 0010, [0008](../../adr/0008-mcp-tool-server-inside-the-api.md) |
| R8 | Every call is audited, including refusals | JFR-8, NFR-12 | ADR 0008 |
| R10 | Tool results scanned and redacted, then wrapped; arguments are not scanned | JFR-11 | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md), [port-status](../../port-status.md) |
| R11 | After round 4 with the model still asking, one last call with tools off | JFR-7 | ADR 0010 |

Failure exits not drawn: all models failed gives 503 with the models tried; an unreachable tool server gives 503 naming the server; a tool that throws (for example Qdrant down) becomes a readable tool result (ADR 0010). A write takes two turns: first `proposed`, then `confirmed` after the user's own yes.

## 11.3 [APP] Agent recommends, a person confirms, the pause is durable

Purpose and audience: the approval flow of the account follow-up agent. Audience: all owners. Why this matters: nothing is written until a person says yes, and a restart in the middle does not lose the proposal.

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant C as ARCH AgentController
  participant W as AI AccountReviewRun
  participant G as ARCH ApprovalRun
  participant D as SRE Postgres saver
  participant T as APP CrmTools

  U->>C: R1 recommend request, HTTP JSON
  C->>W: R2 run graph with step and time limits, in-process
  W-->>C: R3 trace, evidence, recommendation, review, proposed task
  C->>G: R4 pause with the cleaned note, in-process
  G->>D: R5 save checkpoint under derived thread id, stop before human_approval, JDBC
  C-->>U: R6 proposal, nothing written
  Note over D: API may restart here, the saved run stays
  U->>C: R7 confirm with company, note and answer, HTTP JSON
  C->>C: R8 scan the note again because it comes from the browser
  C->>G: R9 find paused run by the same derived id
  alt paused run found
    G->>D: R10 record the answer and resume, JDBC
    alt answer is yes
      G->>T: R11 write node creates the task, in-process
      T-->>G: R12 task created, audit row written
    else answer is no
      G-->>C: R13 nothing written
    end
    G->>D: R14 release the thread when the run ends, JDBC
  else no paused run found
    C->>T: R15 write directly if yes, as in J5.1
  end
  C-->>U: R16 outcome
```

Caption: Figure 11.3, recommend then confirm. The second graph, `ApprovalRun`, owns the pause because the id depends on the drafted note.

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R2 | Defaults 8 steps, 180 s, 1 revision; a limit ends the run with `budget_exceeded` or `timed_out` and its trace | JFR-9 | [ADR 0011](../../adr/0011-agent-graph-on-langgraph4j.md) |
| R4, R5 | Pause uses the LangGraph4j Postgres saver and `interruptBefore("human_approval")` | JFR-10, NFR-6 | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md) |
| R4 | The paused note is the cleaned note, so redaction does not break the resume | JFR-11 | [ADR 0014](../../adr/0014-llm-classifier-and-agent-guard.md) |
| R8 | A note arriving on confirm is scanned again; detections are audited | JFR-11 | ADR 0014 |
| R9 | Thread id is `followup-` plus the first 32 hex characters of SHA-256 of lower-case company and note | JFR-10 | ADR 0012 |
| R11, R12 | The write calls the same `CrmTools` method as the MCP path, so the audit row is identical | JFR-8, JFR-10 | ADR 0012 |
| R14 | `releaseThread(true)` removes checkpoints at the end so a repeated confirm finds nothing and never writes twice | NFR-6, NFR-16 | ADR 0012 |
| R15 | Direct write when the run is not found (restart without the saved run, note edited, another company); declining writes nothing in both paths | JFR-10 | ADR 0012 |

Not drawn: guard scans inside the run (request, stored text, three output texts), and the exact order of the nodes (see [12.1](12-state-machines.md)).

## 11.4 [AI] Supervisor query (`POST /agent/supervise`)

Purpose and audience: how the model-led coordinator is held inside code-enforced rules. Audience: AI and Technical Architect. Why this matters: the model chooses only among steps code has already allowed, so a small model cannot skip the reviewer or finish early.

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant S as AI Supervisor
  participant K as ARCH Allowed lists in code
  participant X as AI Specialists
  participant M as AI ModelGateway
  participant G as ARCH Approval gate

  U->>S: R1 request, HTTP JSON, same body as recommend
  loop up to SUPERVISOR_MAX_TURNS, default 10
    S->>K: R2 compute allowed specialists from preconditions, in-process
    alt exactly one allowed
      K-->>S: R3 that specialist, no model call
    else several allowed
      S->>M: R4 request, short state summary, allowed list, in-process
      M-->>S: R5 JSON with next and reason
      alt model names a specialist that is not allowed
        S->>S: R6 code overrides, the override is recorded in the decision
      end
    end
    S->>X: R7 run the chosen specialist, in-process
    X-->>S: R8 evidence, recommendation, review or note
  end
  alt turn limit or time limit reached
    S-->>U: R9 budget_exceeded or timed_out with the trace
  else drafter finished with a note
    S->>G: R10 pause at the same approval gate, JDBC saver
    S-->>U: R11 proposal plus every supervisor decision
  end
```

Caption: Figure 11.4, one supervised run. After the pause, `/agent/confirm` resumes exactly as in [11.3](#113-app-agent-recommends-a-person-confirms-the-pause-is-durable).

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R2, R3 | Nothing before `crm_facts`; analyst needs evidence; reviewer needs an unreviewed recommendation; drafter needs an approved or out-of-revisions recommendation; finish needs the note or no customer found | JFR-15 | [ADR 0020](../../adr/0020-supervisor-with-specialist-agents.md) |
| R3 | No model call when only one specialist is allowed (most turns) | JFR-15, NFR-11 | ADR 0020 |
| R4, R5 | The genuine decisions are narrow, mainly whether to call the researcher (at most twice) | JFR-15 | ADR 0020 |
| R6 | Each decision records turn, chosen specialist, who decided, reason, what was allowed, and what the model proposed when code overrode it | JFR-15 | ADR 0020 |
| R7 | Five specialists: `crm_facts`, `researcher` (all knowledge bases), `analyst`, `reviewer`, `drafter` | JFR-15, JFR-14 | ADR 0020 |
| R9 | Limits live in code: turns, time, revisions (1), research cap (2) | JFR-15 | ADR 0020 |
| R10, R11 | A completed run waits at the same gate; nothing is written before the user says yes | JFR-10, NFR-16 | ADR 0020, [0012](../../adr/0012-durable-pause-postgres-saver.md) |

Not drawn: the answer team for plain questions (an answerer specialist, fail-closed on citations, no gate, [ADR 0021](../../adr/0021-answer-team-and-supervisor-queries.md)); "no customer found ends the run at once with no model call" (ADR 0020); the three `/chat/multi` strategies of E1 ([ADR 0018](../../adr/0018-multi-source-routing-strategies.md)), which are described in words there and are not drawn here because the flows above already cover the guard, the retrieval and the gateway they reuse.

## 11.5 Assumptions and open questions

- Assumption: the Java chat and agent flows follow the order the ADRs describe; this was not checked in code.
- Assumption: the guard scan of the question happens before retrieval in R2 and R3; ADR 0013 only says retrieval uses the original question, so the relative order of R2 and R3 is TBD.
- Open: where the optional classifier call (`GUARD_MODE`) sits relative to R2: not drawn (ADR 0014 says it goes through the same gateway).
- Open: the exact timing of the time-limit cut-off relative to an in-flight model call (ADR 0011 says a call in flight cannot be interrupted).

## 11.6 Before sharing

Confidentiality check, review assumptions, confirm classification label.
