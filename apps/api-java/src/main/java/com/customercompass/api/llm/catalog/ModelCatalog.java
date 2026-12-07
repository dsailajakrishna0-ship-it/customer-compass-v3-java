package com.customercompass.api.llm.catalog;

import java.util.ArrayList;
import java.util.List;

/**
 * The free-model catalogue from models.yaml (the same file as the Python edition's). {@code vision}
 * is the optional chain of models that can read an image (E8 Multimodal RAG, ADR 0058); it is null
 * when the file has no such section.
 */
public record ModelCatalog(OpenRouter openrouter, Vision vision) {

  public ModelCatalog(OpenRouter openrouter) {
    this(openrouter, null);
  }

  /**
   * default: used when a request names no model. fallbackChain: tried in order when it fails.
   * lastKnownGood: shown in the model dropdown when OpenRouter's live list cannot be fetched.
   */
  public record OpenRouter(
      String defaultModel, List<String> fallbackChain, List<Model> lastKnownGood) {}

  public record Model(String id, String name) {}

  /**
   * The models that can read an image: {@code defaultModel} first, then {@code fallbackChain} in
   * order when one fails. Free models rotate, so this is data, like the chat fallback chain.
   */
  public record Vision(String defaultModel, List<String> fallbackChain) {

    public Vision {
      fallbackChain = fallbackChain == null ? List.of() : List.copyOf(fallbackChain);
      var all = new ArrayList<String>();
      all.add(defaultModel);
      all.addAll(fallbackChain);
      if (all.stream().distinct().count() != all.size()) {
        throw new IllegalArgumentException("the vision chain lists a model twice");
      }
    }

    /** The whole chain, first choice first. */
    public List<String> chain() {
      var all = new ArrayList<String>();
      all.add(defaultModel);
      all.addAll(fallbackChain);
      return all;
    }
  }
}
