package com.customercompass.api.graphrag;

import java.util.List;

/** One relation handed to the answer: (subject) -[relation]-> (object), and where it was read. */
public record GraphFact(
    String subject,
    String subjectType,
    String relation,
    String object,
    String objectType,
    List<String> sources) {

  public GraphFact {
    sources = sources == null ? List.of() : List.copyOf(sources);
  }

  /** The text a model reads: {@code Maya Chen (Person) RAISED Slow export (Issue)}. */
  public String text() {
    return "%s (%s) %s %s (%s)".formatted(subject, subjectType, relation, object, objectType);
  }
}
