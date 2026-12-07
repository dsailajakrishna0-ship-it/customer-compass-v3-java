package com.customercompass.api.agent.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.customercompass.api.agent.runtime.AgentProperties;
import com.customercompass.api.agent.runtime.FlowState;
import com.customercompass.api.agent.runtime.RunBudget;
import com.customercompass.api.agent.runtime.RunContext;
import com.customercompass.api.agent.workflow.graphs.ImageChatGraph;
import com.customercompass.api.agent.workflow.nodes.imagechat.AnswerFromImagesNode;
import com.customercompass.api.agent.workflow.nodes.imagechat.GuardImageQuestionNode;
import com.customercompass.api.agent.workflow.nodes.imagechat.LookAtImagesNode;
import com.customercompass.api.agent.workflow.nodes.imagechat.RetrieveWithImagesNode;
import java.time.Clock;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphRepresentation;
import org.junit.jupiter.api.Test;

/**
 * The shape of the Multimodal RAG chat graph, pinned: guard, retrieve, look, answer, and the one
 * edge that skips the look step when no picture was found. Node names are the Python edition's.
 */
class ImageChatShapeTests {

  private static final Pattern NODE = Pattern.compile("^\\s(\\w+)\\(\"(\\w+)\"\\)$");
  private static final Pattern EDGE =
      Pattern.compile("^\\s(\\w+):::\\w+ (-->|-\\.->(?:\\|\\w+\\|)?) (\\w+):::\\w+$");

  private static Set<String> shapeOf(CompiledGraph<FlowState> graph) {
    String mermaid =
        graph.stateGraph.getGraph(GraphRepresentation.Type.MERMAID, "shape", true).content();
    var shape = new TreeSet<String>();
    for (String line : mermaid.split("\n")) {
      String text = line.replace("\t", " ");
      Matcher node = NODE.matcher(text);
      if (node.matches()) {
        shape.add("node " + node.group(2));
      }
      Matcher edge = EDGE.matcher(text);
      if (edge.matches()) {
        shape.add("edge " + edge.group(1) + " " + edge.group(2) + " " + edge.group(3));
      }
    }
    return shape;
  }

  @Test
  void theImageChatGraphHasTheDeclaredNodesAndEdges() throws Exception {
    var limits = new AgentProperties(8, 180, 1);
    var ctx = new RunContext(null, limits, new RunBudget(limits, Clock.systemUTC()));
    var graph =
        new ImageChatGraph(
                new GuardImageQuestionNode(null),
                new RetrieveWithImagesNode(null, null, null),
                new LookAtImagesNode(null, null),
                new AnswerFromImagesNode(null))
            .build(ctx);

    assertThat(shapeOf(graph))
        .containsExactlyInAnyOrder(
            "node guard",
            "node retrieve",
            "node look",
            "node answer",
            "edge __START__ --> guard",
            "edge guard --> retrieve",
            "edge retrieve -.-> condition1",
            "edge condition1 -.-> look",
            "edge condition1 -.-> answer",
            "edge look --> answer",
            "edge answer --> __END__");
  }
}
