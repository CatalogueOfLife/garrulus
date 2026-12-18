package org.catalogueoflife.garrulus.store.notice;

import static org.assertj.core.api.Assertions.assertThat;

import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class AdminNoticeKindsIT extends AbstractPostgresIT {

  @Autowired AdminNoticeMapper notices;

  @Test
  void challengeUnsolvedKindAcceptedOncePerKey() {
    assertThat(notices.insert("CHALLENGE_UNSOLVED", "challenge-unsolved:example.org:2026-12-18", "s", "b")).isEqualTo(1);
    assertThat(notices.insert("CHALLENGE_UNSOLVED", "challenge-unsolved:example.org:2026-12-18", "s", "b")).isEqualTo(0);
    assertThat(notices.insert("CHALLENGE_UNSOLVED", "challenge-unsolved:example.org:2026-12-19", "s", "b")).isEqualTo(1);
  }
}
