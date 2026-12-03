package com.customercompass.api.agent.workflow.nodes;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a graph node that calls no agent: it reads the state, may call a tool or plain code, and
 * returns what it changed. It changes no behaviour: the node runner reads it to write the node's
 * log line and span attributes, and the convention test checks that every node has exactly one of
 * {@link AgentNode} and {@link PlainNode}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface PlainNode {}
