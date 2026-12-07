package com.customercompass.api.graphrag;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The schema the Java edition shares with the Python edition's {@code schema.py}. */
class GraphSchemaTests {

  @Test
  void theNodeTypesAndTheEightRelationsAreThePythonEditions() {
    assertThat(GraphSchema.ALLOWED_NODES)
        .containsExactly("Company", "Person", "Product", "Issue", "Contract");
    assertThat(GraphSchema.ALLOWED_RELATIONSHIPS).hasSize(8);
    assertThat(GraphSchema.relationNames())
        .containsExactly(
            "WORKS_AT",
            "USES",
            "HAS_ISSUE",
            "RAISED",
            "AFFECTS",
            "HAS_CONTRACT",
            "COVERS",
            "DISCUSSED");
  }

  @Test
  void aRelationIsPermittedOnlyBetweenItsOwnTypesInItsOwnDirection() {
    assertThat(GraphSchema.permits("Person", "WORKS_AT", "Company")).isTrue();
    assertThat(GraphSchema.permits("Company", "WORKS_AT", "Person")).isFalse();
    assertThat(GraphSchema.permits("Person", "WORKS_AT", "Product")).isFalse();
    assertThat(GraphSchema.permits("Person", "KNOWS", "Person")).isFalse();
  }

  @Test
  void aChunkKeyIsTheFileAndTheChunkNumber() {
    assertThat(GraphSchema.chunkKey("sample-data/documents/acme-call.md", 3))
        .isEqualTo("sample-data/documents/acme-call.md#3");
  }
}
