package org.catalogueoflife.garrulus.store.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SiteQueryTest {

  @Test
  void urlGivesHostPrefixAndDepth() {
    SiteQuery s = SiteQuery.of("https://WWW.Example.org/Journal/");
    assertThat(s.host()).isEqualTo("example.org");
    assertThat(s.prefix()).isEqualTo("example.org/journal");
    assertThat(s.root()).isFalse();
  }

  @Test
  void queryAndFragmentAreDropped() {
    SiteQuery s = SiteQuery.of("http://example.org/j/issue/5?x=1#top");
    assertThat(s.prefix()).isEqualTo("example.org/j/issue/5");
    assertThat(SiteQuery.of("https://example.org?x=1").root()).isTrue();
  }

  @Test
  void bareHostIsRoot() {
    SiteQuery s = SiteQuery.of(" example.org ");
    assertThat(s.host()).isEqualTo("example.org");
    assertThat(s.prefix()).isEqualTo("example.org");
    assertThat(s.root()).isTrue();
    assertThat(SiteQuery.of("www.example.org/").root()).isTrue();
    assertThat(SiteQuery.of("feeds.ex.org/j1.rss").prefix()).isEqualTo("feeds.ex.org/j1.rss");
  }

  @Test
  void anythingElseIsNoSiteSearch() {
    assertThat(SiteQuery.of("Bulletin of Examples")).isNull();
    assertThat(SiteQuery.of("a.b c")).isNull();
    assertThat(SiteQuery.of("Zootaxa")).isNull();
    assertThat(SiteQuery.of("0253-116X")).isNull();
    assertThat(SiteQuery.of("https://")).isNull();
    assertThat(SiteQuery.of("")).isNull();
    assertThat(SiteQuery.of(null)).isNull();
  }
}
