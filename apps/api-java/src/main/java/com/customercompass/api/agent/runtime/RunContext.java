package com.customercompass.api.agent.runtime;

import com.customercompass.api.agent.agents.LlmCall;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.observability.Tracing;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Process-local helpers for one run: the model call, the limits, the step budget, the trace and the
 * record of model calls. It is not part of the state, because none of it can be saved. A run
 * stopped by a limit still reports every step it took, because the trace lives here.
 */
public final class RunContext {
  public final LlmCall llm;
  public final AgentProperties limits;
  public final RunBudget budget;
  public final Trace trace = new Trace();

  /** The tracing context of the run (null with tracing off), so its steps nest on any thread. */
  public final Object tracing = Tracing.current();

  public final List<Map<String, Object>> llmCalls = new ArrayList<>();
  public volatile boolean cancelled;

  public RunContext(LlmCall llm, AgentProperties limits, RunBudget budget) {
    this.llm = llm;
    this.limits = limits;
    this.budget = budget;
  }

  public <T> T within(Supplier<T> work) {
    return Tracing.within(tracing, work);
  }

  /** Counts a step; a run that timed out in the meantime stops at its next step. */
  public void spend() {
    if (cancelled) {
      throw new BudgetExceededException("run cancelled after its time limit");
    }
    budget.spend();
  }

  public void noteCall(String agent, GenerationResult result) {
    var call = new LinkedHashMap<String, Object>();
    call.put("agent", agent);
    call.put("model", result.model());
    call.put("latencyMs", result.latencyMs());
    call.put("fallbackUsed", result.fallbackUsed());
    llmCalls.add(call);
  }
}
