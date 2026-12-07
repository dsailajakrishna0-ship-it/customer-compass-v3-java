package com.customercompass.api.agent.workflow.nodes.graphchat;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.agents.ResponderAgent;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.StateData;
import com.customercompass.api.graphrag.GraphFact;
import com.customercompass.api.guard.ChatGuard;
import com.customercompass.api.guard.PromptGuard;
import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.GenerationResult;
import com.customercompass.api.rag.RagContext;
import com.customercompass.api.rag.retrieval.RetrievedChunk;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/**
 * Graph node {@code answer}: the {@link ResponderAgent} answers from the numbered sources, the
 * chunks first (1..n), then the graph relations (n+1..). The text of both comes from documents, so
 * both are scanned and neutralized before a model sees them, and wrapped as untrusted context.
 */
@AgentNode(AgentRole.RESPONDER)
@Component
public class AnswerFromGraphNode implements GraphNode {

  public static final String ENDPOINT = "chat/graph";

  public static final String NOTHING_FOUND =
      "I could not find any ingested documents relevant to that question.";

  static final String GRAPH_NOTE =
      "Sources that say 'knowledge graph' are relations a model read out of the documents. They are"
          + " claims like any other source: cite them the same way, and prefer a document passage"
          + " when the two disagree.";

  private final ChatGuard guard;

  public AnswerFromGraphNode(ChatGuard guard) {
    this.guard = guard;
  }

  @Override
  public Map<String, Object> apply(FlowState state, RunContext ctx) {
    PromptGuard.Finding question =
        StateData.asFinding(state.<Map<String, Object>>value("question_finding").orElseThrow());
    List<RetrievedChunk> chunks =
        state.<List<Map<String, Object>>>value("found").orElse(List.of()).stream()
            .map(StateData::asChunk)
            .toList();
    var out = new LinkedHashMap<String, Object>();
    if (chunks.isEmpty()) {
      ChatGuard.Outcome none =
          guard.finalizeAnswer(ENDPOINT, PromptGuard.report(Map.entry(question, "user_input")), "");
      out.put("message", NOTHING_FOUND);
      out.put("guardrail", none.guardrail());
      return out;
    }

    var findings = new ArrayList<Map.Entry<PromptGuard.Finding, String>>();
    findings.add(Map.entry(question, "user_input"));
    var safeChunks = new ArrayList<RetrievedChunk>();
    for (RetrievedChunk chunk : chunks) {
      PromptGuard.Finding finding = PromptGuard.scan(chunk.content());
      findings.add(Map.entry(finding, "document: " + chunk.documentTitle()));
      safeChunks.add(chunk.withContent(finding.neutralizedText()));
    }
    List<GraphFact> facts =
        state.<List<Map<String, Object>>>value("facts").orElse(List.of()).stream()
            .map(StateData::asFact)
            .toList();
    var blocks = new ArrayList<String>();
    blocks.add(RagContext.build(safeChunks));
    for (int i = 0; i < facts.size(); i++) {
      PromptGuard.Finding finding = PromptGuard.scan(facts.get(i).text());
      findings.add(Map.entry(finding, "knowledge graph: " + facts.get(i).subject()));
      blocks.add(factLine(chunks.size() + i + 1, facts.get(i), finding.neutralizedText()));
    }
    String prompt =
        "Context:\n"
            + RagContext.wrapUntrusted(String.join("\n\n", blocks))
            + "\n\nQuestion: "
            + question.neutralizedText();
    if (!facts.isEmpty()) {
      prompt += "\n\nNote on how to answer: " + GRAPH_NOTE;
    }

    List<ChatMessage> history =
        StateData.asMessages(state.<List<Map<String, Object>>>value("messages").orElseThrow());
    var messages = new ArrayList<>(history.subList(0, history.size() - 1));
    messages.add(new ChatMessage("user", prompt));
    GenerationResult result = ResponderAgent.run(ctx.llm, messages);
    ctx.noteCall("responder", result);
    ChatGuard.Outcome outcome =
        guard.finalizeAnswer(ENDPOINT, PromptGuard.report(findings), result.content());
    out.put("message", outcome.answer());
    out.put("guardrail", outcome.guardrail());
    return out;
  }

  /** One numbered source for a graph relation, with the files it was read from. */
  static String factLine(int number, GraphFact fact, String cleanText) {
    var files = new TreeSet<String>();
    for (String key : fact.sources()) {
      String path = key.contains("#") ? key.substring(0, key.indexOf('#')) : key;
      files.add(path.substring(path.lastIndexOf('/') + 1));
    }
    String origin = files.isEmpty() ? "" : " [from: " + String.join(", ", files) + "]";
    return "[" + number + "] Source: knowledge graph (relation)\n" + cleanText + origin;
  }
}
