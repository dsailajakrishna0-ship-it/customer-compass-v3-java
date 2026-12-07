package com.customercompass.api.graphrag;

import static com.customercompass.api.graphrag.GraphSchema.CHUNK_LABEL;
import static com.customercompass.api.graphrag.GraphSchema.ENTITY_LABEL;
import static com.customercompass.api.graphrag.GraphSchema.MENTIONS;

import dev.langchain4j.community.rag.content.retriever.neo4j.Neo4jGraph;
import java.util.List;
import java.util.Map;
import org.neo4j.driver.Record;
import org.neo4j.driver.Value;
import org.springframework.stereotype.Component;

/**
 * Expanding the best chunks with the relations around the things they mention.
 *
 * <p>One fixed, read-only Cypher query, run through {@code Neo4jGraph.executeRead} with parameters:
 * chunk keys (from the Qdrant hits), then the entities those chunks MENTION, then the relations
 * around them. A fixed query and not a model that writes Cypher (the same decision as the Python
 * edition, ADR 0049): the model would be writing queries from text that came from documents
 * (untrusted), and a wrong query gives a wrong answer without any sign of it. The model never
 * touches the database; it only reads facts this query returned.
 *
 * <p>The number of hops is chosen between two query texts (1 or 2), never built from input, and the
 * number of facts is a {@code LIMIT} parameter, so the query cannot grow with the data.
 */
@Component
public class GraphExpander {

  private final GraphConnection connection;
  private final GraphRagProperties properties;

  public GraphExpander(GraphConnection connection, GraphRagProperties properties) {
    this.connection = connection;
    this.properties = properties;
  }

  private static final String START =
      """
      MATCH (d:%s) WHERE d.id IN $chunk_keys
      MATCH (d)-[:%s]->(e:%s)
      WITH DISTINCT e
      """
          .formatted(CHUNK_LABEL, MENTIONS, ENTITY_LABEL);

  private static final String ONE_HOP =
      START
          + """
          MATCH (e)-[r]-(:%s)
          WITH DISTINCT r
          """
              .formatted(ENTITY_LABEL);

  // every node on the path must be an extracted node: a path through a chunk node would link
  // unrelated things
  private static final String TWO_HOPS =
      START
          + """
          MATCH p = (e)-[*1..2]-(:%s)
          WHERE all(x IN nodes(p) WHERE x:%s)
          UNWIND relationships(p) AS r
          WITH DISTINCT r
          """
              .formatted(ENTITY_LABEL, ENTITY_LABEL);

  private static final String RETURN =
      """
      WITH r, startNode(r) AS s, endNode(r) AS o
      RETURN s.id AS subject,
             [l IN labels(s) WHERE l <> '%1$s'][0] AS subject_type,
             type(r) AS relation,
             o.id AS object,
             [l IN labels(o) WHERE l <> '%1$s'][0] AS object_type,
             [(x:%2$s)-[:%3$s]->(s) | x.id][..3] AS sources
      ORDER BY subject, relation, object
      LIMIT $limit
      """
          .formatted(ENTITY_LABEL, CHUNK_LABEL, MENTIONS);

  /** The two query texts, by number of hops. Exposed for the test that reads them. */
  static final Map<Integer, String> QUERIES = Map.of(1, ONE_HOP + RETURN, 2, TWO_HOPS + RETURN);

  /**
   * The relations around the entities mentioned in the given chunks, as many hops and facts as the
   * settings say. Throws what the driver throws when Neo4j cannot be reached (the caller fails
   * open).
   */
  public List<GraphFact> expand(List<String> chunkKeys) {
    if (chunkKeys.isEmpty()) {
      return List.of();
    }
    return expand(connection.graph(), chunkKeys, properties.hops(), properties.maxFacts());
  }

  /** The same against a given graph (the test against a real Neo4j uses this). */
  List<GraphFact> expand(Neo4jGraph graph, List<String> chunkKeys, int hops, int limit) {
    if (chunkKeys.isEmpty()) {
      return List.of();
    }
    List<Record> rows =
        graph.executeRead(
            QUERIES.get(hops == 2 ? 2 : 1), Map.of("chunk_keys", chunkKeys, "limit", limit));
    return rows.stream().map(GraphExpander::fact).toList();
  }

  private static GraphFact fact(Record row) {
    return new GraphFact(
        row.get("subject").asString(""),
        typeOf(row.get("subject_type")),
        row.get("relation").asString(""),
        row.get("object").asString(""),
        typeOf(row.get("object_type")),
        row.get("sources").asList(Value::asString));
  }

  private static String typeOf(Value value) {
    return value.isNull() ? "Thing" : value.asString("Thing");
  }
}
