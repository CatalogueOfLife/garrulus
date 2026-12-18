package org.catalogueoflife.garrulus.store.work;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The issue check of the volume and first page rule; the rule itself is in {@code WorkUpsertIT}. */
class WorkUpsertIssueTest {

  @Test
  void sameIssue() {
    assertThat(WorkUpsert.sameIssue("2", "2")).isTrue();
    assertThat(WorkUpsert.sameIssue("02", "2")).isTrue();
    assertThat(WorkUpsert.sameIssue("2", "3")).isFalse();
    assertThat(WorkUpsert.sameIssue("1", "2")).isFalse();
    // one side without an issue: no check
    assertThat(WorkUpsert.sameIssue(null, "2")).isTrue();
    assertThat(WorkUpsert.sameIssue("2", " ")).isTrue();
    assertThat(WorkUpsert.sameIssue(null, null)).isTrue();
    // no number on one side: the values themselves
    assertThat(WorkUpsert.sameIssue("Suppl.", "suppl. ")).isTrue();
    assertThat(WorkUpsert.sameIssue("Suppl.", "2")).isFalse();
  }
}
