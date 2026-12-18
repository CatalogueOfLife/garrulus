package org.catalogueoflife.garrulus.indexer;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.time.Duration;
import java.net.URI;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.mock.env.MockEnvironment;

class HarvestConfigTest {

  @Test
  void hostIntervalOverridesKeepTheirDots() {
    MockEnvironment env = new MockEnvironment().withProperty("garrulus.http.min-interval.api.crossref.org", "2s");
    ConfigurationPropertySources.attach(env); // Spring Boot does this for the real environment
    assertThat(HarvestConfig.intervals(env)).containsEntry("api.crossref.org", Duration.ofSeconds(2))
        .containsEntry("api.openalex.org", Duration.ofMillis(100));
    assertThat(HarvestConfig.intervals(new MockEnvironment())).isEqualTo(PoliteHttp.defaultIntervals());
  }

  /**
   * Europe PMC (www.ebi.ac.uk) closes every HTTP/2 stream of the JDK client with an EOF (seen in the M2 dev run, while
   * HTTP/1.1 answers 200), so the Europe PMC and PMC routes never succeeded. The harvest client speaks HTTP/1.1 only.
   */
  @Test
  void httpClientSpeaksHttp11() {
    HttpClient client = HarvestConfig.httpClient();
    assertThat(client.version()).isEqualTo(HttpClient.Version.HTTP_1_1);
    // PoliteHttp follows redirects itself, checking every hop (PublicHost)
    assertThat(client.followRedirects()).isEqualTo(HttpClient.Redirect.NEVER);
  }

  @Test
  void theMatchBaseUrlHostIsNotThrottled() {
    MockEnvironment env = new MockEnvironment().withProperty("garrulus.clb.match-base-url", "http://clb-box.lan:18100");
    ConfigurationPropertySources.attach(env);
    assertThat(HarvestConfig.intervals(env)).containsEntry("clb-box.lan", Duration.ZERO);
    env.withProperty("garrulus.http.min-interval.clb-box.lan", "50ms");
    assertThat(HarvestConfig.intervals(env)).containsEntry("clb-box.lan", Duration.ofMillis(50));
  }

  @Test
  void configuredServiceAuthoritiesAreTrusted() {
    MockEnvironment env = new MockEnvironment()
        .withProperty("garrulus.clb.match-base-url", "http://clb-box.lan:18100")
        .withProperty("garrulus.pensoft.base-url", "http://127.0.0.1:9/{slug}")
        .withProperty("garrulus.openalex.base-url", "https://api.openalex.org")
        .withProperty("garrulus.public-url", "http://localhost:5173")
        .withProperty("garrulus.finder.gnfinder-url", "http://localhost:8778")
        .withProperty("garrulus.finder.url", "http://localhost:8095")
        .withProperty("garrulus.http.trusted-hosts", "grobid.lan:8070");
    ConfigurationPropertySources.attach(env);
    TrustedAuthorities t = HarvestConfig.trustedAuthorities(env);
    assertThat(t.trusts(URI.create("http://clb-box.lan:18100/dataset"))).isTrue();
    assertThat(t.trusts(URI.create("http://clb-box.lan:8081/"))).isFalse();
    assertThat(t.trusts(URI.create("http://127.0.0.1:9/zookeys"))).isTrue();
    assertThat(t.trusts(URI.create("https://api.openalex.org/works"))).isTrue();
    assertThat(t.trusts(URI.create("http://grobid.lan:8070/"))).isTrue();
    // never the SPA, gnfinder or a finder service: PoliteHttp does not fetch them
    for (String u : new String[] {"http://localhost:5173/", "http://localhost:8778/", "http://localhost:8095/",
        "http://localhost:8081/"}) {
      assertThat(t.trusts(URI.create(u))).as(u).isFalse();
    }
    assertThat(HarvestConfig.trustedAuthorities(new MockEnvironment()).trusts(URI.create("http://localhost:8080/")))
        .isFalse();
  }

  @Test
  void crawlHostDelaysAreParsed() {
    assertThat(HarvestConfig.hostDelays(" onlinelibrary.wiley.com=1s, Www.Tandfonline.com = 500ms ,"))
        .containsEntry("onlinelibrary.wiley.com", Duration.ofSeconds(1))
        .containsEntry("www.tandfonline.com", Duration.ofMillis(500))
        .hasSize(2);
    assertThat(HarvestConfig.hostDelays("")).isEmpty();
  }

  @Test
  void maxInFlightIsParsed() {
    assertThat(HarvestConfig.maxInFlight(" Zobodat.at=1, *.pensoft.net = 2 ,"))
        .containsEntry("zobodat.at", 1).containsEntry("*.pensoft.net", 2).hasSize(2);
    assertThat(HarvestConfig.maxInFlight("")).isEmpty();
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
        () -> HarvestConfig.maxInFlight("zobodat.at"));
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
        () -> HarvestConfig.maxInFlight("zobodat.at=0"));
  }

  /**
   * Every service base URL has its default in application.yml, so the environment trusts it; a Pensoft journal host is
   * not trusted (the template trusts nothing; the Pensoft route has its own channel).
   */
  @Test
  void serviceBaseUrlsOfTheYmlAreTrusted() throws Exception {
    MockEnvironment env = new MockEnvironment();
    new org.springframework.boot.env.YamlPropertySourceLoader()
        .load("application.yml", new org.springframework.core.io.ClassPathResource("application.yml"))
        .forEach(ps -> env.getPropertySources().addLast(ps));
    ConfigurationPropertySources.attach(env);
    for (String key : HarvestConfig.SERVICE_URLS) {
      if (key.equals("garrulus.clb.match-base-url")) continue; // blank: CLB itself matches
      assertThat(env.getProperty(key)).as(key).isNotBlank();
    }
    TrustedAuthorities t = HarvestConfig.trustedAuthorities(env);
    for (String url : new String[] {"https://www.ebi.ac.uk/europepmc/webservices/rest/search",
        "https://pmc-oa-opendata.s3.amazonaws.com/x", "https://zenodo.org/api/records", "https://tb.plazi.org/x",
        "https://query.wikidata.org/sparql", "https://www.ipni.org/api", "https://biodiversitypmc.sibils.org/x",
        "https://api.springernature.com/meta", "https://articlemeta.scielo.org/api", "https://cir.nii.ac.jp/x",
        "https://api.elsevier.com/x", "https://api.wiley.com/x", "https://api.crossref.org/works",
        "https://api.jstage.jst.go.jp/searchapi/do"}) {
      assertThat(t.trusts(URI.create(url))).as(url).isTrue();
    }
    assertThat(t.trusts(URI.create("https://zookeys.pensoft.net/article/1/download/xml/"))).isFalse();
    // the J-STAGE article pages are a journal site under the crawling policy, not a service
    assertThat(t.trusts(URI.create("https://www.jstage.jst.go.jp/article/venus/83/1-2/83_KJ1/_article"))).isFalse();
    assertThat(t.trusts(URI.create("http://localhost:5173/"))).isFalse(); // public-url
  }
}
