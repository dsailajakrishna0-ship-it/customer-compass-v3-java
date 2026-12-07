package com.customercompass.api.graphrag;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The two query texts, read as text: read-only, two parameters, and nothing built from input. The
 * model never writes Cypher here (ADR 0057), so what matters is that these fixed texts cannot
 * change the database.
 */
class GraphExpanderQueryTests {

  private static final Pattern WRITE =
      Pattern.compile(
          "\\b(CREATE|MERGE|DELETE|DETACH|SET|REMOVE|DROP|LOAD|FOREACH|CALL)\\b",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern PARAMETER = Pattern.compile("\\$(\\w+)");

  @Test
  void bothQueriesAreReadOnly() {
    for (String query : GraphExpander.QUERIES.values()) {
      assertThat(WRITE.matcher(query).find()).as(query).isFalse();
    }
  }

  @Test
  void bothQueriesTakeExactlyTheChunkKeysAndTheLimit() {
    for (String query : GraphExpander.QUERIES.values()) {
      var names = PARAMETER.matcher(query).results().map(m -> m.group(1)).distinct().toList();
      assertThat(names).containsExactlyInAnyOrder("chunk_keys", "limit");
    }
  }

  @Test
  void theHopsAreChosenBetweenTwoTextsAndTheTwoHopOneStaysOnExtractedNodes() {
    assertThat(GraphExpander.QUERIES).containsOnlyKeys(1, 2);
    String two = GraphExpander.QUERIES.get(2);
    assertThat(two).contains("[*1..2]").contains("all(x IN nodes(p) WHERE x:__Entity__)");
    assertThat(GraphExpander.QUERIES.get(1)).doesNotContain("[*");
    assertThat(Stream.of(1, 2).map(GraphExpander.QUERIES::get))
        .allMatch(q -> q.contains("LIMIT $limit"));
  }
}
