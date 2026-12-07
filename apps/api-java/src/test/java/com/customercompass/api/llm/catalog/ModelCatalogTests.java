package com.customercompass.api.llm.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class ModelCatalogTests {

  @Test
  void modelsYamlIsReadWithItsDefaultChainAndSavedList() throws Exception {
    var catalog = ModelCatalogLoader.parse(new ClassPathResource("models.yaml").getInputStream());

    assertThat(catalog.openrouter().defaultModel()).isEqualTo("liquid/lfm-2.5-2.6b:free");
    assertThat(catalog.openrouter().fallbackChain())
        .containsExactly("google/gemma-4-31b-it:free", "google/gemma-4-26b-a4b-it:free");
    assertThat(catalog.openrouter().lastKnownGood()).isNotEmpty();
    assertThat(catalog.openrouter().lastKnownGood().get(0).name()).startsWith("LiquidAI");
  }

  @Test
  void theVisionSectionIsReadAndTheChainIsTheDefaultThenTheFallbacks() throws Exception {
    var catalog = ModelCatalogLoader.parse(new ClassPathResource("models.yaml").getInputStream());

    assertThat(catalog.vision()).isNotNull();
    assertThat(catalog.vision().defaultModel()).isEqualTo("google/gemma-4-31b-it:free");
    assertThat(catalog.vision().chain())
        .containsExactly(
            "google/gemma-4-31b-it:free",
            "google/gemma-4-26b-a4b-it:free",
            "nvidia/nemotron-3.5-super-vl:free",
            "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free");
  }

  @Test
  void aFileWithoutAVisionSectionStillLoadsAndHasNoVisionChain() throws Exception {
    String yaml =
        "openrouter:\n  default: a:free\n  fallback_chain: [b:free]\n  last_known_good: []\n";

    var catalog =
        ModelCatalogLoader.parse(
            new java.io.ByteArrayInputStream(
                yaml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

    assertThat(catalog.vision()).isNull();
    assertThat(catalog.openrouter().defaultModel()).isEqualTo("a:free");
  }

  @Test
  void aVisionChainWithARepeatedModelIsRejected() {
    assertThatThrownBy(
            () -> new ModelCatalog.Vision("a:free", java.util.List.of("b:free", "a:free")))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
