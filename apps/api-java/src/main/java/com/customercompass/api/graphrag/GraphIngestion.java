package com.customercompass.api.graphrag;

import com.customercompass.api.llm.gateway.ModelGateway;
import com.customercompass.api.rag.ingestion.Chunker;
import com.customercompass.api.rag.ingestion.DocumentIngestionService;
import com.customercompass.api.rag.ingestion.SegmentChunk;
import com.customercompass.api.rag.reader.ParsedDocument;
import dev.langchain4j.community.data.document.graph.GraphDocument;
import dev.langchain4j.community.data.document.graph.GraphEdge;
import dev.langchain4j.community.data.document.graph.GraphNode;
import dev.langchain4j.community.data.document.transformer.graph.GraphTransformer;
import dev.langchain4j.community.data.document.transformer.graph.LLMGraphTransformer;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Graph ingestion: the same chunks as the Qdrant index, read into a Neo4j graph. The Java twin of
 * the Python edition's {@code app/graphrag/ingest.py}:
 *
 * <pre>documents -> the same chunks as the vector ingestion -> LLMGraphTransformer
 *   -> KnowledgeGraphWriter</pre>
 *
 * Like the vector ingestion it has a read-only phase first (every chunk is read by the model, in
 * memory) and a replace phase after it (the old graph is cleared and the new one written), so a run
 * that fails halfway leaves the previous graph as it was, and running it again never duplicates. A
 * chunk the model fails on (not JSON, a timeout) is skipped and counted, not fatal: if every chunk
 * fails, nothing is cleared.
 */
@Service
public class GraphIngestion {

  /** What a run did. */
  public record Summary(
      int documents, int chunks, int failedChunks, long entities, long relations) {}

  private static final Logger log = LoggerFactory.getLogger(GraphIngestion.class);

  private final GraphRagProperties properties;
  private final GraphStore store;
  private final ModelGateway gateway;
  private final Supplier<List<ParsedDocument>> documents;

  @Autowired
  public GraphIngestion(
      GraphRagProperties properties,
      GraphStore store,
      ModelGateway gateway,
      DocumentIngestionService source) {
    this(
        properties,
        store,
        gateway,
        () -> {
          try {
            return source.loadDocuments();
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
        });
  }

  /** A seam for tests: the documents come from the given supplier. */
  GraphIngestion(
      GraphRagProperties properties,
      GraphStore store,
      ModelGateway gateway,
      Supplier<List<ParsedDocument>> documents) {
    this.properties = properties;
    this.store = store;
    this.gateway = gateway;
    this.documents = documents;
  }

  /** The transformer for our schema, asking the model through the gateway. */
  GraphTransformer transformer() {
    return LLMGraphTransformer.builder()
        .model(new GatewayChatModel(gateway, properties.extractModel()))
        .allowedNodes(GraphSchema.ALLOWED_NODES)
        .allowedRelationships(GraphSchema.relationNames())
        .examples(GraphSchema.EXAMPLES)
        .additionalInstructions(GraphSchema.INSTRUCTIONS)
        .maxAttempts(properties.extractAttempts())
        .build();
  }

  public Summary ingest() {
    return ingest(transformer());
  }

  /** Replaces the graph with one read from the chunks. Throws when every chunk failed. */
  Summary ingest(GraphTransformer transformer) {
    List<ParsedDocument> parsed = documents.get();
    List<Document> chunks = chunkDocuments(parsed);
    var graphDocuments = new ArrayList<GraphDocument>();
    int failed = 0;
    for (Document chunk : chunks) {
      try {
        graphDocuments.add(restrictToSchema(transformer.transform(chunk)));
      } catch (RuntimeException e) {
        // one bad model reply must not stop the batch
        failed++;
        log.warn(
            "graph_extract_failed chunk={} error={}",
            chunk.metadata().getString("id"),
            e.getClass().getSimpleName());
      }
    }
    if (!chunks.isEmpty() && failed == chunks.size()) {
      throw new IllegalStateException(
          "The model could not be read into a graph for any chunk, so the existing graph was left"
              + " as it was. Check OPENROUTER_API_KEY and GRAPH_EXTRACT_MODEL (a larger model"
              + " follows the JSON format better).");
    }
    store.replace(graphDocuments);
    GraphStore.Counts found = store.counts();
    return new Summary(parsed.size(), chunks.size(), failed, found.entities(), found.relations());
  }

  /**
   * Every chunk of every sample document as a LangChain4j {@code Document}, with the id the graph
   * uses for it. The document's title and company go in front of the text, so a model can tell who
   * "she" is.
   */
  static List<Document> chunkDocuments(List<ParsedDocument> parsed) {
    var chunks = new ArrayList<Document>();
    for (ParsedDocument document : parsed) {
      for (SegmentChunk piece : Chunker.chunkSegments(document.segments())) {
        String header =
            document.title()
                + (document.companyName() == null
                    ? ""
                    : " (company: " + document.companyName() + ")");
        chunks.add(
            Document.from(
                header + "\n\n" + piece.chunk().content(),
                Metadata.from(
                    Map.of(
                        "id",
                        GraphSchema.chunkKey(document.sourcePath(), piece.chunk().index()),
                        "title",
                        document.title(),
                        "source_path",
                        document.sourcePath(),
                        "company",
                        document.companyName() == null ? "" : document.companyName()))));
      }
    }
    return chunks;
  }

  /**
   * Keeps only what the schema allows: the node types, and relations whose (from, relation, to) is
   * one of the allowed triples. This is the Python transformer's {@code strict_mode}, which the
   * Java transformer does not have (it takes relation names, not triples).
   */
  static GraphDocument restrictToSchema(GraphDocument read) {
    Set<GraphNode> nodes = new HashSet<>();
    for (GraphNode node : read.nodes()) {
      if (GraphSchema.ALLOWED_NODES.contains(node.type())) {
        nodes.add(node);
      }
    }
    Set<GraphEdge> relations = new HashSet<>();
    for (GraphEdge edge : read.relationships()) {
      if (nodes.contains(edge.sourceNode())
          && nodes.contains(edge.targetNode())
          && GraphSchema.permits(edge.sourceNode().type(), edge.type(), edge.targetNode().type())) {
        relations.add(edge);
      }
    }
    return GraphDocument.from(nodes, relations, read.source());
  }
}
