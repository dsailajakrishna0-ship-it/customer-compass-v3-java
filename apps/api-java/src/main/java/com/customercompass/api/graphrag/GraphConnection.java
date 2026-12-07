package com.customercompass.api.graphrag;

import dev.langchain4j.community.rag.content.retriever.neo4j.Neo4jGraph;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Config;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The connection to Neo4j, built on first use (so the application starts, and Graph RAG stays
 * invisible, without a Neo4j). {@link Neo4jGraph} verifies the connection and reads the schema when
 * it is built (the APOC plugin is needed); a failure is not remembered, so the next call tries
 * again. The lock is a {@link ReentrantLock}, not {@code synchronized}, because building makes
 * network calls (virtual threads, ADR 0056).
 */
@Component
public class GraphConnection {

  private static final Logger log = LoggerFactory.getLogger(GraphConnection.class);

  private final GraphRagProperties properties;
  private final ReentrantLock lock = new ReentrantLock();
  private volatile Neo4jGraph graph;

  public GraphConnection(GraphRagProperties properties) {
    this.properties = properties;
  }

  /** The graph; throws what the driver throws when Neo4j cannot be reached. */
  public Neo4jGraph graph() {
    Neo4jGraph local = graph;
    if (local != null) {
      return local;
    }
    lock.lock();
    try {
      if (graph == null) {
        graph = connect();
      }
      return graph;
    } finally {
      lock.unlock();
    }
  }

  private Neo4jGraph connect() {
    // a short connection timeout: when Neo4j is down the answer falls back to the chunks quickly
    Driver driver =
        GraphDatabase.driver(
            properties.neo4jUri(),
            AuthTokens.basic(properties.neo4jUser(), properties.neo4jPassword()),
            Config.builder()
                .withConnectionTimeout(3, TimeUnit.SECONDS)
                .withMaxTransactionRetryTime(5, TimeUnit.SECONDS)
                .build());
    try {
      return Neo4jGraph.builder().driver(driver).build();
    } catch (RuntimeException e) {
      driver.close();
      throw e;
    }
  }

  @PreDestroy
  void close() {
    lock.lock();
    try {
      if (graph != null) {
        graph.close();
        graph = null;
      }
    } catch (RuntimeException e) {
      log.debug("graph_close_failed", e);
    } finally {
      lock.unlock();
    }
  }
}
