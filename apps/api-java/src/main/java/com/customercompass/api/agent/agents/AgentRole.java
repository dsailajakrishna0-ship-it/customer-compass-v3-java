package com.customercompass.api.agent.agents;

/**
 * Which agent is asking. It travels with every model call so logs, traces and test fakes can tell
 * the agents apart.
 */
public enum AgentRole {
  ANALYST("analyst"),
  REVIEWER("reviewer"),
  TASK_DRAFTER("task_drafter"),
  /** The supervisor of the specialist team (the E3 extension). */
  SUPERVISOR("supervisor"),
  /** Answers a plain question from the evidence (the E3.2 extension). */
  ANSWERER("answerer"),
  /** Answers a question from numbered sources, chunks and graph relations (the E7 extension). */
  RESPONDER("responder"),
  /** Reads one retrieved picture again, with the question in front of it (the E8 extension). */
  VISION("vision");

  private final String wireName;

  AgentRole(String wireName) {
    this.wireName = wireName;
  }

  /** The name used in traces and in the API (analyst, reviewer, task_drafter). */
  public String wireName() {
    return wireName;
  }
}
