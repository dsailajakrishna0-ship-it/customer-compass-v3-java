package com.customercompass.api.agent.workflow.nodes;

import com.customercompass.api.agent.agents.AgentRole;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a graph node that calls an agent (one role, one model call). The role says which agent. It
 * changes no behaviour: the node runner reads it to write the node's log line and span attributes,
 * and the convention test checks that every node has exactly one of {@link AgentNode} and {@link
 * PlainNode}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface AgentNode {
  /** The agent this node calls. */
  AgentRole value();
}
