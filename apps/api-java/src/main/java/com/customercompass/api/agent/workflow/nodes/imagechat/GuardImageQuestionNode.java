package com.customercompass.api.agent.workflow.nodes.imagechat;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.guard.ChatGuard;
import com.customercompass.api.guard.PromptGuard;
import com.customercompass.api.llm.ChatMessage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code guard}: guard the question first; from here on a model sees only the cleaned
 * text (the vision model included). Retrieval still uses the original text (redacting it would hurt
 * the embedding).
 */
@PlainNode
@Component
public class GuardImageQuestionNode implements GraphNode {

  private final ChatGuard guard;

  public GuardImageQuestionNode(ChatGuard guard) {
    this.guard = guard;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    String question = state.<String>value("question").orElseThrow();
    List<ChatMessage> messages =
        StateData.asMessages(state.<List<Map<String, Object>>>value("messages").orElseThrow());
    PromptGuard.Finding finding = guard.question(question);
    var cleaned = new ArrayList<>(messages.subList(0, messages.size() - 1));
    cleaned.add(new ChatMessage("user", finding.neutralizedText()));
    var out = new LinkedHashMap<String, Object>();
    out.put("question_finding", StateData.asMap(finding));
    out.put("messages", StateData.messagesAsData(cleaned));
    out.put("found", List.of());
    out.put("image_found", List.of());
    out.put("images", Map.of("status", "skipped"));
    out.put("readings", List.of());
    out.put("look", Map.of("status", "skipped"));
    return out;
  }
}
