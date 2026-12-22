# 13 Logical data model with PII register

Classification: Private – Draft · Version 0.1 · Applies to: J1 (CRM), J3 (documents), J4 and J6 (audit logs), J5 (saver), E1 (knowledge bases) · Audience: Technical Architect, Security, SRE, Product

[INDEX](../INDEX.md) · [Conventions](../non-diagrams/03-conventions-and-colour-legend.md) · [C4 views](10-c4-context-container-component.md) · [Threat model](../non-diagrams/04-threat-model-llm.md)

Why this matters: knowing what is stored, where, and which fields describe a person is the starting point for privacy, retention and access decisions. All data in this repository is synthetic ([SECURITY](../../../SECURITY.md)); the register below says how real data would have to be treated, as a proposal.

## 13.0 How this was derived

This is a logical model, not a copy of the database. It was written from the shared [api-reference](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/api-reference.md) (response shapes), the shared [architecture overview](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/architecture.md) (table names), the contract folder, and the Java ADRs (0002, 0004, 0008, 0012, 0013, 0016, 0017, 0050). Flyway migrations and code were not read. Attribute names are therefore the names the API uses; real column names, types and constraints are TBD (gap G-6 in [00](../non-diagrams/00-specification-frozen.md)). Relationship cardinalities are inferred from the nesting of the company detail response and from the audit and task responses.

The Python edition's data model is the reference: the Java Flyway migrations are "equal to the Python edition's Alembic ones (same tables, same demo data)" ([roadmap](../../roadmap.md), J1). The relational model below is therefore not duplicated from the Python edition and links to it instead: see the [shared architecture overview](https://github.com/dsailajakrishna0-ship-it/customer-compass-v3/blob/main/docs/architecture.md), section "Why two databases". Only the Java-specific stores are described in 13.3.

## 13.1 [ARCH] Entity-relationship diagram

Level: logical ERD. Audience: Technical Architect, Security. Legend: `PK` primary key, `FK` foreign key (inferred), a comment `PII` marks a personal data field and `PII?` a free-text field that may contain personal data. Mermaid ER diagrams are not coloured here, so the domain of each entity is stated in words instead: [APP] COMPANY, CONTACT, DEAL, INTERACTION, TASK; [SRE] TOOL_AUDIT_LOG, INGESTION_RUN, SECURITY_AUDIT_LOG; [AI] DOCUMENT, QDRANT_CHUNK.

```mermaid
erDiagram
  COMPANY ||--o{ CONTACT : "R1 has"
  COMPANY ||--o{ DEAL : "R2 has"
  COMPANY ||--o{ INTERACTION : "R3 has"
  COMPANY ||--o{ TASK : "R4 follow-up for"
  COMPANY |o--o{ DOCUMENT : "R5 may own"
  COMPANY |o--o{ TOOL_AUDIT_LOG : "R6 subject of"
  DOCUMENT ||--o{ QDRANT_CHUNK : "R7 split into"
  INGESTION_RUN ||--o{ DOCUMENT : "R8 produced, link TBD"

  COMPANY {
    int id PK
    string name
    string industry
    string website
    string relationship_status "lead, customer, former_customer"
  }
  CONTACT {
    int id PK
    int company_id FK "inferred"
    string full_name "PII"
    string job_title "PII"
    string email "PII"
  }
  DEAL {
    int id PK
    int company_id FK "inferred"
    string name
    decimal amount
    string status "open, won, lost"
    date expected_close_date
  }
  INTERACTION {
    int id PK
    int company_id FK "inferred"
    string interaction_type
    string subject "PII?"
    datetime occurred_at
    string summary "PII?"
  }
  TASK {
    int id PK
    int company_id FK
    string note "PII?"
    string status "open"
    datetime created_at
  }
  DOCUMENT {
    int id PK
    string title
    string doc_type
    string source_path
    int company_id "0 means company-agnostic in Qdrant payload"
  }
  INGESTION_RUN {
    int id PK
    datetime started_at
    datetime completed_at
    string status "completed, failed"
    string embedding_model
    int documents_processed
    int chunks_created
    string error
  }
  TOOL_AUDIT_LOG {
    int id PK
    string tool_name
    json arguments "PII? note text"
    string status "executed, proposed, confirmed, error"
    string result_summary "PII?"
    int company_id FK
    datetime created_at
  }
  QDRANT_CHUNK {
    string id PK "same id in the keyword collection"
    int document_id "payload, integer"
    int company_id "payload"
    string text "PII? TBD payload field name"
    vector meaning_vector "768 dimensions"
  }
```

A tenth entity, `SECURITY_AUDIT_LOG`, is kept out of the diagram because it has no relationship to the others (it records free text and endpoint names, not foreign keys). Fields from the shared api-reference: `id`, `event_type` (`input`, `document`, `tool`, `output`), `endpoint`, `pattern`, `location`, `excerpt` (PII?), `created_at`.

Caption: Figure 13.1, logical ERD. Unknown columns are TBD; the Postgres saver tables are described in 13.3 because their structure is not documented.

| Rel | Meaning | Traces to | Source |
| --- | --- | --- | --- |
| R1 to R3 | The company detail response nests contacts, deals and interactions | JFR-2 | shared api-reference, `GET /companies/{id}` |
| R4 | Tasks list carries `company_id` and `company_name` | JFR-8 | shared api-reference, `GET /tasks` |
| R5 | `companyName` can be null on documents; chunks of company-agnostic documents use `company_id` 0 | JFR-4, JFR-14 | api-reference `GET /documents`; [ADR 0007](../../adr/0007-crm-copilot-and-company-scope.md), [0017](../../adr/0017-knowledge-bases.md) |
| R6 | Tool audit rows carry `company_id` | NFR-12 | api-reference `GET /tool-audit-log` |
| R7 | The chunk payload holds `document_id` as an integer; Spring AI stores a `Long` as text, so it is an `int` on purpose | JFR-4 | [ADR 0004](../../adr/0004-documents-and-vector-store.md) |
| R8 | An ingestion run records the embedding model of the index; how runs link to documents is not documented | JFR-17 | ADR 0004, [0053](../../adr/0053-ingestion-embeds-before-it-replaces.md) |

## 13.2 [SEC] PII register (proposal)

Why this matters: it names every place a person's data can appear, including free text and logs, which are the places teams forget.

Proposed classes (not defined in any repository document; owner to confirm): **P1** direct identifier (name, email); **P2** indirect or contextual (job title, free text written about a person); **P3** user-typed text that may contain anything (questions, notes); **P0** no personal data expected. "Synthetic today" is true of every row ([SECURITY](../../../SECURITY.md)).

| Store | Field | Class | Why | Retention (documented) | Source |
| --- | --- | --- | --- | --- | --- |
| Postgres | `contacts.full_name` | P1 | Identifies a person | TBD | api-reference company detail |
| Postgres | `contacts.email` | P1 | Contact data | TBD | api-reference |
| Postgres | `contacts.job_title` | P2 | Describes a person | TBD | api-reference |
| Postgres | `interactions.subject`, `interactions.summary` | P2 or P3 | Free text about customer conversations | TBD | api-reference |
| Postgres | `tasks.note` | P3 | Note written by the drafting agent or the user | TBD | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md); api-reference |
| Postgres | `tool_audit_log.arguments`, `result_summary` | P3 | Contain the note text and company name | TBD | api-reference |
| Postgres | `security_audit_log.excerpt` | P3 | Excerpt of the user's text where a rule fired; the classifier excerpt is the first 120 characters | 90 days default (`SECURITY_AUDIT_RETENTION_DAYS`), deleted at start-up | [ADR 0013](../../adr/0013-rule-based-guard-and-audit-log.md), [0014](../../adr/0014-llm-classifier-and-agent-guard.md) |
| Postgres | LangGraph4j saver checkpoints | P3 | The saved run state holds the proposed note and evidence texts | Until the run ends (`releaseThread(true)`) | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md); contents TBD |
| Qdrant | Chunk text and payload | P2 or P3 | Chunks of documents that may mention people | Until the next ingestion replaces the index | [ADR 0004](../../adr/0004-documents-and-vector-store.md), [0053](../../adr/0053-ingestion-embeds-before-it-replaces.md) |
| Postgres | `companies.*`, `deals.*` | P0 | Business data (a sole trader's company name could be personal in real life) | TBD | api-reference |
| Providers | Questions, chunks and tool results sent to OpenRouter and Google | P3 | Data leaves the system for model calls | Provider terms, TBD | [ADR 0003](../../adr/0003-model-gateway.md), [04](../non-diagrams/04-threat-model-llm.md) TM-9 |
| Telemetry | Spans | P0 by design | Counts, names, ids, sizes, durations; no content | Receiver's policy, TBD | [ADR 0027](../../adr/0027-tracing-with-opentelemetry.md) |
| Lab memory | Conversation text in `comparisons/memory` | P3 | Kept in memory only; 24 hours after last use; cap of 1,000 conversations; never logged or traced | 24 h | [ADR 0050](../../adr/0050-conversation-memory-comparison.md) |
| Web app | Browser state | TBD | Not specified | TBD | n/a |

Notes: the Java edition has no PII guard ("the Java edition has no PII guard", [ADR 0028](../../adr/0028-guard-comparison-over-a-dry-run-route.md)), so personal data in a question reaches the model provider unredacted. Access control to any of these stores is not specified (gap G-2). A right-to-erasure or export procedure is not specified: TBD.

## 13.3 [ARCH] Java-edition-specific stores

| Store | What it holds | Notes | Source |
| --- | --- | --- | --- |
| Qdrant collection `java_document_chunks` | One meaning vector per chunk (768 dimensions) | Own name so the Java edition never replaces the Python edition's `document_chunks` when both use one Qdrant | [ADR 0004](../../adr/0004-documents-and-vector-store.md) |
| Qdrant collection `<name>_bm25` | One BM25 sparse vector per chunk, same ids | Python stores the keyword vector beside the meaning vector; Java's store holds one vector per point | [ADR 0016](../../adr/0016-hybrid-search-keyword-collection.md) |
| Qdrant collection `<rag.collection>_<id>` and its `_bm25` | One extra knowledge base each (for example the farm-supply handbook) | One collection per base so CRM ingestion cannot wipe it; nothing is written to Postgres for extras | [ADR 0017](../../adr/0017-knowledge-bases.md) |
| Postgres tables of the LangGraph4j saver | The paused approval run, keyed by the derived thread id | Created by the saver itself (`createTables(true)`); table and column names TBD | [ADR 0012](../../adr/0012-durable-pause-postgres-saver.md) |
| `ingestion_runs.embedding_model` | The model that built the index | Used for the index-model check because Spring AI's Qdrant store cannot write collection metadata | ADR 0004 |
| Neo4j graph (optional, E7) | Entities and relations extracted by the model | Off by default; schema TBD | [ADR 0057](../../adr/0057-graph-rag-java.md) |
| Qdrant `<collection>_images` (optional, E8) | Captions of pictures with vectors | Off by default | [port-status](../../port-status.md) |
| In-memory stores of the lab backends | Conversations (J8.6) and agent runs (J8.5) | Not durable; bounded | [ADR 0050](../../adr/0050-conversation-memory-comparison.md), [0042](../../adr/0042-agent-with-approval-pause-comparison.md) |

## 13.4 Assumptions and open questions

- Assumption: relationships and foreign keys are as inferred from response nesting; a database check was not made.
- Assumption: `tasks.status` has the value `open` shown in the api-reference example; other values are TBD.
- Open: column names, types, nullability, indexes (TBD).
- Open: retention for everything except security audit rows.
- Open: whether `documents` rows link to `ingestion_runs`.
- Open: the owner's classification scheme; P0 to P3 above is only a proposal.

## 13.5 Before sharing

Confidentiality check, review assumptions, confirm classification label.
