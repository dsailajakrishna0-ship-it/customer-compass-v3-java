package com.customercompass.api.graphrag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the optional Graph RAG layer (the Python edition's GRAPH_RAG and NEO4J_* variables,
 * E7). Off by default: the routes answer 409 and nothing connects to Neo4j.
 *
 * @param mode {@code on} or {@code off} (anything else counts as off)
 * @param neo4jUri the Bolt address; the scratch Neo4j of {@code just neo4j} listens on 27687
 * @param neo4jUser the database user
 * @param neo4jPassword the development default of the scratch container; set your own elsewhere
 * @param hops how far from the entities of the best chunks to look: 1 or 2
 * @param maxFacts the most relations handed to the answer
 * @param extractModel the model that reads the documents into a graph; empty means the gateway's
 *     default chain
 * @param extractAttempts how many times one chunk is tried before it is skipped and counted
 */
@ConfigurationProperties("graph-rag")
public record GraphRagProperties(
    @DefaultValue("off") String mode,
    @DefaultValue("bolt://localhost:27687") String neo4jUri,
    @DefaultValue("neo4j") String neo4jUser,
    @DefaultValue("customer_compass_dev") String neo4jPassword,
    @DefaultValue("1") int hops,
    @DefaultValue("20") int maxFacts,
    @DefaultValue("") String extractModel,
    @DefaultValue("2") int extractAttempts) {

  public GraphRagProperties {
    hops = hops == 2 ? 2 : 1;
    maxFacts = Math.max(1, Math.min(100, maxFacts));
    extractAttempts = Math.max(1, extractAttempts);
  }

  public boolean enabled() {
    return "on".equalsIgnoreCase(mode == null ? "" : mode.strip());
  }
}
