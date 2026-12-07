package com.customercompass.api.multimodal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.customercompass.api.llm.ChatImage;
import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.Completion;
import com.customercompass.api.llm.LlmProperties;
import com.customercompass.api.llm.catalog.ModelCatalog;
import com.customercompass.api.llm.catalog.ModelCatalog.OpenRouter;
import com.customercompass.api.llm.catalog.ModelCatalog.Vision;
import com.customercompass.api.llm.gateway.ModelCallException;
import com.customercompass.api.llm.gateway.ModelClient;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The vision chain is the existing gateway over the vision models: order, override, fallback. */
class VisionGatewayTests {

  /** Fails the models named in {@code failing}, answers from the others; remembers what it saw. */
  private static class Fake implements ModelClient {
    final List<String> calls = new ArrayList<>();
    final List<List<ChatMessage>> seen = new ArrayList<>();
    final List<String> failing;

    Fake(String... failing) {
      this.failing = List.of(failing);
    }

    @Override
    public Completion complete(String model, String system, List<ChatMessage> messages) {
      calls.add(model);
      seen.add(messages);
      if (failing.contains(model)) {
        throw new ModelCallException(ModelCallException.Kind.SERVER_ERROR, "boom");
      }
      return new Completion("A chart.", 5, 3);
    }
  }

  private static final ModelCatalog CATALOG =
      new ModelCatalog(
          new OpenRouter("text:free", List.of(), List.of()),
          new Vision("v1:free", List.of("v2:free", "v3:free")));

  private static VisionGateway gateway(ModelCatalog catalog, String visionModel, Fake client) {
    var llm = new LlmProperties("k", "", 60, 0, 1, 30, "", 16, 30);
    var settings = new MultimodalProperties("on", visionModel, "", 5_000_000, 5, 2, "on", 2);
    return new VisionGateway(llm, catalog, client, millis -> {}, Clock.systemUTC(), settings);
  }

  private static List<ChatMessage> withPicture() {
    return List.of(
        ChatMessage.userWithImage("Describe.", new ChatImage("image/png", new byte[] {9})));
  }

  @Test
  void theChainIsTheVisionDefaultThenItsFallbacksNotTheTextChain() {
    assertThat(gateway(CATALOG, "", new Fake()).models())
        .containsExactly("v1:free", "v2:free", "v3:free");
  }

  @Test
  void visionModelPutsTheChosenModelFirstAndDoesNotRepeatIt() {
    assertThat(gateway(CATALOG, "v3:free", new Fake()).models())
        .containsExactly("v3:free", "v1:free", "v2:free");
    assertThat(gateway(CATALOG, "z:free", new Fake()).models())
        .containsExactly("z:free", "v1:free", "v2:free", "v3:free");
  }

  @Test
  void aFailingFirstModelFallsThroughToTheNextAndThePictureReachesTheClient() {
    var client = new Fake("v1:free");

    var result = gateway(CATALOG, "", client).generate("system", withPicture());

    assertThat(result.content()).isEqualTo("A chart.");
    assertThat(client.calls).containsExactly("v1:free", "v2:free");
    assertThat(client.seen.get(1).get(0).images()).hasSize(1);
    assertThat(client.seen.get(1).get(0).images().get(0).data()).containsExactly(9);
  }

  @Test
  void withNoVisionConfigurationItSaysSoAndModelsIsEmpty() {
    var none = new ModelCatalog(new OpenRouter("text:free", List.of(), List.of()));
    var gateway = gateway(none, "", new Fake());

    assertThat(gateway.models()).isEmpty();
    assertThatThrownBy(() -> gateway.generate("s", withPicture()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No vision model is configured");
  }

  @Test
  void aVisionModelSetByTheVariableWorksWithoutAVisionSection() {
    var none = new ModelCatalog(new OpenRouter("text:free", List.of(), List.of()));

    assertThat(gateway(none, "only:free", new Fake()).models()).containsExactly("only:free");
  }
}
