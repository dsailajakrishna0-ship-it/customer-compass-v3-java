package com.customercompass.api.agent.agents;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What every agent's reply parser needs. Small models often break JSON, so each parser has a safe
 * fallback instead of throwing; these are the helpers they share. Nothing here calls a model.
 */
public final class AgentReplies {

  public static final int TASK_NOTE_MAX_CHARS = 300;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private AgentReplies() {}

  /**
   * The outermost {...} of a model reply (models often add prose or code fences around JSON), or
   * null when nothing parses to an object.
   */
  public static JsonNode parseJsonObject(String text) {
    int start = text.indexOf('{');
    int end = text.lastIndexOf('}');
    if (start == -1 || end <= start) {
      return null;
    }
    try {
      JsonNode parsed = JSON.readTree(text.substring(start, end + 1));
      return parsed.isObject() ? parsed : null;
    } catch (JacksonException e) {
      return null;
    }
  }

  static List<String> stringList(JsonNode value) {
    var items = new ArrayList<String>();
    if (value != null && value.isArray()) {
      value.forEach(item -> items.add(asText(item)));
    }
    return items;
  }

  static String asText(JsonNode node) {
    return node.isTextual() ? node.asText() : node.toString();
  }

  /** Python's {@code " ".join(text.split())}: runs of whitespace become one space, ends trimmed. */
  static String collapse(String text) {
    String trimmed = text.strip();
    return trimmed.isEmpty() ? "" : String.join(" ", trimmed.split("\\s+"));
  }

  /** The first {@code max} characters (code points, as Python slices). */
  static String cut(String text, int max) {
    return text.codePointCount(0, text.length()) <= max
        ? text
        : text.substring(0, text.offsetByCodePoints(0, max));
  }
}
