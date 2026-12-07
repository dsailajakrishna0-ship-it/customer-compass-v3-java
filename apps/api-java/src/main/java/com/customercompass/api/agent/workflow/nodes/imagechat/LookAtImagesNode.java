package com.customercompass.api.agent.workflow.nodes.imagechat;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.VisionAgent;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.multimodal.ImageFiles;
import com.customercompass.api.multimodal.ImageRejectedException;
import com.customercompass.api.multimodal.ImageSource;
import com.customercompass.api.multimodal.LoadedImage;
import com.customercompass.api.multimodal.MultimodalProperties;
import com.customercompass.api.observability.Tracing;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code look}: the {@link VisionAgent} reads the best one or two retrieved pictures
 * again, with the question. A caption is written once for every possible question, so it may lack
 * the one number asked for; the picture itself has it.
 *
 * <p>FAILS OPEN: with {@code MULTIMODAL_LOOK=off}, a picture that cannot be opened or a model chain
 * that fails, the answer is written from the captions alone and the response says what happened
 * (the class of the error only). A path from the index is only opened inside the images folder
 * ({@link ImageFiles#resolve}).
 */
@AgentNode(AgentRole.VISION)
@Component
public class LookAtImagesNode implements GraphNode {

  private static final Logger log = LoggerFactory.getLogger("com.customercompass.api.multimodal");

  private final ImageFiles files;
  private final MultimodalProperties settings;

  public LookAtImagesNode(ImageFiles files, MultimodalProperties settings) {
    this.files = files;
    this.settings = settings;
  }

  /** The best distinct pictures among the caption chunks (a picture has several), best first. */
  public static List<Map<String, Object>> picturesToLookAt(
      List<Map<String, Object>> imageFound, int limit) {
    Set<String> seen = new HashSet<>();
    var chosen = new ArrayList<Map<String, Object>>();
    for (Map<String, Object> chunk : imageFound) {
      if (seen.add(chunk.get("sourcePath") + "#" + chunk.get("page"))) {
        chosen.add(chunk);
      }
    }
    return chosen.subList(0, Math.min(limit, chosen.size()));
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    if (!settings.lookEnabled()) {
      return Map.of(
          "readings",
          List.of(),
          "look",
          Map.of("status", "skipped", "reason", "MULTIMODAL_LOOK=off"));
    }
    List<Map<String, Object>> targets =
        picturesToLookAt(
            state.<List<Map<String, Object>>>value("image_found").orElse(List.of()),
            settings.lookMaxImages());
    List<Map<String, Object>> messages =
        state.<List<Map<String, Object>>>value("messages").orElseThrow();
    // the guarded question: a model never sees the raw text
    String question = (String) messages.get(messages.size() - 1).get("content");
    var readings = new ArrayList<Map<String, Object>>();
    int failed = 0;
    String firstError = null;
    try (var span =
        Tracing.span("image.look", "chain", Tracing.attrs("image.attempted", targets.size()))) {
      for (Map<String, Object> chunk : targets) {
        try {
          String sourcePath = (String) chunk.get("sourcePath");
          Integer page = (Integer) chunk.get("page");
          ImageSource source = files.resolve(sourcePath, page);
          if (source == null) {
            throw new ImageRejectedException("not a picture inside the images folder");
          }
          LoadedImage pixels = files.read(source);
          VisionAgent.Reading reading = VisionAgent.run(ctx.llm, question, pixels.asChatImage());
          ctx.noteCall("vision", reading.result());
          var item = new LinkedHashMap<String, Object>();
          item.put("sourcePath", sourcePath);
          item.put("page", page);
          item.put("text", reading.text());
          readings.add(item);
        } catch (RuntimeException e) {
          // one unreadable picture must not stop the answer; only the class is kept
          failed++;
          firstError = firstError == null ? e.getClass().getSimpleName() : firstError;
          log.warn("image_look_failed error={}", e.getClass().getSimpleName());
        }
      }
      String status = readings.isEmpty() ? "unavailable" : failed > 0 ? "partial" : "ok";
      span.set(Tracing.attrs("image.look_status", status, "image.read", readings.size()));
      var look = new LinkedHashMap<String, Object>();
      look.put("status", status);
      look.put("images", readings.size());
      look.put("attempted", targets.size());
      if (readings.isEmpty() && firstError != null) {
        look.put("reason", Objects.requireNonNull(firstError));
      }
      return Map.of("readings", readings, "look", look);
    }
  }
}
