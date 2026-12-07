package com.customercompass.api.graphrag;

import com.customercompass.api.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/graph/ingest (E7): reads the sample documents into the Neo4j graph; the target of
 * {@code just graph-ingest}. The Python edition does this as a command; the Java edition ingests
 * through its API, like documents and knowledge bases. Off while {@code GRAPH_RAG=off}.
 */
@Tag(name = "Graph", description = "The optional Graph RAG layer (Java extension E7).")
@RestController
@RequestMapping("/api/v1/graph")
class GraphIngestController {

  private static final Logger log = LoggerFactory.getLogger(GraphIngestController.class);

  static final String OFF_MESSAGE =
      "Graph RAG is off. Set GRAPH_RAG=on, start Neo4j (`just neo4j`) and restart the API.";

  private final GraphRagProperties settings;
  private final GraphIngestion ingestion;

  GraphIngestController(GraphRagProperties settings, GraphIngestion ingestion) {
    this.settings = settings;
    this.ingestion = ingestion;
  }

  @Operation(
      summary = "Read the documents into the graph",
      description =
          "Replaces the graph with one read from the same chunks as the vector index. A chunk the"
              + " model cannot be read for is skipped and counted; if every chunk fails the old"
              + " graph is left as it was (502). 409 while GRAPH_RAG is off.")
  @PostMapping("/ingest")
  Map<String, Object> ingest() {
    if (!settings.enabled()) {
      throw new ApiException(HttpStatus.CONFLICT, OFF_MESSAGE);
    }
    GraphIngestion.Summary summary;
    try {
      summary = ingestion.ingest();
    } catch (IllegalStateException e) {
      // our own message: every chunk failed, the old graph was left alone
      throw new ApiException(HttpStatus.BAD_GATEWAY, e.getMessage());
    } catch (RuntimeException e) {
      // anything else (a driver message can carry an address) is replaced by a fixed text
      log.error("graph_ingest_failed", e);
      throw new ApiException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "Graph ingestion failed ("
              + e.getClass().getSimpleName()
              + "). Is Neo4j running"
              + " (`just neo4j`)? Check the API log.");
    }
    var body = new LinkedHashMap<String, Object>();
    body.put("documents", summary.documents());
    body.put("chunks", summary.chunks());
    body.put("failedChunks", summary.failedChunks());
    body.put("entities", summary.entities());
    body.put("relations", summary.relations());
    return body;
  }
}
