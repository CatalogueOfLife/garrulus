package org.catalogueoflife.garrulus.store.ident;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WebUrlsTest {

  @Test
  void lowerCasesSchemeAndHostButNotThePath() {
    assertThat(WebUrls.normalise("HTTPS://Journal.Example.ORG/Article/View/12")).isEqualTo("https://journal.example.org/Article/View/12");
    assertThat(WebUrls.normalise("  http://x.org/a  ")).isEqualTo("http://x.org/a");
  }

  @Test
  void dropsDefaultPortsOnly() {
    assertThat(WebUrls.normalise("https://x.org:443/a")).isEqualTo("https://x.org/a");
    assertThat(WebUrls.normalise("http://x.org:80/a")).isEqualTo("http://x.org/a");
    assertThat(WebUrls.normalise("https://x.org:8443/a")).isEqualTo("https://x.org:8443/a");
    assertThat(WebUrls.normalise("http://x.org:443/a")).isEqualTo("http://x.org:443/a");
  }

  @Test
  void dropsFragment() {
    assertThat(WebUrls.normalise("https://x.org/a/b#abstract")).isEqualTo("https://x.org/a/b");
  }

  @Test
  void dropsTrackingParametersAndKeepsTheRestInOrder() {
    assertThat(WebUrls.normalise("https://x.org/doi/full/10.1080/1?af=R")).isEqualTo("https://x.org/doi/full/10.1080/1");
    assertThat(WebUrls.normalise("https://x.org/a?utm_source=feed&id=5&utm_medium=rss&rss=1&b=2"))
        .isEqualTo("https://x.org/a?id=5&b=2");
    assertThat(WebUrls.normalise("https://x.org/a?UTM_Campaign=x&id=5")).isEqualTo("https://x.org/a?id=5");
    assertThat(WebUrls.normalise("https://x.org/a?source=rss&id=5&ref=RSS")).isEqualTo("https://x.org/a?id=5");
    // source and ref are real parameters unless their value is rss
    assertThat(WebUrls.normalise("https://x.org/a?source=archive&ref=7")).isEqualTo("https://x.org/a?source=archive&ref=7");
    assertThat(WebUrls.normalise("https://x.org/a?id=%C3%A9&p=a+b")).isEqualTo("https://x.org/a?id=%C3%A9&p=a+b");
  }

  @Test
  void anEmptyQueryIsDropped() {
    assertThat(WebUrls.normalise("https://x.org/a?")).isEqualTo("https://x.org/a");
    assertThat(WebUrls.normalise("https://x.org/a?utm_source=x")).isEqualTo("https://x.org/a");
    assertThat(WebUrls.normalise("https://x.org/a?af=R#top")).isEqualTo("https://x.org/a");
  }

  @Test
  void dropsTheTrailingSlashOfAPathButNotOfABareHost() {
    assertThat(WebUrls.normalise("https://bdj.pensoft.net/article/211502/")).isEqualTo("https://bdj.pensoft.net/article/211502");
    assertThat(WebUrls.normalise("https://x.org/")).isEqualTo("https://x.org/");
    assertThat(WebUrls.normalise("https://x.org")).isEqualTo("https://x.org/");
    assertThat(WebUrls.normalise("https://x.org/a/?id=1")).isEqualTo("https://x.org/a?id=1");
  }

  @Test
  void anythingButHttpIsNull() {
    assertThat(WebUrls.normalise("ftp://x.org/a")).isNull();
    assertThat(WebUrls.normalise("doi:10.1/x")).isNull();
    assertThat(WebUrls.normalise("hdl:10013/epic.1234")).isNull();
    assertThat(WebUrls.normalise("/relative/path")).isNull();
    assertThat(WebUrls.normalise("https://")).isNull();
    assertThat(WebUrls.normalise("https://exa mple.org/a")).isNull();
    assertThat(WebUrls.normalise("")).isNull();
    assertThat(WebUrls.normalise("  ")).isNull();
    assertThat(WebUrls.normalise(null)).isNull();
  }

  @Test
  void theUrlSchemeNormalisesThroughIt() {
    assertThat(IdScheme.URL.normalise("HTTPS://X.org/a/?utm_source=x#f")).isEqualTo("https://x.org/a");
    assertThat(IdScheme.URL.normalise("mailto:a@b.org")).isNull();
    assertThat(IdScheme.id(IdScheme.URL, "ftp://x.org")).isNull();
    assertThat(IdScheme.of("URL")).isSameAs(IdScheme.URL);
    assertThat(IdScheme.URL.url(IdScheme.Entity.WORK, "https://x.org/a")).isEqualTo("https://x.org/a");
    assertThat(IdScheme.URL.entities()).containsExactly(IdScheme.Entity.WORK);
  }
}
