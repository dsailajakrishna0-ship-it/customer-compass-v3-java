package com.customercompass.api.multimodal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.rag.VectorIndex;
import com.customercompass.api.rag.retrieval.KeywordIndex;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;

/**
 * Image ingestion with fakes for the vision model, the files and both indexes: counts, skipping a
 * bad picture, the metadata a citation needs, embed-before-replace, and "nothing captioned leaves
 * the old index alone".
 */
class ImageIngestionTests {

  private ImageIndex index;
  private VectorIndex vectors;
  private KeywordIndex keywords;
  private VisionGateway vision;
  private ImageFiles files;

  private static ImageSource source(String name, String company, Integer page) {
    return new ImageSource(
        "sample-data/images/" + name, "Title " + name, company, Path.of(name), page);
  }

  private static GenerationResult reply(String text) {
    return new GenerationResult(text, "v:free", 1, 1, 1, 0.0, false, null, List.of());
  }

  @BeforeEach
  void wire() {
    index = mock(ImageIndex.class);
    vectors = mock(VectorIndex.class);
    keywords = mock(KeywordIndex.class);
    vision = mock(VisionGateway.class);
    files = mock(ImageFiles.class);
    when(index.index()).thenReturn(vectors);
    when(index.keywords()).thenReturn(keywords);
    when(vectors.embedAll(anyList()))
        .thenAnswer(
            i -> {
              var out = new ArrayList<float[]>();
              ((List<?>) i.getArgument(0)).forEach(t -> out.add(new float[] {1f}));
              return out;
            });
    when(files.read(any())).thenReturn(new LoadedImage(new byte[] {1}, "image/png"));
  }

  private ImageIngestion ingestion(List<ImageSource> sources) {
    return new ImageIngestion(index, vision, files, () -> sources);
  }

  @Test
  void everyPictureIsCaptionedEmbeddedAndStoredWithTheMetadataACitationNeeds() {
    when(vision.generate(anyString(), anyList())).thenReturn(reply("A bar chart of renewals."));

    var summary =
        ingestion(List.of(source("a.png", "Acme", null), source("b.pdf", null, 2))).ingest();

    assertThat(summary).isEqualTo(new ImageIngestion.Summary(2, 2, 0, 2));
    ArgumentCaptor<List<Document>> stored = ArgumentCaptor.captor();
    verify(vectors, times(2)).addEmbedded(stored.capture(), anyList());
    Document first = stored.getAllValues().get(0).get(0);
    assertThat(first.getText())
        .startsWith("Image: Title a.png (company: Acme)\n")
        .contains("A bar chart of renewals.");
    assertThat(first.getMetadata())
        .containsEntry("source_path", "sample-data/images/a.png")
        .containsEntry("doc_type", "image")
        .containsEntry("company_name", "Acme")
        .containsEntry("company_id", 0)
        .doesNotContainKey("page");
    Document second = stored.getAllValues().get(1).get(0);
    assertThat(second.getText()).startsWith("Image: Title b.pdf [page 2]\n");
    assertThat(second.getMetadata()).containsEntry("page", 2).doesNotContainKey("company_name");
    verify(keywords, times(2)).add(anyList());
  }

  @Test
  void theCaptionRequestSendsThePictureWithTheCaptionPrompt() {
    when(vision.generate(anyString(), anyList())).thenReturn(reply("x"));

    ingestion(List.of(source("a.png", null, null))).ingest();

    ArgumentCaptor<List<ChatMessage>> messages = ArgumentCaptor.captor();
    verify(vision)
        .generate(
            org.mockito.ArgumentMatchers.eq(ImageIngestion.CAPTION_PROMPT), messages.capture());
    assertThat(messages.getValue().get(0).images()).hasSize(1);
    assertThat(messages.getValue().get(0).content()).isEqualTo(ImageIngestion.CAPTION_REQUEST);
  }

  @Test
  void aPictureTheModelCannotCaptionOrTheLayerRefusesIsSkippedAndCounted() {
    var good = source("good.png", null, null);
    var bad = source("bad.png", null, null);
    var refused = source("refused.png", null, null);
    when(files.read(refused)).thenThrow(new ImageRejectedException("too big"));
    when(vision.generate(anyString(), anyList()))
        .thenThrow(new LlmUnavailableException("down")) // bad.png (second in the list)
        .thenReturn(reply("fine"));

    var summary = ingestion(List.of(bad, refused, good)).ingest();

    assertThat(summary).isEqualTo(new ImageIngestion.Summary(3, 1, 2, 1));
  }

  @Test
  void whenNothingCouldBeCaptionedItThrowsAndTheOldIndexIsNotTouched() {
    when(vision.generate(anyString(), anyList())).thenThrow(new LlmUnavailableException("down"));

    assertThatThrownBy(() -> ingestion(List.of(source("a.png", null, null))).ingest())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("left as it was");
    verify(vectors, never()).recreate();
    verify(vectors, never()).addEmbedded(anyList(), anyList());
  }

  @Test
  void everythingIsEmbeddedBeforeTheCollectionIsReplacedSoAnEmbeddingFailureKeepsTheOldIndex() {
    when(vision.generate(anyString(), anyList())).thenReturn(reply("caption"));
    when(vectors.embedAll(anyList())).thenThrow(new IllegalStateException("embeddings down"));

    assertThatThrownBy(() -> ingestion(List.of(source("a.png", null, null))).ingest())
        .isInstanceOf(IllegalStateException.class);
    verify(vectors, never()).recreate();
  }

  @Test
  void theCollectionIsReplacedNotAppendedToSoRunningTwiceDoesNotDuplicate() {
    when(vision.generate(anyString(), anyList())).thenReturn(reply("caption"));
    var run = ingestion(List.of(source("a.png", null, null)));

    run.ingest();
    run.ingest();

    var order = inOrder(vectors);
    order.verify(vectors).embedAll(anyList());
    order.verify(vectors).recreate();
    order.verify(vectors).addEmbedded(anyList(), anyList());
    order.verify(vectors).embedAll(anyList());
    order.verify(vectors).recreate();
    order.verify(vectors).addEmbedded(anyList(), anyList());
  }

  @Test
  void noPicturesAtAllIsAnEmptySummaryNotAnError() {
    var summary = ingestion(List.of()).ingest();

    assertThat(summary).isEqualTo(new ImageIngestion.Summary(0, 0, 0, 0));
  }
}
