package com.customercompass.api.graphrag;

import java.util.List;
import java.util.Set;

/**
 * What the graph may contain: the node types and relationships a model is allowed to extract. The
 * same schema as the Python edition ({@code app/graphrag/schema.py}). A fixed schema keeps the
 * graph small and queryable; {@code LLMGraphTransformer} builds its prompt from it.
 *
 * <p>The Java {@code LLMGraphTransformer} takes the relation names only, not (from, relation, to)
 * triples as the Python one does, so {@link #permits} checks the triples after the model has
 * answered (ADR 0057).
 */
public final class GraphSchema {

  /** One allowed (from, relation, to). */
  public record Triple(String from, String relation, String to) {}

  public static final List<String> ALLOWED_NODES =
      List.of("Company", "Person", "Product", "Issue", "Contract");

  public static final List<Triple> ALLOWED_RELATIONSHIPS =
      List.of(
          new Triple("Person", "WORKS_AT", "Company"),
          new Triple("Company", "USES", "Product"),
          new Triple("Company", "HAS_ISSUE", "Issue"),
          new Triple("Person", "RAISED", "Issue"),
          new Triple("Issue", "AFFECTS", "Product"),
          new Triple("Company", "HAS_CONTRACT", "Contract"),
          new Triple("Contract", "COVERS", "Product"),
          new Triple("Person", "DISCUSSED", "Product"));

  /** Added to the transformer's own prompt (the same words as the Python edition). */
  public static final String INSTRUCTIONS =
      "Use a person's or company's full name exactly as the text writes it; never a pronoun or a"
          + " role such as 'the customer'. Name a product, issue or contract with a short noun"
          + " phrase from the text. Extract only facts the text states.";

  /**
   * One worked example for the transformer's prompt (invented names). The Java transformer insists
   * on an examples text, and a small model follows a JSON format better when it sees one. The
   * Python transformer has no such example; this is a difference, recorded in ADR 0057.
   */
  public static final String EXAMPLES =
      "Text: Dana Lee works at Brightside Dental. She raised the slow booking page issue.\n"
          + "Output: [{\"head\":\"Dana Lee\",\"head_type\":\"Person\",\"relation\":\"WORKS_AT\","
          + "\"tail\":\"Brightside Dental\",\"tail_type\":\"Company\"},"
          + "{\"head\":\"Dana Lee\",\"head_type\":\"Person\",\"relation\":\"RAISED\","
          + "\"tail\":\"Slow booking page\",\"tail_type\":\"Issue\"}]";

  /** The label added to every extracted node, and the label of the source chunk node. */
  public static final String ENTITY_LABEL = "__Entity__";

  public static final String CHUNK_LABEL = "Document";

  /** The relation from a chunk to the nodes read from it (the writer's default is HAS_ENTITY). */
  public static final String MENTIONS = "MENTIONS";

  private static final Set<Triple> TRIPLES = Set.copyOf(ALLOWED_RELATIONSHIPS);

  private GraphSchema() {}

  /** The relation names, for the transformer's prompt. */
  public static List<String> relationNames() {
    return ALLOWED_RELATIONSHIPS.stream().map(Triple::relation).distinct().toList();
  }

  /** Whether (from, relation, to) is one of the allowed triples. */
  public static boolean permits(String from, String relation, String to) {
    return TRIPLES.contains(new Triple(from, relation, to));
  }

  /**
   * The id that ties a graph chunk node to a Qdrant chunk. Qdrant's own point ids are random on
   * every ingest, but a chunk's file and its number in that file are the same each time the same
   * files are chunked.
   */
  public static String chunkKey(String sourcePath, int chunkIndex) {
    return sourcePath + "#" + chunkIndex;
  }
}
