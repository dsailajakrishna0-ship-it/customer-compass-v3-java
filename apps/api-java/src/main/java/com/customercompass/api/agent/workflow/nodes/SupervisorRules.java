package com.customercompass.api.agent.workflow.nodes;

import com.customercompass.api.agent.AgentIntent;
import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.FlowState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The rules of the supervisor team, all of them code: which specialists may run now, what a
 * supervisor's search words may look like, and how the run counts its specialists. The supervisor
 * agent only proposes; these rules decide (ADR 0020). No model is called here.
 */
public final class SupervisorRules {

  public static final String FINISH = "FINISH";
  public static final List<String> SPECIALISTS =
      List.of("crm_facts", "researcher", "analyst", "reviewer", "drafter", "answerer");
  public static final int MAX_RESEARCH = 2;
  public static final int MAX_QUERY_CHARS = 200;

  private SupervisorRules() {}

  /**
   * The specialists that may run now, the pipeline's next step first. Preconditions are code: the
   * analyst needs evidence, the reviewer a recommendation, the drafter a reviewed recommendation
   * that was approved or is out of revisions; FINISH needs the note (or no customer).
   */
  @SuppressWarnings("unchecked")
  public static List<String> allowed(FlowState state, AgentProperties limits) {
    var allowed = new ArrayList<String>();
    boolean companyKnown = state.value("company").isPresent();
    if (ran(state, "crm_facts") == 0) {
      allowed.add("crm_facts");
      return allowed; // nothing else is possible before the customer is known
    }
    if (isAnswerMode(state)) {
      return allowedForQuestion(state);
    }
    if (!companyKnown) {
      allowed.add(FINISH); // no customer found: stop
      return allowed;
    }
    boolean hasRecommendation = state.value("recommendation").isPresent();
    boolean reviewed = state.value("review").isPresent() && reviewCurrent(state);
    boolean approved =
        reviewed
            && "approve"
                .equals(state.<Map<String, Object>>value("review").orElseThrow().get("verdict"));
    int revisions = intOf(state, "revisions", 0);
    boolean canRevise = revisions < limits.maxRevisions();
    boolean noteWritten = state.value("task_note").isPresent();
    if (noteWritten) {
      allowed.add(FINISH);
      return allowed;
    }
    boolean research = ran(state, "researcher") < MAX_RESEARCH;
    if (!hasRecommendation) {
      allowed.add("analyst");
      if (research) {
        allowed.add("researcher");
      }
    } else if (!reviewed) {
      allowed.add("reviewer");
    } else if (approved || !canRevise) {
      allowed.add("drafter");
    } else {
      allowed.add("analyst"); // sent back by the reviewer: another try, with its reasons
      if (research) {
        allowed.add("researcher");
      }
    }
    return allowed;
  }

  /**
   * A plain question: the researcher first (the CRM facts are in the evidence when a customer was
   * named), then the answerer; the supervisor may send the researcher out once more with its own
   * search words before the answer is written.
   */
  private static List<String> allowedForQuestion(FlowState state) {
    var allowed = new ArrayList<String>();
    if (state.value("answer").isPresent()) {
      allowed.add(FINISH);
    } else if (ran(state, "researcher") == 0) {
      allowed.add("researcher");
    } else {
      allowed.add("answerer");
      if (ran(state, "researcher") < MAX_RESEARCH) {
        allowed.add("researcher");
      }
    }
    return allowed;
  }

  /** The supervisor's own search words: text only, trimmed, bounded; anything else is ignored. */
  public static String cleanQuery(String query) {
    if (query == null) {
      return null;
    }
    String q = query.strip().replaceAll("\\s+", " ");
    if (q.isEmpty()) {
      return null;
    }
    return q.length() <= MAX_QUERY_CHARS ? q : q.substring(0, MAX_QUERY_CHARS);
  }

  public static String modeOf(String message) {
    return AgentIntent.needsAgent(message) ? "task" : "answer";
  }

  public static boolean isAnswerMode(FlowState state) {
    return "answer".equals(state.<String>value("mode").orElse("task"));
  }

  /** True when the stored review is of the current recommendation (not an earlier one). */
  public static boolean reviewCurrent(FlowState state) {
    return intOf(state, "review_version", -1) == intOf(state, "rec_version", 0);
  }

  /** A number from the state as an int (compared by value, never by object identity). */
  public static int intOf(FlowState state, String key, int fallback) {
    return state
        .value(key)
        .filter(Number.class::isInstance)
        .map(v -> ((Number) v).intValue())
        .orElse(fallback);
  }

  @SuppressWarnings("unchecked")
  public static int ran(FlowState state, String specialist) {
    var ran = state.<Map<String, Object>>value("ran").orElse(Map.of());
    return ran.get(specialist) instanceof Number n ? n.intValue() : 0;
  }

  @SuppressWarnings("unchecked")
  public static Map<String, Object> counted(FlowState state, String specialist) {
    var ran = new LinkedHashMap<>(state.<Map<String, Object>>value("ran").orElse(Map.of()));
    ran.put(specialist, ran(state, specialist) + 1);
    return ran;
  }

  /** The state with an update applied on top, as a new map (the state itself is not changed). */
  public static Map<String, Object> merge(FlowState state, Map<String, Object> update) {
    var data = new LinkedHashMap<>(state.data());
    data.putAll(update);
    return data;
  }
}
