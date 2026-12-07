package com.customercompass.api.chat;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.LlmCall;
import com.customercompass.api.agent.workflow.runs.ImageChatRun;
import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.llm.gateway.ModelGateway;
import com.customercompass.api.multimodal.MultimodalProperties;
import com.customercompass.api.multimodal.VisionGateway;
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
 * POST /api/v1/chat/images: a question answered from document chunks AND pictures (a Java
 * extension, E8, ADR 0058; the twin of the Python edition's route of the same name, which is not
 * part of the shared API contract).
 *
 * <p>Off by default ({@code MULTIMODAL_RAG=off}): the route answers 409 and says how to turn it on,
 * and nothing else changes. On, it runs {@link ImageChatRun}: the same Qdrant search as {@code
 * /chat/rag}, plus a search over the captions of the ingested pictures, a look at the best pictures
 * by a vision model, and one answer over all of it. If the image side is unavailable (no key,
 * nothing ingested) the answer is written from the documents alone and the {@code images} field
 * says so. The request body is the RAG route's.
 */
@Tag(
    name = "Chat",
    description = "Question answering over the conversation, with and without sources.")
@RestController
@RequestMapping("/api/v1/chat/images")
class ImageChatController {

  private static final Logger log = LoggerFactory.getLogger(ImageChatController.class);

  static final String OFF_MESSAGE =
      "Multimodal RAG is off. Set MULTIMODAL_RAG=on, set OPENROUTER_API_KEY and run `just"
          + " image-ingest`.";

  private final ImageChatRun run;
  private final ModelGateway gateway;
  private final VisionGateway vision;
  private final MultimodalProperties settings;
  private final ObjectMapper json;

  ImageChatController(
      ImageChatRun run,
      ModelGateway gateway,
      VisionGateway vision,
      MultimodalProperties settings,
      ObjectMapper json) {
    this.run = run;
    this.gateway = gateway;
    this.vision = vision;
    this.settings = settings;
    this.json = json;
  }

  @Operation(
      summary = "Chat over documents and pictures (Multimodal RAG)",
      description =
          "Answers from document chunks plus the pictures (charts, diagrams, screenshots, scanned"
              + " PDFs) that match. 409 while MULTIMODAL_RAG is off; the images field says"
              + " unavailable when the picture side is.",
      requestBody =
          @io.swagger.v3.oas.annotations.parameters.RequestBody(
              content =
                  @io.swagger.v3.oas.annotations.media.Content(
                      mediaType = "application/json",
                      examples =
                          @io.swagger.v3.oas.annotations.media.ExampleObject(
                              value =
                                  "{\"messages\":[{\"role\":\"user\",\"content\":\"Which quarter had the most renewals for Acme Fabrication?\"}]}"))))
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
    // the vision role goes to the vision model chain; every other role to the text gateway
    LlmCall llm =
        (role, system, messages) ->
            role == AgentRole.VISION
                ? vision.generate(system, messages)
                : gateway.generate(system, messages, request.model());
    try {
      return response(run.run(request.messages(), llm));
    } catch (LlmUnavailableException | EmbeddingsUnavailableException e) {
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    } catch (RuntimeException e) {
      log.error("image_chat_failed", e);
      if (VectorIndex.isUnavailable(e)) {
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, VectorIndex.UNAVAILABLE_MESSAGE);
      }
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Could not answer with the images.");
    }
  }

  /** The RAG route's body (message, citations, usage, guardrail) plus an {@code images} object. */
  static Map<String, Object> response(ImageChatRun.Answer answer) {
    var citations = new ArrayList<Map<String, Object>>();
    List<RetrievedChunk> chunks = answer.chunks();
    for (int i = 0; i < chunks.size(); i++) {
      citations.add(RagContext.citation(i, chunks.get(i)));
    }
    // a picture's number is the [n] the answer cites: numbered after the document chunks
    var sources = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < answer.pictures().size(); i++) {
      RetrievedChunk picture = answer.pictures().get(i);
      var item = new LinkedHashMap<String, Object>();
      if (picture.page() != null) {
        item.put("page", picture.page());
      }
      item.put("number", chunks.size() + i + 1);
      item.put("title", picture.documentTitle());
      item.put("sourcePath", picture.sourcePath());
      item.put("companyName", picture.companyName());
      item.put("similarity", picture.similarity());
      item.put(
          "caption", picture.content().substring(0, Math.min(300, picture.content().length())));
      item.put(
          "readFromPicture",
          answer.readKeys().contains(picture.sourcePath() + "#" + picture.page()));
      sources.add(item);
    }
    var images = new LinkedHashMap<String, Object>();
    images.put("search", answer.images());
    images.put("look", answer.look());
    images.put("sources", sources);
    var body = new LinkedHashMap<String, Object>();
    body.put("message", answer.message());
    body.put("citations", citations);
    body.put("images", images);
    if (answer.result() != null) {
      body.put("usage", ChatController.usage(answer.result()));
    }
    body.put("guardrail", answer.guardrail());
    return body;
  }
}
