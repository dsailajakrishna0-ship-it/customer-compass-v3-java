package com.customercompass.api.multimodal;

import com.customercompass.api.rag.RagProperties;
import com.customercompass.api.rag.VectorIndex;
import com.customercompass.api.rag.retrieval.KeywordIndex;
import com.customercompass.api.rag.retrieval.RerankProperties;
import com.customercompass.api.rag.retrieval.Reranker;
import com.customercompass.api.rag.retrieval.RetrievalProperties;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import com.customercompass.api.rag.retrieval.Retriever;
import java.util.List;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The index of the picture captions: a Qdrant collection of its own, {@code <collection>_images},
 * searched with the same retriever as the documents (dense or hybrid, the similarity floor, the
 * optional reranker). There is no second search implementation; this is the mechanism of the extra
 * knowledge bases (ADR 0017) used for captions. The CRM collection and the {@code documents} table
 * are never touched, and re-ingesting the documents does not remove the captions (or the other way
 * round).
 */
@Component
public class ImageIndex {

  /** The captions live in {@code <collection>_images}. */
  public static final String COLLECTION_SUFFIX = "images";

  /** The {@code doc_type} of a caption chunk. */
  public static final String DOC_TYPE = "image";

  private final VectorIndex index;
  private final KeywordIndex keywords;
  private final Retriever retriever;
  private final String collection;

  @Autowired
  public ImageIndex(
      RagProperties rag,
      JdbcClient jdbc,
      Reranker reranker,
      RerankProperties rerank,
      RetrievalProperties retrieval) {
    this(rag, jdbc, reranker, rerank, retrieval, VectorIndex::create);
  }

  /** A seam for tests: how the caption index is built (a fake embedding model). */
  public ImageIndex(
      RagProperties rag,
      JdbcClient jdbc,
      Reranker reranker,
      RerankProperties rerank,
      RetrievalProperties retrieval,
      Function<RagProperties, VectorIndex> indexFactory) {
    this.collection = rag.collection() + "_" + COLLECTION_SUFFIX;
    var own =
        new RagProperties(
            rag.qdrantHost(),
            rag.qdrantGrpcPort(),
            collection,
            rag.googleApiKey(),
            rag.embeddingModel(),
            rag.embeddingDimensions(),
            rag.sampleDataDir());
    this.index = indexFactory.apply(own);
    this.keywords = new KeywordIndex(index, own);
    this.retriever =
        new Retriever(
            index, own, jdbc, reranker, rerank, keywords, retrieval, retrieval.minSimilarity());
  }

  public String collection() {
    return collection;
  }

  public VectorIndex index() {
    return index;
  }

  public KeywordIndex keywords() {
    return keywords;
  }

  /**
   * The best caption chunks for the question, at most {@code hits}. Throws when the collection does
   * not exist (nothing ingested yet) or Qdrant cannot be reached; the caller fails open.
   */
  public List<RetrievedChunk> search(String question, int hits) {
    return retriever.retrieve(question, hits);
  }
}
