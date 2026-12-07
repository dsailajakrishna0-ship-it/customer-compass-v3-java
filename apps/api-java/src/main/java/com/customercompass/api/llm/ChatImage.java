package com.customercompass.api.llm;

import java.util.Arrays;

/**
 * One picture attached to a user message (E8 Multimodal RAG, ADR 0058): the bytes of a checked PNG
 * or JPEG and its MIME type. It never appears in a log, a trace or a response; only the model
 * client reads it, and Spring AI turns it into the {@code image_url} content block of the request.
 */
public record ChatImage(String mimeType, byte[] data) {

  @Override
  public boolean equals(Object other) {
    return other instanceof ChatImage that
        && mimeType.equals(that.mimeType)
        && Arrays.equals(data, that.data);
  }

  @Override
  public int hashCode() {
    return 31 * mimeType.hashCode() + Arrays.hashCode(data);
  }

  /** Never the bytes: a message that is printed by mistake must not carry a picture with it. */
  @Override
  public String toString() {
    return "ChatImage[" + mimeType + ", " + data.length + " bytes]";
  }
}
