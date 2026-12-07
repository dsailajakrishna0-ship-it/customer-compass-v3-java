package com.customercompass.api.graphrag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.langchain4j.community.data.document.graph.GraphDocument;
import dev.langchain4j.community.data.document.graph.GraphEdge;
import dev.langchain4j.community.data.document.graph.GraphNode;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Config;
import org.neo4j.driver.GraphDatabase;

/**
 * The store and the fixed queries against a REAL Neo4j with APOC. It runs only when {@code
 * NEO4J_TEST_URI} names one (for example {@code just test-graph-neo4j}, which starts a scratch
 * Neo4j for it and removes it), and skips otherwise, so the normal build needs no database. It
 * found nothing of the owner's to clear: the store only deletes the {@code __Entity__} and {@code
 * Document} nodes graph ingestion wrote.
 */
class Neo4jGraphIntegrationTests {

  private static final String URI = System.getenv("NEO4J_TEST_URI");
  private static final String PASSWORD =
      System.getenv("NEO4J_TEST_PASSWORD") == null
          ? "customer_compass_dev"
          : System.getenv("NEO4J_TEST_PASSWORD");

  private static GraphConnection connection;
  private static Neo4jGraphStore store;
  private static GraphExpander expander;

  @BeforeAll
  static void connect() {
    assumeTrue(
        URI != null && !URI.isBlank(), "NEO4J_TEST_URI is not set: no Neo4j to test against");
    var properties = new GraphRagProperties("on", URI, "neo4j", PASSWORD, 1, 20, "", 1);
    try (var probe =
        GraphDatabase.driver(
            URI,
            AuthTokens.basic("neo4j", PASSWORD),
            Config.builder()
                .withConnectionTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
                .build())) {
      probe.verifyConnectivity();
    } catch (RuntimeException e) {
      assumeTrue(
          false, "Neo4j at NEO4J_TEST_URI is not reachable: " + e.getClass().getSimpleName());
    }
    connection = new GraphConnection(properties);
    store = new Neo4jGraphStore(connection);
    expander = new GraphExpander(connection, properties);
  }

  @AfterAll
  static void clear() {
    if (store != null) {
      store.replace(List.of());
      connection.close();
    }
  }

  private static final GraphNode MAYA = GraphNode.from("Maya Chen", "Person");
  private static final GraphNode ACME = GraphNode.from("Acme Fabrication", "Company");
  private static final GraphNode EXPORT = GraphNode.from("Slow export", "Issue");
  private static final GraphNode DASHBOARD = GraphNode.from("Dashboard", "Product");

  private static Document chunk(String key) {
    return Document.from("text of " + key, Metadata.from(Map.of("id", key)));
  }

  /**
   * Chunk a states two relations about Maya, chunk b one about the issue, chunk c only names Acme.
   */
  private static List<GraphDocument> sample() {
    return List.of(
        GraphDocument.from(
            Set.of(MAYA, ACME, EXPORT),
            Set.of(GraphEdge.from(MAYA, ACME, "WORKS_AT"), GraphEdge.from(MAYA, EXPORT, "RAISED")),
            chunk("docs/a.md#0")),
        GraphDocument.from(
            Set.of(EXPORT, DASHBOARD),
            Set.of(GraphEdge.from(EXPORT, DASHBOARD, "AFFECTS")),
            chunk("docs/b.md#0")),
        GraphDocument.from(Set.of(ACME), Set.of(), chunk("docs/c.md#0")));
  }

  @Test
  void writingTheSameGraphTwiceAddsNothing() {
    store.replace(sample());
    GraphStore.Counts once = store.counts();
    store.replace(sample());

    assertThat(store.counts()).isEqualTo(once);
    assertThat(once).isEqualTo(new GraphStore.Counts(3, 4, 3));
  }

  @Test
  void replaceClearsWhatAnEarlierIngestionWroteAndNothingElse() {
    var graph = connection.graph();
    graph.executeWrite("CREATE (:KeepMe {id: 'keep'})");
    store.replace(sample());
    store.replace(List.of(sample().get(2)));

    assertThat(store.counts()).isEqualTo(new GraphStore.Counts(1, 1, 0));
    assertThat(graph.executeRead("MATCH (k:KeepMe) RETURN count(k) AS n").get(0).get("n").asLong())
        .isEqualTo(1);
    graph.executeWrite("MATCH (k:KeepMe) DELETE k");
  }

  @Test
  void oneHopFindsTheRelationsOfTheEntitiesAChunkMentions() {
    store.replace(sample());

    List<GraphFact> facts = expander.expand(connection.graph(), List.of("docs/c.md#0"), 1, 20);

    // chunk c names only Acme; one hop reaches only the relation that touches Acme
    assertThat(facts)
        .extracting(GraphFact::text)
        .containsExactly("Maya Chen (Person) WORKS_AT Acme Fabrication (Company)");
    assertThat(facts.get(0).sources()).contains("docs/a.md#0");
  }

  @Test
  void twoHopsReachOneRelationFurtherAndStayOnExtractedNodes() {
    store.replace(sample());

    List<GraphFact> facts = expander.expand(connection.graph(), List.of("docs/c.md#0"), 2, 20);

    assertThat(facts)
        .extracting(GraphFact::text)
        .containsExactlyInAnyOrder(
            "Maya Chen (Person) WORKS_AT Acme Fabrication (Company)",
            "Maya Chen (Person) RAISED Slow export (Issue)");
  }

  @Test
  void theLimitAndAnUnknownChunkKeyAreRespected() {
    store.replace(sample());

    assertThat(expander.expand(connection.graph(), List.of("docs/a.md#0"), 1, 1)).hasSize(1);
    assertThat(expander.expand(connection.graph(), List.of("docs/none.md#9"), 2, 20)).isEmpty();
    assertThat(expander.expand(List.of())).isEmpty();
  }

  @Test
  void theTypeLabelsComeBackAsTheTypesOfTheSchema() {
    store.replace(sample());

    GraphFact fact =
        expander.expand(connection.graph(), List.of("docs/b.md#0"), 1, 20).stream()
            .filter(f -> f.relation().equals("AFFECTS"))
            .findFirst()
            .orElseThrow();

    assertThat(fact.subjectType()).isEqualTo("Issue");
    assertThat(fact.objectType()).isEqualTo("Product");
  }
}
