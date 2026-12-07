package com.customercompass.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.customercompass.api.agent.workflow.runs.ImageChatRun;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.llm.gateway.ModelGateway;
import com.customercompass.api.multimodal.MultimodalProperties;
import com.customercompass.api.multimodal.VisionGateway;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import com.customercompass.api.web.ApiException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

/** POST /chat/images: off by default (409), the response shape, and a model failure as a 503. */
class ImageChatControllerTests {

  private static final String BODY =
      "{\"messages\":[{\"role\":\"user\",\"content\":\"Which quarter had the most renewals?\"}]}";

  private static ImageChatController controller(ImageChatRun run, String mode) {
    return new ImageChatController(
        run,
        mock(ModelGateway.class),
        mock(VisionGateway.class),
        new MultimodalProperties(mode, "", "", 5_000_000, 5, 2, "on", 2),
        JsonMapper.builder().build());
  }

  private static RetrievedChunk chunk() {
    return new RetrievedChunk(
        "id",
        7,
        "Acme call notes",
        "sample-data/documents/acme.md",
        "md",
        "Acme",
        0,
        "Text.",
        0.9,
        null,
        null);
  }

  private static RetrievedChunk picture(Integer page) {
    return new RetrievedChunk(
        "p",
        8,
        "Invoice GV-5530",
        "sample-data/images/inv.pdf",
        "image",
        "Golden Valley",
        0,
        "x".repeat(500),
        0.7,
        page,
        null);
  }

  @Test
  void whileMultimodalRagIsOffTheRouteAnswers409AndNothingRuns() {
    var run = mock(ImageChatRun.class);

    assertThatThrownBy(() -> controller(run, "off").chat(BODY, "application/json"))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(e.getMessage()).isEqualTo(ImageChatController.OFF_MESSAGE);
            });
    verifyNoInteractions(run);
  }

  @Test
  void theResponseIsTheRagBodyPlusAnImagesObjectNumberedAfterTheChunks() {
    var result = new GenerationResult("Q3 [2]", "m:free", 30, 9, 5, 0.0, false, null, List.of());
    var run = mock(ImageChatRun.class);
    when(run.run(any(), any()))
        .thenReturn(
            new ImageChatRun.Answer(
                "Q3 [2]",
                result,
                Map.of("flagged", false),
                List.of(chunk()),
                List.of(picture(1)),
                Map.of("status", "ok"),
                Map.of("status", "ok", "images", 1),
                Set.of("sample-data/images/inv.pdf#1")));

    Map<String, Object> body = controller(run, "on").chat(BODY, "application/json");

    assertThat(body.keySet())
        .containsExactly("message", "citations", "images", "usage", "guardrail");
    @SuppressWarnings("unchecked")
    var images = (Map<String, Object>) body.get("images");
    assertThat(images.keySet()).containsExactly("search", "look", "sources");
    @SuppressWarnings("unchecked")
    var sources = (List<Map<String, Object>>) images.get("sources");
    assertThat(sources).hasSize(1);
    assertThat(sources.get(0).keySet())
        .containsExactly(
            "page",
            "number",
            "title",
            "sourcePath",
            "companyName",
            "similarity",
            "caption",
            "readFromPicture");
    assertThat(sources.get(0)).containsEntry("number", 2).containsEntry("page", 1);
    assertThat(sources.get(0)).containsEntry("readFromPicture", true);
    assertThat((String) sources.get(0).get("caption")).hasSize(300);
    assertThat((List<?>) body.get("citations")).hasSize(1);
  }

  @Test
  void aPictureWithoutAPageHasNoPageKeyAndIsNotMarkedRead() {
    var run = mock(ImageChatRun.class);
    when(run.run(any(), any()))
        .thenReturn(
            new ImageChatRun.Answer(
                "nothing",
                null,
                Map.of("flagged", false),
                List.of(),
                List.of(picture(null)),
                Map.of("status", "ok"),
                Map.of("status", "skipped"),
                Set.of()));

    Map<String, Object> body = controller(run, "on").chat(BODY, "application/json");

    assertThat(body.keySet()).containsExactly("message", "citations", "images", "guardrail");
    @SuppressWarnings("unchecked")
    var sources =
        (List<Map<String, Object>>) ((Map<String, Object>) body.get("images")).get("sources");
    assertThat(sources.get(0)).doesNotContainKey("page").containsEntry("readFromPicture", false);
  }

  @Test
  void aModelFailureIsA503WithItsOwnMessage() {
    var run = mock(ImageChatRun.class);
    when(run.run(any(), any())).thenThrow(new LlmUnavailableException("No model is configured."));

    assertThatThrownBy(() -> controller(run, "on").chat(BODY, "application/json"))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(e.getMessage()).isEqualTo("No model is configured.");
            });
  }

  @Test
  void anUnexpectedFailureIsAGeneric503ThatCarriesNoInternalText() {
    var run = mock(ImageChatRun.class);
    when(run.run(any(), any())).thenThrow(new IllegalStateException("jdbc:postgresql://secret"));

    assertThatThrownBy(() -> controller(run, "on").chat(BODY, "application/json"))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(e.getMessage()).doesNotContain("secret");
            });
  }
}
