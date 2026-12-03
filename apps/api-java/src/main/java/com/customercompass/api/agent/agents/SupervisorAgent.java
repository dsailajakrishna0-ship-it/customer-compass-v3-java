package com.customercompass.api.agent.agents;

import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * The Supervisor agent (the E3 extension): one role, one model call, one parser. Each turn it is
 * told the state of the work and which choices are allowed, and it proposes which specialist works
 * next. It only proposes: the rules that decide what is allowed, and what happens to a proposal
 * that is not, are code in the supervisor graph's nodes.
 */
public final class SupervisorAgent {

  public static final String SYSTEM_PROMPT =
      """
      You are the Supervisor of a team of specialists that prepare an account follow-up for a CRM user.
      Specialists:
      - crm_facts: identifies the customer and loads CRM facts, open deals and recent interactions.
      - researcher: searches the knowledge bases (customer documents and other handbooks) for
        background relevant to the request.
      - analyst: proposes a next action, citing the evidence.
      - reviewer: checks the analyst's proposal against the evidence.
      - drafter: writes the follow-up task note for the user to confirm.
      - answerer: answers a plain question from the evidence (used instead of the analyst, reviewer
        and drafter when the request is a question, not a follow-up).
      - FINISH: stop (only once the note or the answer is written, or no customer was found).

      Each turn you are told the state of the work and which choices are allowed now. Choose ONE from
      the allowed list. Use the researcher when more background would help the analyst; skip it when
      the CRM facts already answer the request. When you choose the researcher you may add a
      "query": the exact words to search for (a few words, at most 200 characters); leave it out to
      search with the request itself.
      Reply with JSON only, no other text:
      {"next": "<name>", "reason": "<one short sentence>", "query": "<optional>"}""";

  /** What the model proposed ({@code next} is null when the reply was unreadable) and why. */
  public record Proposal(String next, String reason, String query) {}

  /** The parsed proposal and the model call it came from. */
  public record Reply(Proposal proposal, GenerationResult result) {}

  private SupervisorAgent() {}

  /** The one model call of this agent. */
  public static Reply run(LlmCall llm, String request, String stateSummary, List<String> allowed) {
    String prompt =
        "Request: "
            + request
            + "\n\nState of the work:\n"
            + stateSummary
            + "\n\nAllowed now: "
            + String.join(", ", allowed);
    GenerationResult result =
        llm.call(AgentRole.SUPERVISOR, SYSTEM_PROMPT, List.of(new ChatMessage("user", prompt)));
    return new Reply(parse(result.content()), result);
  }

  /** Never throws: an unreadable reply becomes a proposal with no choice. */
  public static Proposal parse(String reply) {
    JsonNode json = AgentReplies.parseJsonObject(reply);
    if (json == null || !json.has("next") || !json.get("next").isTextual()) {
      return new Proposal(null, "", null);
    }
    String reason =
        json.has("reason") && json.get("reason").isTextual() ? json.get("reason").asText() : "";
    String query =
        json.has("query") && json.get("query").isTextual() ? json.get("query").asText() : null;
    return new Proposal(json.get("next").asText().strip(), reason, query);
  }
}
