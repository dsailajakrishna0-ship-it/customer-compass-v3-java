# Stage E7: Graph RAG (Java twin of the Python stage)

Decision record: [ADR 0057](../adr/0057-graph-rag-java.md). Off by default.

```mermaid
flowchart LR
  q[question] --> guard[guard]
  guard --> retrieve[retrieve: Qdrant chunks]
  retrieve -->|chunks found| expand[expand: Neo4j relations]
  retrieve -->|none| answer
  expand --> answer[answer: chunks then relations]
```

| Piece | File | Job |
| --- | --- | --- |
| Settings | `graphrag/GraphRagProperties.java`, `application.yml` (`graph-rag:`) | mode, Neo4j address, hops, fact limit |
| Schema | `graphrag/GraphSchema.java` | allowed entity types, relations, examples |
| Model adapter | `graphrag/GatewayChatModel.java` | a LangChain4j `ChatModel` over `ModelGateway` |
| Ingest | `graphrag/GraphIngestion.java`, `Neo4jGraphStore.java`, `GraphIngestController.java` | LLMGraphTransformer, then KnowledgeGraphWriter |
| Expand | `graphrag/GraphExpander.java`, `GraphConnection.java` | fixed read-only Cypher, lazy connection |
| Graph | `agent/workflow/graphs/GraphChatGraph.java`, `runs/GraphChatRun.java`, nodes in `nodes/graphchat/`, `agents/ResponderAgent.java` | the four-node LangGraph4j graph |
| Route | `chat/GraphChatController.java` | `POST /api/v1/chat/graph` |

## How to try it

1. Start Neo4j: `just neo4j` (wait until its browser answers on http://localhost:27474).
2. Start the application with a model key and `GRAPH_RAG=on`; ingest the documents as usual.
3. `just graph-ingest` builds the graph (the model reads each chunk once).
4. `just graph "Who at Acme Fabrication raised the export problem, and which product does it affect?"`.
5. Notice: `graph.status` is `ok`, `graph.facts` lists relations, and the citations count continues after the chunk citations. Stop Neo4j (`just neo4j-stop`) and ask again: the answer still comes, with `graph.status` `unavailable`.
6. With `GRAPH_RAG=off` both routes answer 409.

Tests: `./mvnw verify` (offline); `just test-graph-neo4j` runs the Neo4j integration tests against a throw-away container.
