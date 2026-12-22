# 03 Conventions and colour legend

Classification: Private – Draft · Version 0.1 · Applies to: J0 to J8, E1, E3 (all architecture documents) · Audience: Technical Architect, SRE, Security, AI, Product, owner

[INDEX](../INDEX.md) · [Frozen specification](00-specification-frozen.md) · [Document plan](01-architecture-document-plan.md)

This file is kept identical in meaning to the Python edition's version (same tags, same colours, same rules), because the two editions share one product specification. If the two ever differ, the Python edition's file wins until the owner decides otherwise.

## 03.1 Domain tags `[APP]` `[SRE]` `[AI]` `[ARCH]`

Why this matters: one glance at a heading or a box tells a reader whose concern it is, so the right person reads the right part.

| Tag | Meaning | Typical content in this project |
| --- | --- | --- |
| `[APP]` | The business domain | Companies, contacts, deals, interactions, tasks, follow-up recommendations |
| `[SRE]` | What an on-call person watches or acts on | Health, model fallback and cool-down, rate limits, audit-log retention, tracing switch, connection pools |
| `[AI]` | Models, agents, prompts, retrieval, evaluation | Model chain, embeddings, retrieval and floors, guard classifier, agents, supervisor, golden sets |
| `[ARCH]` | Structural mechanisms and contracts | API contract, MCP contract, durable pause, approach folders behind one HTTP face, ADRs |

Rules:

- Put the tag in headings and in the index, in text, for example `## 10.2 [ARCH] Containers`.
- A heading carries one primary tag. If two apply, pick the one whose owner would act first.
- Tags are text so they survive copy and paste, screen readers and plain-text diffs.

## 03.2 Diagram colours (Mermaid classDef)

Why this matters: the same colour always means the same domain, in every diagram.

| Domain | Fill | Stroke | classDef line |
| --- | --- | --- | --- |
| APP | `#dbeafe` | `#1d4ed8` | `classDef app fill:#dbeafe,stroke:#1d4ed8,color:#111827` |
| SRE | `#dcfce7` | `#15803d` | `classDef sre fill:#dcfce7,stroke:#15803d,color:#111827` |
| AI | `#f3e8ff` | `#7e22ce` | `classDef ai fill:#f3e8ff,stroke:#7e22ce,color:#111827` |
| ARCH | `#fef3c7` | `#b45309` | `classDef arch fill:#fef3c7,stroke:#b45309,color:#111827` |
| Neutral (people, external systems, anything unassigned) | `#f3f4f6` | `#6b7280` | `classDef neutral fill:#f3f4f6,stroke:#6b7280,color:#111827` |

Text colour is `#111827` everywhere. Colour is never the only carrier of meaning: every box also has a type word and a short description, and every diagram has a legend.

## 03.3 Relationship to the existing term colour code

The repository's prose (and the Python edition's) already uses a colour code for terms: 🟪 concept, 🟦 framework or tool, 🟩 data store or service, 🟧 model. That code answers "what kind of thing is this word". It is not redefined here.

The new tags answer a different question: "whose concern is this". They are independent and can be combined. Example: Qdrant is a 🟩 data store (term colour) and, in a diagram, an `[ARCH]` or `[AI]` box depending on the view (retrieval index versus storage mechanism). The architecture documents use the text tags and the classDef colours only; they do not use the coloured squares in headings or diagrams.

## 03.4 Numbering

Why this matters: numbers never change meaning, so a reference written today is still right next year.

- `NN` is a document, `NN.M` a section or a diagram inside it. Numbers are never reused, even when a document or section is withdrawn (mark it withdrawn instead).
- Non-diagram documents use `00` to `09`; diagram documents use `10` to `19`. Next free numbers are listed in the [INDEX](../INDEX.md).
- Requirement ids: `JFR-n` (Java-edition functional requirement, [00](00-specification-frozen.md)) and `NFR-n` ([02](02-nfr-sheet.md)). In diagrams, relationships are numbered `R1`, `R2`, ... per diagram and each table row names the requirement it traces to.
- Versions: `X.Y` in each document header. `X` changes when the meaning changes, `Y` for edits that keep it.

## 03.5 Header and footer rule

Every document starts with:

`Classification: Private – Draft · Version X.Y · Applies to: <stages> · Audience: ...`

and ends with the two sections "Assumptions and open questions" and "Before sharing: confidentiality check, review assumptions, confirm classification label." Each major section carries a one or two line "Why this matters" note in plain words. A fact that is not in a repository document is written `TBD`, never guessed, and each fact names where it comes from (document and section).

## 03.6 Notation policy

Why this matters: a few notations that everybody can read beat many that only specialists can.

| Use | Notation | Mermaid type |
| --- | --- | --- |
| System and container structure | C4-style: L1 context, L2 containers, L3 components | `flowchart` |
| Behaviour over time | Sequence diagram | `sequenceDiagram` |
| Lifecycle of one thing | State machine, only states a document defines | `stateDiagram-v2` |
| Stored data | Entity-relationship | `erDiagram` |
| Process or data flow | Flow | `flowchart` |

Not used: heavyweight UML class, use-case and activity diagrams. Reason: the code is the class model, and the cheaper notations above answer the questions reviewers actually ask.

Every diagram states its level or purpose and audience, has a legend, a caption, typed and described elements, a label on every arrow that names the interaction and the protocol, and about 12 elements at most. Relationships are numbered so they trace to requirements.

## 03.7 Assumptions and open questions

- Assumption: the Python edition's file of the same number and name (prepared in parallel) uses the same tags and colours. Not verified when this file was written.
- Open: whether `[APP]` should be split for the Java-only extensions. Not needed so far.
- Open: a colour-blind check of the five fills was not done. TBD.

## 03.8 Before sharing

Confidentiality check, review assumptions, confirm classification label.
