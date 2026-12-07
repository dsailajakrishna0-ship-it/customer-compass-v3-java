package com.customercompass.api.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.customercompass.api.agent.agents.AgentRole;
import com.customercompass.api.agent.workflow.nodes.AgentNode;
import com.customercompass.api.agent.workflow.nodes.GraphNode;
import com.customercompass.api.agent.workflow.nodes.PlainNode;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

/**
 * The naming and layering rules of the agent code (ADR 0055). They exist so that a flow such as
 * "analyst -> analyst" in a log or a debugger can be read: the class name says whether it is an
 * agent, a graph node, a graph or a run, and its package agrees. Where the rule is about what a
 * class uses, the test reads the compiled class (see {@link ClassFiles}); there is no ArchUnit in
 * this project. No database, no model.
 *
 * <ul>
 *   <li>{@code agent.agents}: one class per agent, named {@code *Agent}; the model is reached only
 *       through {@code LlmCall}.
 *   <li>{@code agent.workflow.nodes.<graph>}: one class per node, named {@code *Node}, with exactly
 *       one marker ({@code @AgentNode} or {@code @PlainNode}).
 *   <li>{@code agent.workflow.graphs}: {@code *Graph}; {@code agent.workflow.runs}: {@code *Run}.
 *   <li>A reserved suffix is used only in its own package, and no simple name is used twice.
 * </ul>
 */
class AgentConventionTests {

  private static final String ROOT = "com.customercompass.api.agent";
  private static final String AGENTS = ROOT + ".agents";
  private static final String NODES = ROOT + ".workflow.nodes";
  private static final String GRAPHS = ROOT + ".workflow.graphs";
  private static final String RUNS = ROOT + ".workflow.runs";

  /** Support types of {@code agent.agents} that are not agents. */
  private static final Set<String> AGENT_SUPPORT = Set.of("AgentReplies", "AgentRole", "LlmCall");

  /** Helpers in the {@code agent.workflow.nodes} package itself (not a graph's node package). */
  private static final Set<String> NODE_SUPPORT =
      Set.of("NodeRunner", "Evidence", "StateData", "SupervisorRules");

  private static final String LLM_CALL = "com/customercompass/api/agent/agents/LlmCall";
  private static final String GATEWAY = "com/customercompass/api/llm/gateway/";

  // ------------------------------------------------------------------ finding the classes

  /** Every top-level concrete class under {@code packageName} (and its sub-packages). */
  private static List<Class<?>> classesIn(String packageName) {
    var scanner =
        new ClassPathScanningCandidateComponentProvider(false) {
          @Override
          protected boolean isCandidateComponent(
              org.springframework.beans.factory.annotation.AnnotatedBeanDefinition definition) {
            return true; // also interfaces and enums: the rules below decide
          }
        };
    scanner.addIncludeFilter((reader, factory) -> true);
    var found = new ArrayList<Class<?>>();
    for (var definition : scanner.findCandidateComponents(packageName)) {
      String name = definition.getBeanClassName();
      if (name == null || name.contains("$")) {
        continue; // nested records and classes belong to their owner
      }
      try {
        Class<?> type = Class.forName(name);
        boolean isTestCode =
            type.getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toString()
                .contains("test-classes");
        if (!isTestCode) {
          found.add(type);
        }
      } catch (ClassNotFoundException e) {
        throw new IllegalStateException(e);
      }
    }
    found.sort((a, b) -> a.getName().compareTo(b.getName()));
    return found;
  }

  private static List<Class<?>> concrete(List<Class<?>> classes) {
    return classes.stream()
        .filter(c -> !c.isInterface() && !c.isAnnotation() && !c.isEnum())
        .filter(c -> !Modifier.isAbstract(c.getModifiers()))
        .toList();
  }

  /** The classes of the {@code agent.workflow.nodes.<graph>} packages (not the helpers). */
  private static List<Class<?>> nodeClasses() {
    return classesIn(NODES).stream()
        .filter(c -> !c.getPackageName().equals(NODES))
        .filter(c -> !c.isInterface())
        .toList();
  }

  private static String stem(String name, String suffix) {
    return name.substring(0, name.length() - suffix.length());
  }

  // ------------------------------------------------------------------ the layout

  @Test
  void theScannerSeesTheCode() {
    assertThat(classesIn(AGENTS)).hasSizeGreaterThanOrEqualTo(8);
    assertThat(nodeClasses()).hasSizeGreaterThanOrEqualTo(16);
    assertThat(classesIn(GRAPHS)).hasSize(5);
    assertThat(classesIn(RUNS)).hasSize(5);
  }

  @Test
  void everyAgentIsNamedAgentAndLivesInTheAgentsPackage() {
    var agents =
        classesIn(AGENTS).stream().filter(c -> c.getSimpleName().endsWith("Agent")).toList();
    assertThat(agents)
        .extracting(Class::getSimpleName)
        .containsExactlyInAnyOrder(
            "AnalystAgent",
            "ReviewerAgent",
            "TaskDrafterAgent",
            "SupervisorAgent",
            "AnswererAgent",
            "ResponderAgent",
            "VisionAgent");
    // and nothing else lives there except the declared support types and LlmCall
    var others =
        classesIn(AGENTS).stream()
            .map(Class::getSimpleName)
            .filter(n -> !n.endsWith("Agent"))
            .collect(Collectors.toCollection(TreeSet::new));
    assertThat(others).isSubsetOf(AGENT_SUPPORT.toArray(String[]::new));
  }

  @Test
  void everyNodeIsNamedNodeAndImplementsGraphNode() {
    for (Class<?> node : nodeClasses()) {
      assertThat(node.getSimpleName()).as("node class name").endsWith("Node");
      assertThat(GraphNode.class).as(node.getSimpleName()).isAssignableFrom(node);
    }
  }

  @Test
  void everyNodeHasExactlyOneMarkerAndAnAgentNodeNamesItsRole() {
    for (Class<?> node : nodeClasses()) {
      boolean agent = node.isAnnotationPresent(AgentNode.class);
      boolean plain = node.isAnnotationPresent(PlainNode.class);
      assertThat(agent ^ plain)
          .as("%s needs exactly one of @AgentNode and @PlainNode", node.getSimpleName())
          .isTrue();
    }
  }

  @Test
  void theHelpersOfTheNodesPackageAreTheDeclaredOnes() {
    var helpers =
        classesIn(NODES).stream()
            .filter(c -> c.getPackageName().equals(NODES))
            .map(Class::getSimpleName)
            .collect(Collectors.toCollection(TreeSet::new));
    assertThat(helpers)
        .containsExactlyInAnyOrder(
            "AgentNode",
            "GraphNode",
            "PlainNode",
            "NodeRunner",
            "Evidence",
            "StateData",
            "SupervisorRules");
    assertThat(NODE_SUPPORT).isSubsetOf(helpers);
  }

  @Test
  void graphsAreNamedGraphAndRunsAreNamedRun() {
    classesIn(GRAPHS).forEach(c -> assertThat(c.getSimpleName()).endsWith("Graph"));
    classesIn(RUNS).forEach(c -> assertThat(c.getSimpleName()).endsWith("Run"));
    assertThat(classesIn(GRAPHS))
        .extracting(Class::getSimpleName)
        .containsExactlyInAnyOrder(
            "AccountReviewGraph",
            "SupervisorGraph",
            "ApprovalGraph",
            "GraphChatGraph",
            "ImageChatGraph");
    assertThat(classesIn(RUNS))
        .extracting(Class::getSimpleName)
        .containsExactlyInAnyOrder(
            "AccountReviewRun", "SupervisorRun", "ApprovalRun", "GraphChatRun", "ImageChatRun");
  }

  @Test
  void controllersAreNamedControllerAndStayThin() {
    var controllers =
        classesIn(ROOT).stream().filter(c -> c.getSimpleName().endsWith("Controller")).toList();
    assertThat(controllers)
        .extracting(Class::getSimpleName)
        .containsExactlyInAnyOrder("AgentController", "SupervisorController");
    for (Class<?> controller : controllers) {
      Set<String> used = ClassFiles.referencedClasses(controller);
      assertThat(used)
          .as("%s starts runs, it does not build graphs or call nodes or agents", controller)
          .noneMatch(n -> n.startsWith(GRAPHS.replace('.', '/')))
          .noneMatch(n -> n.startsWith(NODES.replace('.', '/')))
          .noneMatch(n -> n.matches(".*/agents/[A-Za-z]+Agent"));
    }
  }

  @Test
  void aReservedSuffixIsUsedOnlyInItsOwnPackage() {
    for (Class<?> c : classesIn(ROOT)) {
      String name = c.getSimpleName();
      String pkg = c.getPackageName();
      if (name.endsWith("Agent") && !name.equals("AgentNode")) {
        assertThat(pkg).as(name).isEqualTo(AGENTS);
      }
      if (name.endsWith("Node") && !name.equals("PlainNode") && !name.equals("AgentNode")) {
        assertThat(pkg).as(name).startsWith(NODES);
      }
      if (name.endsWith("Graph")) {
        assertThat(pkg).as(name).isEqualTo(GRAPHS);
      }
      if (name.endsWith("Run") || name.endsWith("Runner")) {
        assertThat(pkg).as(name).isIn(RUNS, NODES);
      }
    }
  }

  @Test
  void noSimpleNameIsUsedTwiceInTheAgentCode() {
    var names = classesIn(ROOT).stream().map(Class::getSimpleName).toList();
    assertThat(names).doesNotHaveDuplicates();
  }

  @Test
  void noNodeIsNamedLikeAnAgentOrTheOtherWayRound() {
    // "AnalystAgent" and "AnalystNode" would put two kinds under one stem, so only one may exist
    Set<String> agentStems =
        classesIn(AGENTS).stream()
            .map(Class::getSimpleName)
            .filter(n -> n.endsWith("Agent"))
            .map(n -> stem(n, "Agent"))
            .collect(Collectors.toSet());
    for (Class<?> node : nodeClasses()) {
      assertThat(agentStems)
          .as(node.getSimpleName())
          .doesNotContain(stem(node.getSimpleName(), "Node"));
    }
  }

  // ------------------------------------------------------------------ what a class may use

  @Test
  void agentsReachTheModelOnlyThroughLlmCall() {
    for (Class<?> agent : classesIn(AGENTS)) {
      if (!agent.getSimpleName().endsWith("Agent")) {
        continue;
      }
      Set<String> used = ClassFiles.referencedClasses(agent);
      assertThat(used)
          .as("%s calls the model through LlmCall", agent.getSimpleName())
          .contains(LLM_CALL);
      assertThat(used)
          .as("%s must not reach the gateway or the workflow", agent.getSimpleName())
          .noneMatch(n -> n.startsWith(GATEWAY))
          .noneMatch(n -> n.startsWith(ROOT.replace('.', '/') + "/workflow/"))
          .noneMatch(n -> n.startsWith(ROOT.replace('.', '/') + "/runtime/"));
    }
  }

  @Test
  void nodesCallTheModelOnlyThroughAnAgent() {
    for (Class<?> node : nodeClasses()) {
      Set<String> used = ClassFiles.referencedClasses(node);
      assertThat(used)
          .as("%s must not call LlmCall or the gateway itself", node.getSimpleName())
          .doesNotContain(LLM_CALL)
          .noneMatch(n -> n.startsWith(GATEWAY));
      boolean usesAnAgent = used.stream().anyMatch(n -> n.matches(".*/agents/[A-Za-z]+Agent"));
      if (node.isAnnotationPresent(PlainNode.class)) {
        assertThat(usesAnAgent).as("plain node %s calls no agent", node.getSimpleName()).isFalse();
      } else {
        AgentRole role = node.getAnnotation(AgentNode.class).value();
        String agentClass = "/agents/" + pascal(role.wireName()) + "Agent";
        boolean callsItsAgent = used.stream().anyMatch(n -> n.endsWith(agentClass));
        boolean wrapsAnotherNode =
            used.stream()
                .map(AgentConventionTests::load)
                .anyMatch(
                    c ->
                        c != null
                            && c != node
                            && c.isAnnotationPresent(AgentNode.class)
                            && c.getAnnotation(AgentNode.class).value() == role);
        assertThat(callsItsAgent || wrapsAnotherNode)
            .as(
                "agent node %s must call the %s agent, or run a node that does",
                node.getSimpleName(), role.wireName())
            .isTrue();
      }
    }
  }

  @Test
  void graphsOnlyWireNodesAndNeverTouchAnAgent() {
    for (Class<?> graph : classesIn(GRAPHS)) {
      assertThat(ClassFiles.referencedClasses(graph))
          .as(graph.getSimpleName())
          .noneMatch(n -> n.matches(".*/agents/[A-Za-z]+Agent"))
          .doesNotContain(LLM_CALL);
    }
  }

  // ------------------------------------------------------------------ nodes registered in graphs

  /** The node package of each graph; a graph's constructor takes exactly these nodes. */
  private static String nodePackageOf(Class<?> graph) {
    return switch (graph.getSimpleName()) {
      case "AccountReviewGraph" -> NODES + ".accountreview";
      case "SupervisorGraph" -> NODES + ".supervisor";
      case "ApprovalGraph" -> NODES + ".approval";
      case "GraphChatGraph" -> NODES + ".graphchat";
      case "ImageChatGraph" -> NODES + ".imagechat";
      default -> throw new AssertionError("a new graph needs its node package here: " + graph);
    };
  }

  @Test
  void eachGraphRegistersExactlyTheNodesOfItsPackage() {
    for (Class<?> graph : classesIn(GRAPHS)) {
      var registered =
          Arrays.stream(graph.getConstructors()[0].getParameterTypes())
              .filter(GraphNode.class::isAssignableFrom)
              .map(Class::getName)
              .collect(Collectors.toCollection(TreeSet::new));
      var inPackage =
          concrete(classesIn(nodePackageOf(graph))).stream()
              .map(Class::getName)
              .collect(Collectors.toCollection(TreeSet::new));
      assertThat(registered).as(graph.getSimpleName()).isEqualTo(inPackage).isNotEmpty();
    }
  }

  @Test
  void everyNodeIsRegisteredInAGraphOrIsRunByANodeThatIs() {
    // a node that no graph registers and no registered node runs would be dead code
    var registered = new TreeSet<String>();
    for (Class<?> graph : classesIn(GRAPHS)) {
      Arrays.stream(graph.getConstructors()[0].getParameterTypes())
          .filter(GraphNode.class::isAssignableFrom)
          .forEach(t -> registered.add(t.getName()));
    }
    var reachable = new TreeSet<>(registered);
    for (Class<?> node : nodeClasses()) {
      if (registered.contains(node.getName())) {
        Arrays.stream(node.getConstructors()[0].getParameterTypes())
            .filter(GraphNode.class::isAssignableFrom)
            .forEach(t -> reachable.add(t.getName()));
      }
    }
    var all =
        nodeClasses().stream().map(Class::getName).collect(Collectors.toCollection(TreeSet::new));
    assertThat(reachable).isEqualTo(all);
  }

  private static Class<?> load(String internalName) {
    if (!internalName.startsWith(ROOT.replace('.', '/'))) {
      return null;
    }
    try {
      return Class.forName(internalName.replace('/', '.'));
    } catch (ClassNotFoundException e) {
      return null;
    }
  }

  /** {@code task_drafter} to {@code TaskDrafter}. */
  private static String pascal(String wireName) {
    return Arrays.stream(wireName.split("_"))
        .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
        .collect(Collectors.joining());
  }
}
