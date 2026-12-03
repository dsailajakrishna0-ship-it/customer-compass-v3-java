package com.customercompass.api.agent.runtime;

import java.util.Map;
import org.bsc.langgraph4j.state.AgentState;

/**
 * The state of one run: plain data (maps, lists, strings) under string keys. Everything that cannot
 * be saved (the model call, the limits, the trace) lives in {@link RunContext} instead, so the
 * state can be written to a Postgres checkpoint. Only the data map is saved, never this class, so
 * moving or renaming it does not break a paused run.
 */
public class FlowState extends AgentState {
  public FlowState(Map<String, Object> data) {
    super(data);
  }
}
