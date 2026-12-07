package com.customercompass.api.agent.workflow.nodes;

import com.customercompass.api.agent.agents.AnalystAgent.Recommendation;
import com.customercompass.api.graphrag.GraphFact;
import com.customercompass.api.guard.PromptGuard;
import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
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

  // ---- the Graph RAG chat (E7): its state is plain data too, because LangGraph4j copies the state
  // between nodes by serialising it, and a record is not serialisable

  public static List<Map<String, Object>> messagesAsData(List<ChatMessage> messages) {
    var data = new ArrayList<Map<String, Object>>();
    for (ChatMessage message : messages) {
      var item = new LinkedHashMap<String, Object>();
      item.put("role", message.role());
      item.put("content", message.content());
      data.add(item);
    }
    return data;
  }

  public static List<ChatMessage> asMessages(List<Map<String, Object>> data) {
    return data.stream()
        .map(item -> new ChatMessage((String) item.get("role"), (String) item.get("content")))
        .toList();
  }

  public static Map<String, Object> asMap(PromptGuard.Finding finding) {
    var map = new LinkedHashMap<String, Object>();
    map.put("text", finding.neutralizedText());
    map.put("patterns", new ArrayList<>(finding.matchedPatterns()));
    map.put("snippets", new ArrayList<>(finding.matchedSnippets()));
    return map;
  }

  @SuppressWarnings("unchecked")
  public static PromptGuard.Finding asFinding(Map<String, Object> map) {
    return new PromptGuard.Finding(
        (String) map.get("text"),
        new ArrayList<>((List<String>) map.get("patterns")),
        new ArrayList<>((List<String>) map.get("snippets")));
  }

  public static Map<String, Object> asMap(RetrievedChunk chunk) {
    var map = new LinkedHashMap<String, Object>();
    map.put("chunkId", chunk.chunkId());
    map.put("documentId", chunk.documentId());
    map.put("documentTitle", chunk.documentTitle());
    map.put("sourcePath", chunk.sourcePath());
    map.put("docType", chunk.docType());
    map.put("companyName", chunk.companyName());
    map.put("chunkIndex", chunk.chunkIndex());
    map.put("content", chunk.content());
    map.put("similarity", chunk.similarity());
    map.put("page", chunk.page());
    map.put("sheet", chunk.sheet());
    return map;
  }

  public static RetrievedChunk asChunk(Map<String, Object> map) {
    return new RetrievedChunk(
        (String) map.get("chunkId"),
        (Integer) map.get("documentId"),
        (String) map.get("documentTitle"),
        (String) map.get("sourcePath"),
        (String) map.get("docType"),
        (String) map.get("companyName"),
        (Integer) map.get("chunkIndex"),
        (String) map.get("content"),
        (Double) map.get("similarity"),
        (Integer) map.get("page"),
        (String) map.get("sheet"));
  }

  public static Map<String, Object> asMap(GraphFact fact) {
    var map = new LinkedHashMap<String, Object>();
    map.put("subject", fact.subject());
    map.put("subjectType", fact.subjectType());
    map.put("relation", fact.relation());
    map.put("object", fact.object());
    map.put("objectType", fact.objectType());
    map.put("sources", new ArrayList<>(fact.sources()));
    return map;
  }

  @SuppressWarnings("unchecked")
  public static GraphFact asFact(Map<String, Object> map) {
    return new GraphFact(
        (String) map.get("subject"),
        (String) map.get("subjectType"),
        (String) map.get("relation"),
        (String) map.get("object"),
        (String) map.get("objectType"),
        (List<String>) map.get("sources"));
  }
}
