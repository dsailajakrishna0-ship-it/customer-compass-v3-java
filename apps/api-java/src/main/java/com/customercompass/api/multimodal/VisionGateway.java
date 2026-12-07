package com.customercompass.api.multimodal;

import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.llm.LlmProperties;
import com.customercompass.api.llm.catalog.ModelCatalog;
import com.customercompass.api.llm.catalog.ModelCatalog.OpenRouter;
import com.customercompass.api.llm.gateway.ModelClient;
import com.customercompass.api.llm.gateway.ModelGateway;
import com.customercompass.api.llm.gateway.Sleeper;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The model chain that can READ AN IMAGE (E8 Multimodal RAG, ADR 0058). It is not a second routing
 * policy: it is the existing {@link ModelGateway}, built a second time over the {@code vision}
 * chain of models.yaml instead of the chat chain. So the same retries with doubling waits, the same
 * cool-down of a model that just failed, the same "an empty answer is a failed attempt" fallback,
 * the same tracing span and the same limit on concurrent model calls apply to a picture, and none
 * of that is written again. (The Python edition could not do this, because its gateway's message
 * type is text only; here a message may carry a {@code ChatImage}, which Spring AI sends as an
 * {@code image_url} content block.)
 *
 * <p>The limit on concurrent calls is the gateway's own, so pictures have their own permits beside
 * the text model's (ADR 0056): a burst of pictures cannot starve the answer step, and the other way
 * round.
 */
@Component
public class VisionGateway {

  static final String NOT_CONFIGURED =
      "No vision model is configured. Add a `vision` section to models.yaml or set VISION_MODEL.";

  private final ModelGateway gateway; // null when no vision model is configured
  private final String first;

  public VisionGateway(
      LlmProperties llm,
      ModelCatalog catalog,
      ModelClient client,
      Sleeper sleeper,
      Clock clock,
      MultimodalProperties settings) {
    String configured = settings.visionModel().strip();
    ModelCatalog.Vision vision = catalog.vision();
    if (configured.isEmpty() && vision == null) {
      this.gateway = null;
      this.first = null;
      return;
    }
    this.first = configured.isEmpty() ? vision.defaultModel() : configured;
    List<String> rest = vision == null ? List.of() : vision.chain();
    // the chain of the inner gateway: the first choice, then the rest of the vision chain
    var chain =
        new OpenRouter(
            first, rest.stream().filter(model -> !model.equals(first)).toList(), List.of());
    this.gateway = new ModelGateway(llm, new ModelCatalog(chain), client, sleeper, clock);
  }

  /** The models in the order they are tried, or empty when none is configured. */
  public List<String> models() {
    return gateway == null ? List.of() : gateway.chain(first);
  }

  /**
   * One call to a vision model with the picture inside {@code messages}. A failure surfaces as the
   * gateway's own {@code LlmUnavailableException}; the callers fail open.
   */
  public GenerationResult generate(String systemPrompt, List<ChatMessage> messages) {
    if (gateway == null) {
      throw new IllegalStateException(NOT_CONFIGURED);
    }
    return gateway.generate(systemPrompt, messages, first);
  }
}
