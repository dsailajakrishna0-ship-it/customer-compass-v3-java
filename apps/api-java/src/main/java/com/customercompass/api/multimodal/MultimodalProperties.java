package com.customercompass.api.multimodal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the optional Multimodal RAG layer (the Python edition's MULTIMODAL_RAG, VISION_MODEL,
 * IMAGES_DIR, IMAGE_MAX_BYTES, IMAGE_MAX_PAGES, LOOK_MAX_IMAGES, MULTIMODAL_LOOK and IMAGE_HITS,
 * E8). Off by default: the routes answer 409, no vision model is called and nothing else changes.
 *
 * @param mode {@code on} or {@code off} (anything else counts as off)
 * @param visionModel the vision model asked first; empty means the first model of the {@code
 *     vision} chain in models.yaml
 * @param imagesDir the folder of pictures; empty means {@code sample-data/images} above the working
 *     directory. The look step opens files only inside it
 * @param imageMaxBytes a larger file is refused (and so is a PDF page that draws larger)
 * @param imageMaxPages the most pages read from one PDF
 * @param lookMaxImages the most pictures a vision model is shown per question
 * @param look {@code on} or {@code off}; off answers from the captions alone (no vision call at
 *     question time)
 * @param imageHits the most caption chunks searched for per question
 */
@ConfigurationProperties("multimodal")
public record MultimodalProperties(
    @DefaultValue("off") String mode,
    @DefaultValue("") String visionModel,
    @DefaultValue("") String imagesDir,
    @DefaultValue("5000000") long imageMaxBytes,
    @DefaultValue("5") int imageMaxPages,
    @DefaultValue("2") int lookMaxImages,
    @DefaultValue("on") String look,
    @DefaultValue("2") int imageHits) {

  public MultimodalProperties {
    imageMaxBytes = Math.max(10_000, Math.min(20_000_000, imageMaxBytes));
    imageMaxPages = Math.max(1, Math.min(50, imageMaxPages));
    lookMaxImages = Math.max(1, Math.min(4, lookMaxImages));
    imageHits = Math.max(1, Math.min(8, imageHits));
  }

  public boolean enabled() {
    return "on".equalsIgnoreCase(mode == null ? "" : mode.strip());
  }

  public boolean lookEnabled() {
    return "on".equalsIgnoreCase(look == null ? "" : look.strip());
  }
}
