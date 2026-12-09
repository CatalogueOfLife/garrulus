package org.catalogueoflife.garrulus.store.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HomepageHostTest {

  @Test
  void lowerCaseWithoutWww() {
    assertThat(HomepageHost.of(" https://WWW.Mapress.com:8080/zt?x=1 ")).isEqualTo("mapress.com");
    assertThat(HomepageHost.of("http://journals.example.org/")).isEqualTo("journals.example.org");
    assertThat(HomepageHost.of("not a url")).isNull();
    assertThat(HomepageHost.of("/relative")).isNull();
    assertThat(HomepageHost.of(null)).isNull();
  }
}
