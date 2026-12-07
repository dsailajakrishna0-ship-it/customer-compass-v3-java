package com.customercompass.api.multimodal;

import com.customercompass.api.rag.EmbeddingsUnavailableException;
import com.customercompass.api.rag.VectorIndex;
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
 * POST /api/v1/images/ingest (E8): captions the sample pictures and stores the captions in Qdrant;
 * the target of {@code just image-ingest}. The Python edition does this as a command; the Java
 * edition ingests through its API, like documents, knowledge bases and the graph. Off while {@code
 * MULTIMODAL_RAG=off}.
 */
@Tag(name = "Images", description = "The optional Multimodal RAG layer (Java extension E8).")
@RestController
@RequestMapping("/api/v1/images")
class ImageIngestController {

  private static final Logger log = LoggerFactory.getLogger(ImageIngestController.class);

  static final String OFF_MESSAGE =
      "Multimodal RAG is off. Set MULTIMODAL_RAG=on, set OPENROUTER_API_KEY and restart the API.";

  private final MultimodalProperties settings;
  private final ImageIngestion ingestion;

  ImageIngestController(MultimodalProperties settings, ImageIngestion ingestion) {
    this.settings = settings;
    this.ingestion = ingestion;
  }

  @Operation(
      summary = "Caption the pictures and index the captions",
      description =
          "Replaces the image index with one built from the pictures in the images folder. A"
              + " picture that cannot be read or captioned is skipped and counted; if every"
              + " picture fails the old index is left as it was (502). 409 while MULTIMODAL_RAG is"
              + " off.")
  @PostMapping("/ingest")
  Map<String, Object> ingest() {
    if (!settings.enabled()) {
      throw new ApiException(HttpStatus.CONFLICT, OFF_MESSAGE);
    }
    ImageIngestion.Summary summary;
    try {
      summary = ingestion.ingest();
    } catch (EmbeddingsUnavailableException e) {
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    } catch (IllegalStateException e) {
      // our own message: no picture could be captioned, or no folder; the old index was left alone
      throw new ApiException(HttpStatus.BAD_GATEWAY, e.getMessage());
    } catch (RuntimeException e) {
      log.error("image_ingest_failed", e);
      if (VectorIndex.isUnavailable(e)) {
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, VectorIndex.UNAVAILABLE_MESSAGE);
      }
      // anything else (a driver message can carry an address) is replaced by a fixed text
      throw new ApiException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "Image ingestion failed (" + e.getClass().getSimpleName() + "). Check the API log.");
    }
    var body = new LinkedHashMap<String, Object>();
    body.put("images", summary.images());
    body.put("captioned", summary.captioned());
    body.put("failed", summary.failed());
    body.put("chunks", summary.chunks());
    return body;
  }
}
