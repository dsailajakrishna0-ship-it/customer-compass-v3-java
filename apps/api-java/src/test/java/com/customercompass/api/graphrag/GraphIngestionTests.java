package com.customercompass.api.graphrag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.customercompass.api.llm.Completion;
import com.customercompass.api.llm.LlmProperties;
import com.customercompass.api.llm.catalog.ModelCatalog;
import com.customercompass.api.llm.catalog.ModelCatalog.Model;
import com.customercompass.api.llm.catalog.ModelCatalog.OpenRouter;
import com.customercompass.api.llm.gateway.ModelClient;
import com.customercompass.api.llm.gateway.ModelGateway;
import com.customercompass.api.rag.reader.ParsedDocument;
import com.customercompass.api.rag.reader.Segment;
import dev.langchain4j.community.data.document.graph.GraphDocument;
import dev.langchain4j.community.data.document.graph.GraphEdge;
import dev.langchain4j.community.data.document.graph.GraphNode;
import dev.langchain4j.community.data.document.transformer.graph.GraphTransformer;
import dev.langchain4j.data.document.Document;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The ingestion rules, with a fake store and a scripted model: the chunks get their keys, a chunk
 * the model fails on is skipped and counted, nothing is replaced when every chunk fails, and
 * nothing outside the schema is written. The extraction itself is the framework's {@code
 * LLMGraphTransformer}, run here against a scripted gateway.
 */
class GraphIngestionTests {

  static class FakeStore implements GraphStore {
    final List<List<GraphDocument>> replaced = new ArrayList<>();

    @Override
    public void replace(List<GraphDocument> documents) {
      replaced.add(documents);
    }

    @Override
    public Counts counts() {
      long entities =
          replaced.isEmpty() ? 0 : replaced.get(0).stream().mapToLong(d -> d.nodes().size()).sum();
      long relations =
          replaced.isEmpty()
              ? 0
              : replaced.get(0).stream().mapToLong(d -> d.relationships().size()).sum();
      return new Counts(0, entities, relations);
    }
  }

  private static ParsedDocument document(String path, String title, String company, String text) {
    return new ParsedDocument(path, title, "md", company, List.of(new Segment(text, null, null)));
  }

  private static final List<ParsedDocument> DOCUMENTS =
      List.of(
          document(
              "sample-data/documents/acme-call.md",
              "Acme call notes",
              "Acme Fabrication",
              "Maya Chen works at Acme Fabrication. She raised the slow export issue."),
          document("sample-data/documents/handbook.md", "Handbook", null, "Plain text."));

  private static GraphIngestion ingestion(FakeStore store, ModelClient client) {
    var props = new GraphRagProperties("on", "bolt://x", "neo4j", "p", 1, 20, "", 1);
    var llm = new LlmProperties("k", "m:free", 60, 0, 1, 30, "", 16, 30);
    var catalog =
        new ModelCatalog(new OpenRouter("m:free", List.of(), List.of(new Model("m:free", "m"))));
    var gateway = new ModelGateway(llm, catalog, client, ms -> {}, Clock.systemUTC());
    return new GraphIngestion(props, store, gateway, () -> DOCUMENTS);
  }

  @Test
  void everyChunkGetsTheKeyOfItsFileAndNumberAndAHeaderWithTheCompany() {
    List<Document> chunks = GraphIngestion.chunkDocuments(DOCUMENTS);

    assertThat(chunks).hasSize(2);
    assertThat(chunks.get(0).metadata().getString("id"))
        .isEqualTo("sample-data/documents/acme-call.md#0");
    assertThat(chunks.get(0).text()).startsWith("Acme call notes (company: Acme Fabrication)\n\n");
    assertThat(chunks.get(1).text()).startsWith("Handbook\n\n");
    assertThat(chunks.get(1).metadata().getString("company")).isEmpty();
  }

  @Test
  void theFrameworkTransformerReadsJsonFromTheModelAndOnlyTheSchemaIsKept() {
    var store = new FakeStore();
    ModelClient client =
        (model, system, messages) ->
            new Completion(
                """
                [{"head":"Maya Chen","head_type":"Person","relation":"WORKS_AT",
                  "tail":"Acme Fabrication","tail_type":"Company"},
                 {"head":"Maya Chen","head_type":"Person","relation":"RAISED",
                  "tail":"Slow export","tail_type":"Issue"},
                 {"head":"Acme Fabrication","head_type":"Company","relation":"WORKS_AT",
                  "tail":"Maya Chen","tail_type":"Person"},
                 {"head":"Maya Chen","head_type":"Person","relation":"LIKES",
                  "tail":"Tea","tail_type":"Drink"}]
                """,
                10,
                5);

    GraphIngestion.Summary summary = ingestion(store, client).ingest();

    assertThat(summary.chunks()).isEqualTo(2);
    assertThat(summary.failedChunks()).isZero();
    assertThat(summary.documents()).isEqualTo(2);
    GraphDocument first = store.replaced.get(0).get(0);
    // the reversed WORKS_AT, the LIKES relation and the Drink node are outside the schema
    assertThat(first.relationships())
        .extracting(GraphEdge::type)
        .containsExactlyInAnyOrder("WORKS_AT", "RAISED");
    assertThat(first.nodes())
        .extracting(GraphNode::type)
        .doesNotContain("Drink")
        .contains("Person", "Company", "Issue");
  }

  @Test
  void aChunkTheModelFailsOnIsSkippedAndCounted() {
    var store = new FakeStore();
    GraphTransformer flaky =
        source -> {
          if (source.text().startsWith("Handbook")) {
            throw new IllegalArgumentException("not json");
          }
          return GraphDocument.from(Set.of(GraphNode.from("Acme", "Company")), Set.of(), source);
        };

    GraphIngestion.Summary summary = ingestion(store, null).ingest(flaky);

    assertThat(summary.failedChunks()).isEqualTo(1);
    assertThat(store.replaced).hasSize(1);
    assertThat(store.replaced.get(0)).hasSize(1);
  }

  @Test
  void whenEveryChunkFailsNothingIsReplaced() {
    var store = new FakeStore();
    GraphTransformer broken =
        source -> {
          throw new IllegalStateException("model down");
        };

    assertThatThrownBy(() -> ingestion(store, null).ingest(broken))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("left as it was");
    assertThat(store.replaced).isEmpty();
  }

  @Test
  void restrictToSchemaKeepsAnAllowedNodeThatHasNoRelation() {
    var source = Document.from("x");
    var lonely = GraphNode.from("Premium Plan", "Product");
    var read = GraphDocument.from(Set.of(lonely, GraphNode.from("x", "Node")), Set.of(), source);

    GraphDocument kept = GraphIngestion.restrictToSchema(read);

    assertThat(kept.nodes()).containsExactly(lonely);
  }
}
