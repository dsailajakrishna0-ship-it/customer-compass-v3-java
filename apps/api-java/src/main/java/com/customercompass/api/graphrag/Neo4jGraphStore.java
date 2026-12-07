package com.customercompass.api.graphrag;

import static com.customercompass.api.graphrag.GraphSchema.CHUNK_LABEL;
import static com.customercompass.api.graphrag.GraphSchema.ENTITY_LABEL;
import static com.customercompass.api.graphrag.GraphSchema.MENTIONS;

import dev.langchain4j.community.data.document.graph.GraphDocument;
import dev.langchain4j.community.rag.content.retriever.neo4j.KnowledgeGraphWriter;
import dev.langchain4j.community.rag.content.retriever.neo4j.Neo4jGraph;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * The graph store on Neo4j. The writing is {@link KnowledgeGraphWriter} (one MERGE per node and
 * relationship, so writing the same graph twice adds nothing; each chunk becomes a {@code Document}
 * node that {@code MENTIONS} what was read from it); what is ours is the two queries that clear and
 * count.
 */
@Component
public class Neo4jGraphStore implements GraphStore {

  private final GraphConnection connection;

  public Neo4jGraphStore(GraphConnection connection) {
    this.connection = connection;
  }

  @Override
  public void replace(List<GraphDocument> documents) {
    Neo4jGraph graph = connection.graph();
    graph.executeWrite(
        "MATCH (n) WHERE n:%s OR n:%s DETACH DELETE n".formatted(ENTITY_LABEL, CHUNK_LABEL));
    if (documents.isEmpty()) {
      return;
    }
    KnowledgeGraphWriter.builder()
        .graph(graph)
        .label(ENTITY_LABEL)
        .relType(MENTIONS)
        .build()
        .addGraphDocuments(documents, true);
  }

  @Override
  public Counts counts() {
    Neo4jGraph graph = connection.graph();
    return new Counts(
        count(graph, "MATCH (d:%s) RETURN count(d) AS n".formatted(CHUNK_LABEL)),
        count(graph, "MATCH (e:%s) RETURN count(e) AS n".formatted(ENTITY_LABEL)),
        count(graph, "MATCH (:%1$s)-[r]->(:%1$s) RETURN count(r) AS n".formatted(ENTITY_LABEL)));
  }

  private static long count(Neo4jGraph graph, String cypher) {
    return graph.executeRead(cypher).get(0).get("n").asLong();
  }
}
