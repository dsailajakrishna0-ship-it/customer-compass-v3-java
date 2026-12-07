package com.customercompass.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.customercompass.api.agent.workflow.runs.GraphChatRun;
import com.customercompass.api.graphrag.GraphFact;
import com.customercompass.api.graphrag.GraphRagProperties;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.llm.gateway.ModelGateway;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import com.customercompass.api.web.ApiException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

/** POST /chat/graph: off by default (409), the response shape, and a model failure as a 503. */
class GraphChatControllerTests {

  private static final String BODY =
      "{\"messages\":[{\"role\":\"user\",\"content\":\"Who raised the export problem?\"}]}";

  private static GraphRagProperties settings(String mode) {
    return new GraphRagProperties(mode, "bolt://x", "neo4j", "p", 1, 20, "", 1);
  }

  private static GraphChatController controller(GraphChatRun run, String mode) {
    return new GraphChatController(
        run, mock(ModelGateway.class), settings(mode), JsonMapper.builder().build());
  }

  private static RetrievedChunk chunk() {
    return new RetrievedChunk(
        "id",
        7,
        "Acme call notes",
        "sample-data/documents/acme-call.md",
        "md",
        "Acme Fabrication",
        0,
        "Maya raised the export issue.",
        0.9,
        null,
        null);
  }

  @Test
  void whileGraphRagIsOffTheRouteAnswers409AndNothingRuns() {
    var run = mock(GraphChatRun.class);

    assertThatThrownBy(() -> controller(run, "off").chat(BODY, "application/json"))
        .isInstanceOfSatisfying(
            ApiException.class,
            e -> {
              assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(e.getMessage()).isEqualTo(GraphChatController.OFF_MESSAGE);
            });
    verifyNoInteractions(run);
  }

  @Test
  void theResponseIsTheRagBodyPlusAGraphObjectWithRelationsNumberedAfterTheChunks() {
    var result = new GenerationResult("Maya [2]", "m:free", 30, 9, 5, 0.0, false, null, List.of());
    var fact =
        new GraphFact("Maya Chen", "Person", "RAISED", "Slow export", "Issue", List.of("a.md#0"));
    var run = mock(GraphChatRun.class);
    when(run.run(any(), any()))
        .thenReturn(
            new GraphChatRun.Answer(
                "Maya [2]",
                result,
                Map.of("flagged", false),
                List.of(chunk()),
                List.of(fact),
                Map.of("status", "ok", "hops", 1)));

    Map<String, Object> body = controller(run, "on").chat(BODY, "application/json");

    assertThat(body.keySet())
        .containsExactly("message", "citations", "graph", "usage", "guardrail");
    @SuppressWarnings("unchecked")
    var graph = (Map<String, Object>) body.get("graph");
    assertThat(graph).containsEntry("status", "ok").containsEntry("hops", 1);
    @SuppressWarnings("unchecked")
    var facts = (List<Map<String, Object>>) graph.get("facts");
    assertThat(facts).hasSize(1);
    assertThat(facts.get(0).keySet())
        .containsExactly(
            "number", "subject", "subjectType", "relation", "object", "objectType", "sources");
    assertThat(facts.get(0)).containsEntry("number", 2).containsEntry("subjectType", "Person");
    assertThat((List<?>) body.get("citations")).hasSize(1);
  }

  @Test
  void aSkippedGraphStillCarriesAnEmptyFactsList() {
    var run = mock(GraphChatRun.class);
    when(run.run(any(), any()))
        .thenReturn(
            new GraphChatRun.Answer(
                "nothing",
                null,
                Map.of("flagged", false),
                List.of(),
                List.of(),
                Map.of("status", "skipped")));

    Map<String, Object> body = controller(run, "on").chat(BODY, "application/json");

    assertThat(body.keySet()).containsExactly("message", "citations", "graph", "guardrail");
    @SuppressWarnings("unchecked")
    var graph = (Map<String, Object>) body.get("graph");
    assertThat(graph).containsEntry("status", "skipped").containsEntry("facts", List.of());
  }

  @Test
  void aModelFailureIsA503WithItsOwnMessage() {
    var run = mock(GraphChatRun.class);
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
  void theResponderPromptIsTheRagRoutesGroundedPromptWordForWord() {
    assertThat(com.customercompass.api.agent.agents.ResponderAgent.SYSTEM_PROMPT)
        .isEqualTo(RagChatController.GROUNDED_SYSTEM_PROMPT);
  }
}
