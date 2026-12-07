package com.customercompass.api.agent.agents;

import static org.assertj.core.api.Assertions.assertThat;

import com.customercompass.api.agent.workflow.nodes.Evidence;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/**
 * The prompts, pinned byte for byte. A prompt is behaviour: the same words go to the model, in the
 * Python edition and here. Each constant is compared by its length and SHA-256 with the value it
 * had before the agents were split into classes (ADR 0055), so moving a prompt between files cannot
 * change it silently. If a prompt is changed on purpose, change it in the Python edition first,
 * then update the hash here.
 */
class AgentPromptsTests {

  private static String sha256(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void pinned(String prompt, int length, String hash) {
    assertThat(prompt).hasSize(length);
    assertThat(sha256(prompt)).isEqualTo(hash);
  }

  @Test
  void theVisionPromptIsUnchanged() {
    // Java-only wording (the Python edition puts the question inside one text prompt instead)
    pinned(
        VisionAgent.SYSTEM_PROMPT,
        351,
        "5d55620eadf7bb22c2b13c120ea884ddf942f68f158e067008218a067854ca84");
  }

  @Test
  void theAnalystPromptIsUnchanged() {
    pinned(
        AnalystAgent.SYSTEM_PROMPT,
        392,
        "e071a14234e1c01e3962dbc69114228434e80f59cfe6cf1c1ecef87858d40011");
  }

  @Test
  void theReviewerPromptIsUnchanged() {
    pinned(
        ReviewerAgent.SYSTEM_PROMPT,
        271,
        "004a5ac68007e7ea41020db728a2a6ea2e4a9e4ff0126eb06b80e859e746411b");
  }

  @Test
  void theTaskDrafterPromptIsUnchanged() {
    pinned(
        TaskDrafterAgent.SYSTEM_PROMPT,
        191,
        "571126bc71788d1c1c05e507a01218aeb47d585e441bc166a2adbbe382cc2bac");
  }

  @Test
  void theSupervisorPromptIsUnchanged() {
    pinned(
        SupervisorAgent.SYSTEM_PROMPT,
        1281,
        "652cf37c6dcdf4a34e74f7b3651ed3df975ae28177f29ef05a17b3265095979f");
  }

  @Test
  void theAnswererPromptAndItsFixedAnswerAreUnchanged() {
    pinned(
        AnswererAgent.SYSTEM_PROMPT,
        458,
        "a2d897f9a716ee16d9b1c13aab26dd0ba70787c8e085d8b5ae41efb93975cf7e");
    pinned(
        AnswererAgent.NOT_FOUND_ANSWER,
        62,
        "28f44c1f410dd9638b89129a7a3db470f88b42bb0087501dfaee1de620a4844e");
  }

  @Test
  void theUntrustedContextInstructionIsUnchanged() {
    pinned(
        Evidence.UNTRUSTED_CONTEXT_INSTRUCTION,
        265,
        "247751b7ae214c05d42100377edc6444e868ba9f5f9a321b3a23eb20b4398f59");
  }
}
