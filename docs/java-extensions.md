# Java extensions

From the point where the Java edition matched the Python edition (every feature merged in Python Stages 0 to 4, 2026-11-13) the two repositories grow **separately**, so the notes show what each stack teaches. Everything on this page exists only in the Java edition.

**The shared API contract does not change.** Extensions are new routes, new settings and new code, never a change to a route or tool the Python edition has. The shared contract checks (`just contract`, `just mcp-contract`) keep passing unchanged, and the extra routes are documented here and in their stage guides, not in the shared API reference.

## E1: multi-source RAG with routing

Several knowledge bases (for example the CRM documents and a farm-supply handbook), and a model that searches across them. Different from multimodal RAG (one index holding many kinds of content).

| Slice | What | Status |
| --- | --- | --- |
| E1.1 | A knowledge-base registry, a second corpus with its own collection, `GET /knowledge-bases`, `POST /knowledge-bases/{id}/ingest`, `POST /knowledge-bases/{id}/search`. [ADR 0017](adr/0017-knowledge-bases.md), [guide](stages/E1-multi-source-rag.md) | Merged |
| E1.2 | Three ways to decide where to search, behind `POST /chat/multi`: a router picks, search everything and merge (reciprocal rank fusion, then the optional reranker), or the model picks through a tool argument. [ADR 0018](adr/0018-multi-source-routing-strategies.md) | Merged |
| E1.3 | A comparison of the three on 24 labelled questions (one corpus, both, neither), replayable without keys; `just eval-multi`. [ADR 0019](adr/0019-multi-source-strategy-results.md) | Merged |
| E1.4 | A similarity floor for each knowledge base, calibrated on its own corpus (`just kb-calibrate`); the farm-supply handbook gets 0.64, the CRM floor becomes 0.60 in both editions ([ADR 0024](adr/0024-crm-similarity-floor-0-60.md)). [ADR 0023](adr/0023-per-corpus-similarity-floor.md) | Merged |

## New routes and settings (E1.1)

| Route or setting | What it does |
| --- | --- |
| `GET /api/v1/knowledge-bases` | The knowledge bases (`crm` and the extra ones) with their description, collection and chunk count |
| `POST /api/v1/knowledge-bases/{id}/ingest` | Rebuilds an extra knowledge base from its folder; never touches the CRM documents |
| `POST /api/v1/knowledge-bases/{id}/search` | `{"query": "...", "topK": 4}`: the chunks of that knowledge base only, with citations |
| `POST /api/v1/chat/multi` | A chat question answered from several knowledge bases; `"strategy"`: `route` (default), `all` or `agent`; the response adds `routing` and a `knowledgeBase` on each citation |
| `knowledge-bases.extra[]` (`application.yml`) | `id`, `label`, `description`, `source-dir` of each extra knowledge base |
| `KB_AGRI_SUPPLY_DIR` | Folder of the sample farm-supply handbook (default: `sample-data/knowledge-bases/agri-supply`) |
| `knowledge-bases.extra[].min-similarity`, `retrieval.min-similarity` (`RETRIEVAL_MIN_SIMILARITY`) | The similarity floor of a knowledge base, and the global default (0.60) |
| `POST /api/v1/guard/check` and `GUARD_CHECK_ENABLED` (J7.4) | A dry run of the guard on one text for the guard comparison: `{"text": ...}` returns the rules' verdict and the classifier's (safe, unsafe or unavailable); off by default (404), never writes the audit log |
| `company` in the knowledge-base search body (J7.2) | A company name: scopes the search to that company's documents and the company-agnostic ones; unknown name 404, non-string 422 |
| `similarityFloor` in `GET /knowledge-bases` and the search; `minSimilarity` in the search body | The floor in force; an override for calibration (0 shows every candidate) |
| `modelCalls` in `routing` | How many model calls the answer cost (router, tool rounds, answer) |

## J7.3: tracing (Java extension)

Spans for the request, model calls, searches, tool calls, guard scans and agent steps, off by default, never content. [ADR 0027](adr/0027-tracing-with-opentelemetry.md)

| Setting | What it does |
| --- | --- |
| `TRACING_ENABLED` (default `false`) | `true` sends spans to the endpoint below; off means no exporter, thread or network |
| `TRACING_ENDPOINT` | OTLP/HTTP base URL; default `http://localhost:3000/api/public/otel` (Langfuse) |
| `LANGFUSE_PUBLIC_KEY`, `LANGFUSE_SECRET_KEY` | Basic-auth keys of a Langfuse project; never printed; no header when empty |
| `TRACING_SERVICE_NAME`, `TRACING_EXPORT_TIMEOUT_SECONDS` | Service name (default `customer-compass-java`) and the export timeout (default 5) |

## E2 (reserved)

A second vector database for multi-source RAG (Qdrant first, Weaviate second) and a store comparison. Parked by the owner; not started.

## E3: a supervisor with specialist agents

Code map: `SupervisorGraph`, `SupervisorRun` and the nodes under `agent/workflow/nodes/supervisor/`; see [agents-and-nodes.md](agents-and-nodes.md) and the [walkthrough](code-walkthrough-langgraph4j-springai-langchain4j.md).

A coordinator that chooses, turn by turn, which specialist works next, with its choices enforced in code. Different from the fixed pipeline of the follow-up agent (J5).

| Slice | What | Status |
| --- | --- | --- |
| E3.1 | `POST /agent/supervise`: a LangGraph4j supervisor graph over five specialists (CRM facts, researcher over all knowledge bases, analyst, reviewer, drafter), allowed-lists enforced in code, the same approval gate. [ADR 0020](adr/0020-supervisor-with-specialist-agents.md), [guide](stages/E3-supervisor.md) | Merged |
| E3.2 | More autonomy: a plain question runs an answer team (an answerer specialist, fail-closed on citations, no gate); the supervisor writes its own search words. Parallel specialists left out. [ADR 0021](adr/0021-answer-team-and-supervisor-queries.md) | Merged |
| E3.3 | A comparison of the supervisor and the fixed pipeline on the ten golden cases, replayable without keys; `just eval-supervisor`. [ADR 0022](adr/0022-supervisor-versus-pipeline-results.md) | Merged |

| Route or setting | What it does |
| --- | --- |
| `POST /api/v1/agent/supervise` | The request of `/agent/recommend`; the answer adds `supervisor` (every decision) and waits at the same gate, so `/agent/confirm` resumes it |
| `SUPERVISOR_MAX_TURNS` (`supervisor.max-turns`) | How often the supervisor may decide (default 10) |

## E7: Graph RAG (optional, off by default)

The twin of the Python edition's Graph RAG. The model reads the documents once into a Neo4j graph (LangChain4j `LLMGraphTransformer`, `Neo4jGraph`, `KnowledgeGraphWriter`); a question is answered from the Qdrant chunks plus the relations around them, through a LangGraph4j graph. Qdrant stays. [ADR 0057](adr/0057-graph-rag-java.md), [guide](stages/E7-graph-rag.md).

| Route or setting | What it does |
| --- | --- |
| `POST /api/v1/chat/graph` | The `/chat/rag` request; the answer adds `graph` (status, hops, relations); 409 while `GRAPH_RAG` is off |
| `POST /api/v1/graph/ingest` | Builds the graph from the sample documents (`just graph-ingest`); 409 while off |
| `GRAPH_RAG` (`graph-rag.mode`) | `off` (default) or `on` |
| `NEO4J_URI`, `NEO4J_USER`, `NEO4J_PASSWORD` | Neo4j address (default `bolt://localhost:27687`); never printed |

## E8: Multimodal RAG (optional, off by default)

The twin of the Python edition's Multimodal RAG. A vision model writes a caption for each picture (PNG, JPEG, one page of a PDF); the captions are indexed in Qdrant (`<collection>_images`); a question is answered from document chunks plus matching picture captions, and the best one or two pictures are shown to a vision model again with the question. [ADR 0058](adr/0058-multimodal-rag-java.md), [guide](stages/E8-multimodal-rag.md).

| Route or setting | What it does |
| --- | --- |
| `POST /api/v1/chat/images` | The `/chat/rag` request; the answer adds `images` (search, look, sources); 409 while `MULTIMODAL_RAG` is off |
| `POST /api/v1/images/ingest` | Captions and indexes the sample pictures (`just image-ingest`); 409 while off |
| `MULTIMODAL_RAG` (`multimodal.mode`) | `off` (default) or `on` |
| `VISION_MODEL`, `MULTIMODAL_LOOK`, `IMAGES_DIR`, `IMAGE_MAX_BYTES`, `IMAGE_MAX_PAGES`, `MULTIMODAL_LOOK_MAX_IMAGES`, `MULTIMODAL_IMAGE_HITS` | Vision model first choice, the second look on or off, the pictures folder, limits |
