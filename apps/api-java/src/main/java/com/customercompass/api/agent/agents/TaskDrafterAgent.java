package com.customercompass.api.agent.agents;

import com.customercompass.api.agent.agents.AnalystAgent.Recommendation;
import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * The Task Drafter agent: one role, one model call, one parser. It turns the approved
 * recommendation into the follow-up note the user will be asked to confirm. It writes nothing: a
 * task is only created by the separate confirm step.
 */
public final class TaskDrafterAgent {

  public static final String SYSTEM_PROMPT =
      "You are the Task Drafter agent. Turn the approved recommendation into one "
          + "short follow-up task note (max 200 characters) a sales rep can act on. "
          + "Reply with JSON only: {\"task_note\": \"<note>\"}.";

  /** The cleaned note and the model call it came from. */
  public record Reply(String note, GenerationResult result) {}

  private TaskDrafterAgent() {}

  /** The one model call of this agent; an unreadable reply falls back to the action itself. */
  public static Reply run(LlmCall llm, Recommendation recommendation) {
    String prompt =
        "Approved recommendation:\naction: "
            + recommendation.action()
            + "\nrationale: "
            + recommendation.rationale();
    GenerationResult result =
        llm.call(AgentRole.TASK_DRAFTER, SYSTEM_PROMPT, List.of(new ChatMessage("user", prompt)));
    JsonNode data = AgentReplies.parseJsonObject(result.content());
    JsonNode note = data == null ? null : data.get("task_note");
    String text =
        note != null && note.isTextual() && !note.asText().isBlank()
            ? note.asText()
            : recommendation.action();
    return new Reply(cleanTaskNote(text), result);
  }

  public static String cleanTaskNote(String text) {
    return AgentReplies.cut(AgentReplies.collapse(text), AgentReplies.TASK_NOTE_MAX_CHARS);
  }
}
