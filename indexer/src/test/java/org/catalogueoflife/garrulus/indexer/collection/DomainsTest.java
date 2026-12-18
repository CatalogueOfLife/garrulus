package org.catalogueoflife.garrulus.indexer.collection;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DomainsTest {

  @Test
  void registrableDomain() {
    assertThat(Domains.of("link.springer.com")).isEqualTo("springer.com");
    assertThat(Domains.of("zookeys.pensoft.net")).isEqualTo("pensoft.net");
    assertThat(Domains.of("www.bbc.co.uk")).isEqualTo("bbc.co.uk");
    assertThat(Domains.of("springer.com")).isEqualTo("springer.com");
  }

  @Test
  void lowerCase() {
    assertThat(Domains.of("WWW.Nature.COM")).isEqualTo("nature.com");
  }

  @Test
  void nullForNoDomain() {
    assertThat(Domains.of(null)).isNull();
    assertThat(Domains.of("")).isNull();
    assertThat(Domains.of("127.0.0.1")).isNull();
    assertThat(Domains.of("localhost")).isNull();
    assertThat(Domains.of("journal.invalidsuffixzz")).isNull();
  }
}
