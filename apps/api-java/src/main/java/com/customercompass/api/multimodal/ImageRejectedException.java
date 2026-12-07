package com.customercompass.api.multimodal;

/**
 * A file the layer will not read (too big, not a real PNG or JPEG, outside the folder). The message
 * says why, never what is in the file.
 */
public class ImageRejectedException extends RuntimeException {

  public ImageRejectedException(String message) {
    super(message);
  }

  public ImageRejectedException(String message, Throwable cause) {
    super(message, cause);
  }
}
