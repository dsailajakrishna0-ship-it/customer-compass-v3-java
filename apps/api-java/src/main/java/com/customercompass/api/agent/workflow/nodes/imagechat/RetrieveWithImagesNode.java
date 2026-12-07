package com.customercompass.api.agent.workflow.nodes.imagechat;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.multimodal.ImageIndex;
import com.customercompass.api.multimodal.MultimodalProperties;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import com.customercompass.api.rag.retrieval.Retriever;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code retrieve}: the best document chunks (the existing search, unchanged) and the
 * best picture captions. The image search FAILS OPEN: if nothing was ingested yet, Qdrant has no
 * image collection or the search fails, the answer is written from the documents alone and the
 * response says the image search was unavailable (the class of the error only, never its text).
 */
@PlainNode
@Component
public class RetrieveWithImagesNode implements GraphNode {

  private static final Logger log = LoggerFactory.getLogger("com.customercompass.api.multimodal");

  private final Retriever retriever;
  private final ImageIndex images;
  private final MultimodalProperties settings;

  public RetrieveWithImagesNode(
      Retriever retriever, ImageIndex images, MultimodalProperties settings) {
    this.retriever = retriever;
    this.images = images;
    this.settings = settings;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    String question = state.<String>value("question").orElseThrow();
    var out = new LinkedHashMap<String, Object>();
    out.put("found", retriever.retrieve(question).stream().map(c -> StateData.asMap(c)).toList());
    try {
      List<RetrievedChunk> captions = images.search(question, settings.imageHits());
      out.put("image_found", captions.stream().map(c -> StateData.asMap(c)).toList());
      out.put("images", Map.of("status", captions.isEmpty() ? "empty" : "ok"));
    } catch (RuntimeException e) {
      // fail open, whatever the image side did
      log.warn("image_search_failed error={}", e.getClass().getSimpleName());
      out.put("image_found", List.of());
      out.put("images", Map.of("status", "unavailable", "reason", e.getClass().getSimpleName()));
    }
    return out;
  }

  /**
   * Only when a picture was found is there anything to look at; otherwise straight to the answer.
   */
  public static String after(FlowState state) {
    return state.<List<Map<String, Object>>>value("image_found").orElse(List.of()).isEmpty()
        ? "answer"
        : "look";
  }
}
