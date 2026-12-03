package com.customercompass.api.agent.workflow.nodes;

import com.customercompass.api.agent.agents.AnalystAgent.Recommendation;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Conversions between the agents' records and the plain data the run's state holds. */
public final class StateData {

  private StateData() {}

  public static Map<String, Object> asMap(Recommendation recommendation) {
    var map = new LinkedHashMap<String, Object>();
    map.put("action", recommendation.action());
    map.put("rationale", recommendation.rationale());
    map.put("evidence", recommendation.evidence());
    map.put("structured", recommendation.structured());
    return map;
  }

  @SuppressWarnings("unchecked")
  public static Recommendation asRecommendation(Map<String, Object> map) {
    return new Recommendation(
        (String) map.get("action"),
        (String) map.get("rationale"),
        (List<String>) map.get("evidence"),
        Boolean.TRUE.equals(map.get("structured")));
  }

  public static List<String> plus(List<String> reasons, String extra) {
    var all = new ArrayList<>(reasons);
    all.add(extra);
    return all;
  }
}
