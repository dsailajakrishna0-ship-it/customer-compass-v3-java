package com.customercompass.api.rag;

import com.customercompass.api.rag.retrieval.KeywordIndex;
import io.qdrant.client.ConditionFactory;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import io.qdrant.client.grpc.Common;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.google.genai.embedding.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.stereotype.Component;

/**
 * The document index: Gemini embeddings plus a Qdrant collection, both through Spring AI. Nothing
 * is built until first use, so the application starts without a key and without Qdrant running; a
 * missing key then says what to set, instead of a start-up failure.
 */
@Component
public class VectorIndex {

  private final RagProperties properties;
  private final Supplier<EmbeddingModel> embeddingFactory;
  private final Supplier<QdrantClient> clientFactory;

  /**
   * Guards lazy set-up and the collection swap. A ReentrantLock, not synchronized: recreate() and
   * addEmbedded() make network calls to Qdrant, and on Java 21 a virtual thread blocked inside
   * synchronized pins its carrier thread (ADR 0056).
   */
  private final ReentrantLock lock = new ReentrantLock();

  private volatile EmbeddingModel embeddings;
  private volatile QdrantClient client;
  private volatile VectorStore store;

  @org.springframework.beans.factory.annotation.Autowired
  public VectorIndex(RagProperties properties) {
    this(properties, null, null);
  }

  /** An index over another collection (an extra knowledge base, ADR 0017). */
  public static VectorIndex create(RagProperties properties) {
    return new VectorIndex(properties);
  }

  /** A seam for tests: a fake embedding model and a Qdrant client for a test container. */
  VectorIndex(
      RagProperties properties,
      Supplier<EmbeddingModel> embeddingFactory,
      Supplier<QdrantClient> clientFactory) {
    this.properties = properties;
    this.embeddingFactory = embeddingFactory != null ? embeddingFactory : this::googleEmbeddings;
    this.clientFactory = clientFactory != null ? clientFactory : this::qdrantClient;
  }

  public EmbeddingModel embeddings() {
    lock.lock();
    try {
      if (embeddings == null) {
        embeddings = embeddingFactory.get();
      }
      return embeddings;
    } finally {
      lock.unlock();
    }
  }

  public QdrantClient client() {
    lock.lock();
    try {
      if (client == null) {
        client = clientFactory.get();
      }
      return client;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Embeds the texts (at most 100 per request, each answer checked) WITHOUT touching the
   * collection, so a caller can embed everything first and replace the index only when every vector
   * exists.
   */
  public List<float[]> embedAll(List<String> texts) {
    EmbeddingModel model = embeddings();
    return new BatchedEmbeddings(model, model.dimensions()).embed(texts);
  }

  /**
   * Stores chunks whose vectors were computed earlier with {@link #embedAll}: no embedding call is
   * made here (the store is given a model that answers from the ready vectors).
   */
  public void addEmbedded(List<Document> points, List<float[]> vectors) {
    lock.lock();
    try {
      var ready = PrecomputedEmbeddings.of(points, vectors, embeddings().dimensions());
      QdrantVectorStore.builder(client(), ready)
          .collectionName(properties.collection())
          .initializeSchema(false)
          .build()
          .add(points);
    } finally {
      lock.unlock();
    }
  }

  /** The vector store over the (existing or new) collection. */
  public VectorStore store() {
    lock.lock();
    try {
      if (store == null) {
        store = newStore();
      }
      return store;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Drops the collection and creates it empty, so re-ingesting never duplicates or leaves stale
   * points behind (the same rule as the Python edition).
   */
  public void recreate() {
    lock.lock();
    try {
      String keywords = properties.collection() + "_bm25";
      try {
        if (Boolean.TRUE.equals(client().collectionExistsAsync(properties.collection()).get())) {
          client().deleteCollectionAsync(properties.collection()).get();
        }
        // the keyword vectors (hybrid search, ADR 0016) are rebuilt with the chunks
        if (Boolean.TRUE.equals(client().collectionExistsAsync(keywords).get())) {
          client().deleteCollectionAsync(keywords).get();
        }
        client().createCollectionAsync(KeywordIndex.definition(keywords)).get();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while recreating the collection", e);
      } catch (ExecutionException e) {
        throw new IllegalStateException("Could not recreate the Qdrant collection", e.getCause());
      }
      store = newStore();
    } finally {
      lock.unlock();
    }
  }

  /** What a caller is told when Qdrant cannot be reached at all. */
  public static final String UNAVAILABLE_MESSAGE =
      "The vector store (Qdrant) is not reachable. Start it (just qdrant) and try again;"
          + " the API reconnects by itself within a minute.";

  /**
   * True when the failure, or anything it was caused by, is gRPC saying the server is unavailable:
   * Qdrant is not running, or not yet. Spring AI wraps such errors in several layers.
   */
  public static boolean isUnavailable(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof io.grpc.StatusRuntimeException grpc
          && grpc.getStatus().getCode() == io.grpc.Status.Code.UNAVAILABLE) {
        return true;
      }
    }
    return false;
  }

  /** How many chunks are stored, in total or for one document. */
  public long count(Long documentId) {
    Common.Filter filter =
        documentId == null
            ? Common.Filter.getDefaultInstance()
            : Common.Filter.newBuilder()
                .addMust(ConditionFactory.match("document_id", documentId))
                .build();
    try {
      if (!Boolean.TRUE.equals(client().collectionExistsAsync(properties.collection()).get())) {
        return 0;
      }
      return client().countAsync(properties.collection(), filter, true).get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while counting chunks", e);
    } catch (ExecutionException e) {
      throw new IllegalStateException("Could not count the stored chunks", e.getCause());
    }
  }

  private VectorStore newStore() {
    QdrantVectorStore created =
        QdrantVectorStore.builder(client(), embeddings())
            .collectionName(properties.collection())
            .initializeSchema(true)
            .build();
    try {
      created.afterPropertiesSet(); // creates the collection when it does not exist yet
    } catch (Exception e) {
      throw new IllegalStateException("Could not prepare the Qdrant collection", e);
    }
    return created;
  }

  private EmbeddingModel googleEmbeddings() {
    if (!properties.hasGoogleKey()) {
      throw new EmbeddingsUnavailableException(
          "GOOGLE_API_KEY is not set. Put it in the environment (or the .env file in the project"
              + " root) without a leading #, then restart the API.");
    }
    var details =
        GoogleGenAiEmbeddingConnectionDetails.builder().apiKey(properties.googleApiKey()).build();
    var options =
        GoogleGenAiTextEmbeddingOptions.builder()
            .model(properties.embeddingModel())
            .dimensions(properties.embeddingDimensions())
            .build();
    return new FixedDimensionsEmbeddingModel(
        new GoogleGenAiTextEmbeddingModel(details, options), properties.embeddingDimensions());
  }

  private QdrantClient qdrantClient() {
    return new QdrantClient(
        QdrantGrpcClient.newBuilder(properties.qdrantHost(), properties.qdrantGrpcPort(), false)
            .build());
  }
}
