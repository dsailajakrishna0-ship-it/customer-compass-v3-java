package com.customercompass.api.agent.workflow.runs;

import com.customercompass.api.agent.agents.LlmCall;
import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunBudget;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.runtime.RunResponses;
import com.customercompass.api.agent.workflow.graphs.GraphChatGraph;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.graphrag.GraphFact;
import com.customercompass.api.graphrag.GraphRagProperties;
import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.llm.gateway.LlmUnavailableException;
import com.customercompass.api.observability.Tracing;
import com.customercompass.api.rag.EmbeddingsUnavailableException;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphStateException;
import org.springframework.stereotype.Service;

/**
 * Entry point of the Graph RAG chat run (the Python edition's {@code graph_chat_run}): tracing and
 * the request's starting state around {@link GraphChatGraph}. A run never writes anything. A model
 * or embeddings failure is thrown as it is, so the caller can say what to fix.
 */
@Service
public class GraphChatRun {

  /**
   * What the run produced: the answer, the chunks and relations it was given, and what the graph
   * step did. {@code result} is null when nothing was found (no model call was made).
   */
  public record Answer(
      String message,
      GenerationResult result,
      Map<String, Object> guardrail,
      List<RetrievedChunk> chunks,
      List<GraphFact> facts,
      Map<String, Object> graph) {}

  private final GraphChatGraph graph;
  private final AgentProperties limits;
  private final GraphRagProperties settings;
  private final Clock clock;

  public GraphChatRun(
      GraphChatGraph graph, AgentProperties limits, GraphRagProperties settings, Clock clock) {
    this.graph = graph;
    this.limits = limits;
    this.settings = settings;
    this.clock = clock;
  }

  /**
   * One request through the graph. {@code messages} is the conversation ending in the question;
   * {@code llm} binds the requested model.
   */
  @SuppressWarnings("unchecked")
  public Answer run(List<ChatMessage> messages, LlmCall llm) {
    String question = messages.get(messages.size() - 1).content();
    // the one model call's result is kept here, outside the state (it is process-local data)
    var lastResult = new AtomicReference<GenerationResult>();
    LlmCall recording =
        (role, system, history) -> {
          GenerationResult result = llm.call(role, system, history);
          lastResult.set(result);
          return result;
        };
    var ctx = new RunContext(recording, limits, new RunBudget(limits, clock));
    try (var span =
        Tracing.span("graph_chat.run", "chain", Tracing.attrs("graph.hops", settings.hops()))) {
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
        var graphInfo =
            state.<Map<String, Object>>value("graph").orElse(Map.of("status", "skipped"));
        List<GraphFact> facts =
            state.<List<Map<String, Object>>>value("facts").orElse(List.of()).stream()
                .map(StateData::asFact)
                .toList();
        span.set(
            Tracing.attrs(
                "graph.status", graphInfo.get("status"),
                "graph.facts", facts.size(),
                "graph.model_calls", ctx.llmCalls.size()));
        return new Answer(
            state.<String>value("message").orElseThrow(),
            lastResult.get(),
            state.<Map<String, Object>>value("guardrail").orElseThrow(),
            state.<List<Map<String, Object>>>value("found").orElse(List.of()).stream()
                .map(StateData::asChunk)
                .toList(),
            facts,
            graphInfo);
      } catch (GraphStateException e) {
        throw new IllegalStateException("The graph chat could not be built.", e);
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
