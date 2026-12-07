package com.customercompass.api.graphrag;

import static org.assertj.core.api.Assertions.assertThat;

import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.Completion;
import com.customercompass.api.llm.LlmProperties;
import com.customercompass.api.llm.catalog.ModelCatalog;
import com.customercompass.api.llm.catalog.ModelCatalog.Model;
import com.customercompass.api.llm.catalog.ModelCatalog.OpenRouter;
import com.customercompass.api.llm.gateway.ModelClient;
import com.customercompass.api.llm.gateway.ModelGateway;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The LangChain4j {@code ChatModel} adapter: what it hands the gateway, and what it returns. */
class GatewayChatModelTests {

  static class Recording implements ModelClient {
    final List<String> models = new ArrayList<>();
    final List<String> systems = new ArrayList<>();
    final List<List<ChatMessage>> conversations = new ArrayList<>();

    @Override
    public Completion complete(String model, String system, List<ChatMessage> messages) {
      models.add(model);
      systems.add(system);
      conversations.add(messages);
      return new Completion("[]", 12, 3);
    }
  }

  private static ModelGateway gateway(ModelClient client) {
    var props = new LlmProperties("k", "default:free", 60, 0, 1, 30, "", 16, 30);
    var catalog =
        new ModelCatalog(
            new OpenRouter("default:free", List.of(), List.of(new Model("default:free", "d"))));
    return new ModelGateway(props, catalog, client, ms -> {}, Clock.systemUTC());
  }

  @Test
  void theSystemMessageBecomesTheSystemPromptAndTheUserMessageTheQuestion() {
    var client = new Recording();
    var model = new GatewayChatModel(gateway(client), null);

    var response = model.chat(List.of(SystemMessage.from("be exact"), UserMessage.from("Acme?")));

    assertThat(client.systems).containsExactly("be exact");
    assertThat(client.conversations.get(0)).containsExactly(new ChatMessage("user", "Acme?"));
    assertThat(response.aiMessage().text()).isEqualTo("[]");
    assertThat(response.tokenUsage().inputTokenCount()).isEqualTo(12);
    assertThat(response.tokenUsage().outputTokenCount()).isEqualTo(3);
  }

  @Test
  void anAssistantTurnIsKeptAndTheConfiguredModelIsAskedFirst() {
    var client = new Recording();
    var model = new GatewayChatModel(gateway(client), "big:free");

    model.chat(List.of(UserMessage.from("a"), AiMessage.from("b"), UserMessage.from("c")));

    assertThat(client.models.get(0)).isEqualTo("big:free");
    assertThat(client.conversations.get(0))
        .extracting(ChatMessage::role)
        .containsExactly("user", "assistant", "user");
  }

  @Test
  void aBlankModelMeansTheGatewaysDefaultChain() {
    var client = new Recording();
    new GatewayChatModel(gateway(client), "  ").chat(List.of(UserMessage.from("a")));

    assertThat(client.models.get(0)).isEqualTo("default:free");
  }
}
