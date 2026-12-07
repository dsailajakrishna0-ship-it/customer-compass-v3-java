# ADR 0057: Graph RAG on LangChain4j's graph modules and Neo4j (Java twin of Python ADR 0049)

Status: accepted, 2026-12-07. Java edition. Adds `POST /api/v1/chat/graph` and `POST /api/v1/graph/ingest`; both answer 409 while `GRAPH_RAG` is off (the default), so no existing contract changes.

## Context

The Python edition added Graph RAG in ADR 0049: the model reads the documents once and writes a small graph of entities and relations into Neo4j; at question time the chunks found in Qdrant are expanded through that graph, and the answer sees both. The Java edition should reach the same behaviour, using frameworks rather than hand-written code.

## Decision

1. **Frameworks, not custom code.** From the LangChain4j community modules (`1.24.1-beta34`, both `-beta`): `LLMGraphTransformer` reads a chunk and returns entities and relations; `Neo4jGraph` is the Neo4j connection; `KnowledgeGraphWriter` writes the result (label `__Entity__`, one `Document` node per chunk, relation type `MENTIONS` between a chunk and what it names). The graph is a LangGraph4j graph in the `agents/nodes/graphs/runs` layout of ADR 0055: `guard -> retrieve -> expand -> answer`, with a conditional edge that skips `expand` when no chunk was found.
2. **Qdrant stays.** Neo4j adds relations; it does not replace the vector search. Graph RAG here is chunks first, relations around them second.
3. **Fixed, read-only Cypher.** `GraphExpander` holds two query texts; the chunk keys and limits go in as parameters. The model never writes Cypher, because the question and the documents are untrusted text.
4. **A small `ChatModel` adapter on `ModelGateway`** (`GatewayChatModel`, about thirty lines). `LLMGraphTransformer` needs a LangChain4j `ChatModel`; going through the gateway keeps the fallback chain, the model-call limit of ADR 0056 and the usage counting.
5. **The same allowed schema as Python**: Company, Person, Product, Issue, Contract and eight relations. The Java transformer accepts names only (not triples), so `GraphIngestion.restrictToSchema` drops any relation whose (source type, relation, target type) is not in the list.
6. **Idempotent ingest.** All chunks are read first, then the graph is cleared and rewritten; a chunk the model fails on is counted and skipped; if every chunk fails nothing is cleared.
7. **Off by default, fail open.** With `GRAPH_RAG=off` both routes answer 409. When on and Neo4j is unreachable or a query fails, the answer comes from the chunks alone and `graph.status` says so; the reason is only the exception class name.
8. **Untrusted context.** Relations are scanned with the prompt guard, wrapped in the same untrusted-context block as chunks, and numbered after the chunk citations (`[n+1]`...).
9. **Neo4j is a scratch container** (`just neo4j`, ports 27687 and 27474, never the Python edition's 7687) with `NEO4J_PLUGINS=["apoc"]`, because `Neo4jGraph` needs APOC. It is not added to the compose file.
10. **State is plain data.** LangGraph4j copies state between nodes by serialising it, and records are not serialisable, so nodes keep messages, chunks, relations and the guard finding as maps (`StateData`); the one model result is held in the run, outside the state.

## Differences from Python (and why)

| Point | Python | Java | Reason |
| --- | --- | --- | --- |
| Ingest | `just graph-ingest` runs a CLI | the same recipe calls `POST /graph/ingest` | the Java app has no CLI entry point; the route is guarded by the same switch |
| Few-shot examples | none | a few examples in `GraphSchema` | `LLMGraphTransformer` requires the argument |
| Relation type for chunk links | `MENTIONS` | `MENTIONS` | same, set on `KnowledgeGraphWriter` |
| Entity resolution | none | none | not added in either edition |
| Diagram | PNG | inline mermaid | rendered and checked in a container; the lychee and PNG rules are unaffected |

## Consequences

- Two `-beta` community modules and the Neo4j driver are new dependencies; the community modules may change between releases. Pinned in one property.
- Neo4j with APOC must be running for ingest and for the graph part of an answer; nothing else needs it.
- Not measured: the quality of the extracted graph with a real model, and the latency the expansion adds. Both need a model key and are for the owner's run.
