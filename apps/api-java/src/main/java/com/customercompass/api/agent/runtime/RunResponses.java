package com.customercompass.api.agent.runtime;

import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.rag.EmbeddingsUnavailableException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * What every run does at its end, shared by the account-review run and the supervisor run: build
 * the response body, say what a finished run looks like in a span, and decide which failure the
 * caller should see.
 */
public final class RunResponses {

  private RunResponses() {}

  /** route, status and trace first, then the extras in the order given. */
  public static Map<String, Object> response(String status, Trace trace, Object... extras) {
    var body = new LinkedHashMap<String, Object>();
    body.put("route", "agent");
    body.put("status", status);
    body.put("trace", trace.toList());
    for (int i = 0; i < extras.length; i += 2) {
      body.put((String) extras[i], extras[i + 1]);
    }
    return body;
  }

  /** What a finished run says about itself: its status and how many steps it took, no content. */
  public static Map<String, Object> runAttributes(Map<String, Object> body) {
    var attributes = new LinkedHashMap<String, Object>();
    attributes.put("agent.status", String.valueOf(body.get("status")));
    if (body.get("trace") instanceof List<?> steps) {
      attributes.put("agent.steps", steps.size());
    }
    return attributes;
  }

  public static <T extends Throwable> T find(Throwable error, Class<T> type) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (type.isInstance(cause)) {
        return type.cast(cause);
      }
    }
    return null;
  }

  /**
   * The failure the caller should see: a model or embeddings problem as it is, anything else
   * wrapped.
   */
  public static RuntimeException unwrap(ExecutionException error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof LlmUnavailableException llm) {
        return llm;
      }
      if (cause instanceof EmbeddingsUnavailableException embeddings) {
        return embeddings;
      }
    }
    Throwable cause = error.getCause() == null ? error : error.getCause();
    return cause instanceof RuntimeException runtime ? runtime : new IllegalStateException(cause);
  }
}
