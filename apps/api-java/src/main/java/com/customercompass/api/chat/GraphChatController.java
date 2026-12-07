package com.customercompass.api.chat;

import com.customercompass.api.agent.agents.LlmCall;
import com.customercompass.api.agent.workflow.runs.GraphChatRun;
import com.customercompass.api.graphrag.GraphFact;
import com.customercompass.api.graphrag.GraphRagProperties;
import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.llm.gateway.ModelGateway;
import com.customercompass.api.rag.EmbeddingsUnavailableException;
import com.customercompass.api.rag.RagContext;
import com.customercompass.api.rag.VectorIndex;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import com.customercompass.api.web.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * POST /api/v1/chat/graph: a question answered from the best chunks AND the relations around them
 * (a Java extension, E7, ADR 0057; the twin of the Python edition's route of the same name, which
 * is not part of the shared API contract).
 *
 * <p>Off by default ({@code GRAPH_RAG=off}): the route answers 409 and says how to turn it on, and
 * nothing else changes. On, it runs {@link GraphChatRun}: the same Qdrant search as {@code
 * /chat/rag}, then a read-only look in Neo4j at what those chunks mention, then one answer over
 * both. If Neo4j is unavailable the answer is written from the chunks alone and the {@code graph}
 * field says {@code unavailable}. The request body is the RAG route's.
 */
@Tag(
    name = "Chat",
    description = "Question answering over the conversation, with and without sources.")
@RestController
@RequestMapping("/api/v1/chat/graph")
class GraphChatController {

  private static final Logger log = LoggerFactory.getLogger(GraphChatController.class);

  static final String OFF_MESSAGE =
      "Graph RAG is off. Set GRAPH_RAG=on, start Neo4j (`just neo4j`) and run `just graph-ingest`.";

  private final GraphChatRun run;
  private final ModelGateway gateway;
  private final GraphRagProperties settings;
  private final ObjectMapper json;

  GraphChatController(
      GraphChatRun run, ModelGateway gateway, GraphRagProperties settings, ObjectMapper json) {
    this.run = run;
    this.gateway = gateway;
    this.settings = settings;
    this.json = json;
  }

  @Operation(
      summary = "Chat over documents and the graph (Graph RAG)",
      description =
          "Answers from document chunks plus the graph relations around the things they mention."
              + " 409 while GRAPH_RAG is off; the graph field says unavailable when Neo4j is.",
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @io.swagger.v3.oas.annotations.media.Content(
                      mediaType = "application/json",
                      examples =
                          @io.swagger.v3.oas.annotations.media.ExampleObject(
                              value =
                                  "{\"messages\":[{\"role\":\"user\",\"content\":\"Who at Acme Fabrication raised the export problem, and which product does it affect?\"}]}"))))
  @PostMapping(consumes = MediaType.ALL_VALUE)
  Map<String, Object> chat(
      @RequestBody(required = false) String raw,
      @RequestHeader(value = HttpHeaders.CONTENT_TYPE, required = false) String contentType) {
    if (!settings.enabled()) {
      throw new ApiException(HttpStatus.CONFLICT, OFF_MESSAGE);
    }
    return chat(ChatRequestValidator.parse(raw, contentType, json));
  }

  Map<String, Object> chat(JsonNode body) {
    ChatRequest request = ChatRequestValidator.validate(body, json);
    LlmCall llm = (role, system, messages) -> gateway.generate(system, messages, request.model());
    try {
      return response(run.run(request.messages(), llm));
    } catch (LlmUnavailableException | EmbeddingsUnavailableException e) {
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    } catch (RuntimeException e) {
      log.error("graph_chat_failed", e);
      if (VectorIndex.isUnavailable(e)) {
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, VectorIndex.UNAVAILABLE_MESSAGE);
      }
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Could not answer with the graph.");
    }
  }

  /** The RAG route's body (message, citations, usage, guardrail) plus a {@code graph} object. */
  static Map<String, Object> response(GraphChatRun.Answer answer) {
    var citations = new ArrayList<Map<String, Object>>();
    List<RetrievedChunk> chunks = answer.chunks();
    for (int i = 0; i < chunks.size(); i++) {
      citations.add(RagContext.citation(i, chunks.get(i)));
    }
    // a relation's number is the [n] the answer cites: numbered after the chunks
    var facts = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < answer.facts().size(); i++) {
      GraphFact fact = answer.facts().get(i);
      var item = new LinkedHashMap<String, Object>();
      item.put("number", chunks.size() + i + 1);
      item.put("subject", fact.subject());
      item.put("subjectType", fact.subjectType());
      item.put("relation", fact.relation());
      item.put("object", fact.object());
      item.put("objectType", fact.objectType());
      item.put("sources", fact.sources());
      facts.add(item);
    }
    var graph = new LinkedHashMap<String, Object>(answer.graph());
    graph.put("facts", facts);
    var body = new LinkedHashMap<String, Object>();
    body.put("message", answer.message());
    body.put("citations", citations);
    body.put("graph", graph);
    if (answer.result() != null) {
      body.put("usage", ChatController.usage(answer.result()));
    }
    body.put("guardrail", answer.guardrail());
    return body;
  }
}
