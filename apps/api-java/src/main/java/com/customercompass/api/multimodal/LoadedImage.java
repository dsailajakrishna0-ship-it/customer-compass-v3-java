package com.customercompass.api.multimodal;

import com.customercompass.api.llm.ChatImage;

/** The checked bytes of one picture (a PNG or JPEG, or a PDF page drawn as a PNG). */
public record LoadedImage(byte[] data, String mimeType) {

  public ChatImage asChatImage() {
    return new ChatImage(mimeType, data);
  }

  /** Never the bytes. */
  @Override
  public String toString() {
    return "LoadedImage[" + mimeType + ", " + data.length + " bytes]";
  }
}
