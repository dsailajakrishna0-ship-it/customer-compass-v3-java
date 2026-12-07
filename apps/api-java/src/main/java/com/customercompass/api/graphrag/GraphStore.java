package com.customercompass.api.graphrag;

import dev.langchain4j.community.data.document.graph.GraphDocument;
import java.util.List;

/**
 * Where an ingested graph is written: replace everything graph ingestion wrote before, and count
 * what is there. A seam so the ingestion rules can be tested without a database.
 */
public interface GraphStore {

  /** What the graph holds. */
  record Counts(long chunks, long entities, long relations) {}

  /** Removes what an earlier ingestion wrote (and nothing else), then writes {@code documents}. */
  void replace(List<GraphDocument> documents);

  Counts counts();
}
