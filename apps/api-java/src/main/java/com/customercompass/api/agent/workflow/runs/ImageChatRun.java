package com.customercompass.api.agent.workflow.runs;

import com.customercompass.api.agent.agents.LlmCall;
import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunBudget;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.runtime.RunResponses;
import com.customercompass.api.agent.workflow.graphs.ImageChatGraph;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.observability.Tracing;
import com.customercompass.api.rag.EmbeddingsUnavailableException;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.springframework.stereotype.Service;

/**
 * Entry point of the Multimodal RAG chat run (the Python edition's {@code image_chat_run}): tracing
 * and the request's starting state around {@link ImageChatGraph}. A run never writes anything. A
 * model or embeddings failure of the answer step is thrown as it is, so the caller can say what to
 * fix; the image side (search and look) fails open inside the graph.
 */
@Service
public class ImageChatRun {

  /**
   * What the run produced: the answer, the chunks and pictures it was given, and what the image
   * search and the look step did. {@code result} is null when nothing was found (no answer call was
   * made). {@code readKeys} names the pictures a vision model read again ({@code path#page}).
   */
  public record Answer(
      String message,
      GenerationResult result,
      Map<String, Object> guardrail,
      List<RetrievedChunk> chunks,
      List<RetrievedChunk> pictures,
      Map<String, Object> images,
      Map<String, Object> look,
      Set<String> readKeys) {}

  private final ImageChatGraph graph;
  private final AgentProperties limits;
  private final Clock clock;

  public ImageChatRun(ImageChatGraph graph, AgentProperties limits, Clock clock) {
    this.graph = graph;
    this.limits = limits;
    this.clock = clock;
  }

  /**
   * One request through the graph. {@code messages} is the conversation ending in the question;
   * {@code llm} routes the vision role to the vision models and the others to the text gateway.
   */
  public Answer run(List<ChatMessage> messages, LlmCall llm) {
    String question = messages.get(messages.size() - 1).content();
    // the answer call's result is kept here, outside the state (it is process-local data)
    var lastAnswer = new AtomicReference<GenerationResult>();
    LlmCall recording =
        (role, system, history) -> {
          GenerationResult result = llm.call(role, system, history);
          if (role != com.customercompass.api.agent.agents.AgentRole.VISION) {
            lastAnswer.set(result);
          }
          return result;
        };
    var ctx = new RunContext(recording, limits, new RunBudget(limits, clock));
    try (var span = Tracing.span("image_chat.run", "chain")) {
      try {
        CompiledGraph<FlowState> compiled = graph.build(ctx);
        FlowState state =
            ctx.within(
                () ->
                    compiled
                        .invoke(
                            Map.<String, Object>of(
                                "question",
                                question,
                                "messages",
                                StateData.messagesAsData(messages)))
                        .orElseThrow());
        var images = state.<Map<String, Object>>value("images").orElse(Map.of("status", "skipped"));
        var look = state.<Map<String, Object>>value("look").orElse(Map.of("status", "skipped"));
        List<RetrievedChunk> pictures =
            state.<List<Map<String, Object>>>value("image_found").orElse(List.of()).stream()
                .map(StateData::asChunk)
                .toList();
        Set<String> read = new HashSet<>();
        for (Map<String, Object> reading :
            state.<List<Map<String, Object>>>value("readings").orElse(List.of())) {
          read.add(reading.get("sourcePath") + "#" + reading.get("page"));
        }
        span.set(
            Tracing.attrs(
                "image.search_status", images.get("status"),
                "image.look_status", look.get("status"),
                "image.sources", pictures.size(),
                "image.model_calls", ctx.llmCalls.size()));
        return new Answer(
            state.<String>value("message").orElseThrow(),
            lastAnswer.get(),
            state.<Map<String, Object>>value("guardrail").orElseThrow(),
            state.<List<Map<String, Object>>>value("found").orElse(List.of()).stream()
                .map(StateData::asChunk)
                .toList(),
            pictures,
            images,
            look,
            read);
      } catch (GraphStateException e) {
        throw new IllegalStateException("The image chat could not be built.", e);
      }
    } catch (RuntimeException e) {
      // surface a model or embeddings problem as it is, whatever the graph runtime wrapped it in
      LlmUnavailableException llmError = RunResponses.find(e, LlmUnavailableException.class);
      if (llmError != null) {
        throw llmError;
      }
      EmbeddingsUnavailableException embeddingsError =
          RunResponses.find(e, EmbeddingsUnavailableException.class);
      if (embeddingsError != null) {
        throw embeddingsError;
      }
      throw e;
    }
  }
}
