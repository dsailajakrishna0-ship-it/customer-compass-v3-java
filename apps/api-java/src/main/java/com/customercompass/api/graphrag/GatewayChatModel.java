package com.customercompass.api.graphrag;

import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.llm.gateway.ModelGateway;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
import java.util.ArrayList;
import java.util.List;

/**
 * LangChain4j's {@link ChatModel} on top of our {@link ModelGateway}. {@code LLMGraphTransformer}
 * asks a {@code ChatModel} for JSON in plain text; this adapter hands that question to the gateway,
 * so graph extraction gets the same fallback chain, cooldowns and model-call limit (ADR 0056) as
 * every other model call, and the same OpenRouter key. About thirty lines are ours; the extraction
 * prompt and the parsing are the framework's.
 */
public final class GatewayChatModel implements ChatModel {

  private final ModelGateway gateway;
  private final String model;

  /**
   * @param model the model to ask first; null or blank means the gateway's default chain
   */
  public GatewayChatModel(ModelGateway gateway, String model) {
    this.gateway = gateway;
    this.model = model == null || model.isBlank() ? null : model;
  }

  @Override
  public ChatResponse doChat(ChatRequest request) {
    var system = new StringBuilder();
    var messages = new ArrayList<ChatMessage>();
    for (dev.langchain4j.data.message.ChatMessage message : request.messages()) {
      if (message instanceof SystemMessage s) {
        system.append(system.isEmpty() ? "" : "\n\n").append(s.text());
      } else if (message instanceof UserMessage u) {
        messages.add(new ChatMessage("user", u.singleText()));
      } else if (message instanceof AiMessage a) {
        messages.add(new ChatMessage("assistant", a.text() == null ? "" : a.text()));
      }
    }
    List<ChatMessage> sent = messages.isEmpty() ? List.of(new ChatMessage("user", "")) : messages;
    GenerationResult result = gateway.generate(system.toString(), sent, model);
    return ChatResponse.builder()
        .aiMessage(AiMessage.from(result.content() == null ? "" : result.content()))
        .modelName(result.model())
        .tokenUsage(
            new TokenUsage(
                result.tokensIn() == null ? 0 : result.tokensIn(),
                result.tokensOut() == null ? 0 : result.tokensOut()))
        .build();
  }
}
