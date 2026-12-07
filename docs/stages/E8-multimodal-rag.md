# Stage E8: Multimodal RAG (Java twin of the Python stage)

Decision record: [ADR 0058](../adr/0058-multimodal-rag-java.md). Off by default.

![Multimodal RAG: ingest and the chat graph](../img/diagrams/e8-multimodal-rag.png)

Source of the diagram: [diagrams/e8-multimodal-rag.mmd](../diagrams/e8-multimodal-rag.mmd).

| Piece | File | Job |
| --- | --- | --- |
| Settings | `multimodal/MultimodalProperties.java`, `application.yml` (`multimodal:`), `models.yaml` (`vision:`) | mode, limits, the vision model chain |
| A picture in a message | `llm/ChatImage.java`, `ChatMessage.java`, `llm/gateway/SpringAiModelClient.java` | Spring AI `Media` becomes an `image_url` block |
| Vision models | `multimodal/VisionGateway.java` | the existing `ModelGateway` over the `vision` chain |
| Files | `multimodal/ImageFiles.java` | type from bytes, size and pixel limits, PDF pages, safe path |
| Ingest | `multimodal/ImageIngestion.java`, `ImageIndex.java`, `ImageIngestController.java` | caption, chunk, embed, Qdrant `<collection>_images` |
| Graph | `agent/workflow/graphs/ImageChatGraph.java`, `runs/ImageChatRun.java`, nodes in `nodes/imagechat/`, `agents/VisionAgent.java` | the four-node LangGraph4j graph |
| Route | `chat/ImageChatController.java` | `POST /api/v1/chat/images` |

Sample pictures: `sample-data/images/` (a chart, an account map, a ticket screenshot, a scanned invoice PDF; copied byte for byte from the Python repo) and `sample-data/images-adversarial/vendor-notice.png` (a picture that contains an instruction, for the injection test).

## How to try it

1. Without a key: `./mvnw -B -ntp verify` from `apps/api-java`. Notice the `ImageFilesTests`, `ImageChatRunTests`, `ImageIngestionTests` and `ImageChatShapeTests` results.
2. With keys (`OPENROUTER_API_KEY`, `GOOGLE_API_KEY`) and Postgres and Qdrant up, start the API with `MULTIMODAL_RAG=on` and run `just image-ingest`. Expect `images: 5, captioned: 5` (the invoice is one page).
3. Ask `just images "Which quarter had the most renewals at Acme Fabrication?"`. Expect Q3 (12 renewals), `images.look.status` `ok` and a source with `readFromPicture: true`.
4. More questions with known answers: who decides the Northstar renewal (Ravi Menon, VP Operations; Tomas Brandt's security review blocks it; renewal 15 January 2027); ticket HP-2291 (priority P2, assigned Sam Ortiz, next update 2026-11-25); the Golden Valley invoice GV-5530 (total due 18,450.00, due 2026-11-30).
5. `MULTIMODAL_LOOK=off` skips the second look: the answer comes from captions only, so exact numbers may be missing.
6. With `MULTIMODAL_RAG=off` both routes answer 409.
