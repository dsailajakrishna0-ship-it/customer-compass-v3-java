package com.customercompass.api.agent.workflow.runs;

import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.workflow.graphs.ApprovalGraph;
import com.customercompass.api.observability.Tracing;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.state.StateSnapshot;
import org.springframework.stereotype.Component;

/**
 * The human-approval run, and the durable pause in front of it: it starts the {@link ApprovalGraph}
 * for a finished account-review run, stops it before {@code human_approval} and saves it in
 * Postgres (so it survives an API restart), and later resumes it with the user's answer when {@code
 * /agent/confirm} arrives. The only node that changes anything is {@code write}, and it runs only
 * when the user said yes.
 *
 * <p>The API has no run id: both routes derive the same id from the company and the proposed note,
 * so nothing new appears in the response (ADR 0012).
 */
@Component
public class ApprovalRun {

  private final ApprovalGraph approvalGraph;
  private volatile CompiledGraph<FlowState> graph;

  public ApprovalRun(ApprovalGraph approvalGraph) {
    this.approvalGraph = approvalGraph;
  }

  /**
   * The id of a run, derived from what the user will confirm. Case and surrounding spaces of the
   * company do not matter, nor do the note's surrounding spaces.
   */
  public static String threadId(String companyName, String note) {
    String key = companyName.strip().toLowerCase(Locale.ROOT) + "|" + note.strip();
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
      return "followup-" + HexFormat.of().formatHex(digest).substring(0, 32);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Runs the gate: the run stops before {@code human_approval} and is saved in Postgres. Nothing is
   * written.
   */
  public void pause(Map<String, Object> finishedRun) {
    @SuppressWarnings("unchecked")
    var company = (Map<String, Object>) finishedRun.get("company");
    String note = (String) finishedRun.get("task_note");
    RunnableConfig config = config(threadId((String) company.get("name"), note));
    graph().invoke(finishedRun, config);
  }

  /**
   * Continues a paused run with the user's answer. Returns what {@code /agent/confirm} should
   * answer, or null when no paused run matches (an API that restarted without a saved run, an
   * edited note, another company), in which case the caller writes directly, as it did before the
   * pause existed.
   */
  public Map<String, Object> resume(String companyName, String note, boolean confirm) {
    try (var span = Tracing.span("agent.resume", "agent", Map.of("confirm", confirm))) {
      try {
        Map<String, Object> result = resumeRun(companyName, note, confirm);
        span.set("paused_run_found", result != null);
        return result;
      } catch (RuntimeException e) {
        span.fail(e);
        throw e;
      }
    }
  }

  private Map<String, Object> resumeRun(String companyName, String note, boolean confirm) {
    RunnableConfig config = config(threadId(companyName, note));
    if (!isPaused(config)) {
      return null;
    }
    try {
      RunnableConfig updated = graph().updateState(config, Map.of("approved", confirm));
      FlowState finished = graph().invoke(GraphInput.resume(), updated).orElseThrow();
      if (!confirm) {
        return declined();
      }
      @SuppressWarnings("unchecked")
      var result = (Map<String, Object>) finished.value("result").orElseThrow();
      return result;
    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("The paused agent run could not be resumed.", e);
    }
  }

  /** Whether a run with this id is saved and waiting at the gate. */
  public boolean isPaused(String companyName, String note) {
    return isPaused(config(threadId(companyName, note)));
  }

  private boolean isPaused(RunnableConfig config) {
    try {
      StateSnapshot<FlowState> snapshot = graph().getState(config);
      return snapshot != null && "human_approval".equals(snapshot.nextNodeId());
    } catch (RuntimeException e) {
      return false; // no saved run under this id
    }
  }

  public static Map<String, Object> declined() {
    var declined = new LinkedHashMap<String, Object>();
    declined.put("status", "declined");
    declined.put("message", "No task was created.");
    return declined;
  }

  private static RunnableConfig config(String threadId) {
    return RunnableConfig.builder().threadId(threadId).build();
  }

  /**
   * The gate graph, built on first use (so the application starts without touching the saver
   * tables).
   */
  private CompiledGraph<FlowState> graph() {
    CompiledGraph<FlowState> local = graph;
    if (local == null) {
      synchronized (this) {
        if (graph == null) {
          graph = approvalGraph.build();
        }
        local = graph;
      }
    }
    return local;
  }
}
