package com.customercompass.api.agent.agents;

import com.customercompass.api.agent.agents.AnalystAgent.Recommendation;
import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * The Reviewer agent: one role, one model call, one parser. It checks the analyst's recommendation
 * against the same evidence. The deterministic grounding check ({@link #unknownCitations}) is here
 * too, because it is the reviewer's rule, but it calls no model.
 */
public final class ReviewerAgent {

  public static final String SYSTEM_PROMPT =
      "You are the Reviewer agent. Check the Analyst's recommendation against the "
          + "evidence. Approve only if the action and rationale are supported by the "
          + "cited evidence and invent no facts. Reply with JSON only: "
          + "{\"verdict\": \"approve\" or \"revise\", \"reasons\": [\"<short reason>\"]}.";

  private static final Pattern EVIDENCE_LABEL = Pattern.compile("^(E\\d+)\\b", Pattern.MULTILINE);

  /** The reviewer's verdict: "approve" or "revise", with its reasons. */
  public record Review(String verdict, List<String> reasons) {
    public boolean approved() {
      return "approve".equals(verdict);
    }
  }

  /** The parsed verdict and the model call it came from. */
  public record Reply(Review review, GenerationResult result) {}

  private ReviewerAgent() {}

  /** The one model call of this agent. */
  public static Reply run(LlmCall llm, String evidenceText, Recommendation recommendation) {
    String cited =
        recommendation.evidence().isEmpty() ? "none" : String.join(", ", recommendation.evidence());
    String prompt =
        "Evidence:\n"
            + evidenceText
            + "\n\nRecommendation:\naction: "
            + recommendation.action()
            + "\nrationale: "
            + recommendation.rationale()
            + "\ncited evidence: "
            + cited;
    GenerationResult result =
        llm.call(AgentRole.REVIEWER, SYSTEM_PROMPT, List.of(new ChatMessage("user", prompt)));
    return new Reply(parse(result.content()), result);
  }

  /** Fails closed: anything unreadable counts as "revise", never "approve". */
  public static Review parse(String reply) {
    JsonNode data = AgentReplies.parseJsonObject(reply);
    if (data != null && data.get("verdict") != null && data.get("verdict").isTextual()) {
      String verdict = data.get("verdict").asText();
      if (verdict.equals("approve") || verdict.equals("revise")) {
        return new Review(verdict, AgentReplies.stringList(data.get("reasons")));
      }
    }
    return new Review("revise", List.of("Reviewer output could not be read."));
  }

  /**
   * The deterministic grounding check (no model): labels the analyst cited that are not in the
   * evidence.
   */
  public static List<String> unknownCitations(Recommendation recommendation, Set<String> labels) {
    return recommendation.evidence().stream().filter(label -> !labels.contains(label)).toList();
  }

  /** The labels (E1, E2, ...) that start a line of the evidence text. */
  public static Set<String> labelsIn(String evidenceText) {
    var labels = new LinkedHashSet<String>();
    Matcher matcher = EVIDENCE_LABEL.matcher(evidenceText);
    while (matcher.find()) {
      labels.add(matcher.group(1));
    }
    return labels;
  }
}
