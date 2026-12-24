package org.catalogueoflife.garrulus.indexer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.http.HttpClient;
import java.time.Duration;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.http.HostRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TrustedAuthorities;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.net.PublicHost;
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
    MockEnvironment polite = new MockEnvironment().withProperty("garrulus.crossref.mailto", "contact");
    assertThat(HarvestConfig.intervals(polite)).isEqualTo(PoliteHttp.defaultIntervals());
  }

  /** Crossref's limits (2026): polite pool 3 list requests a second and 3 at once, public pool 1 and 1. */
  @Test
  void crossrefIsAskedWithinTheLimitsOfItsPool() {
    MockEnvironment polite = new MockEnvironment().withProperty("garrulus.crossref.mailto", "contact");
    MockEnvironment anonymous = new MockEnvironment().withProperty("garrulus.crossref.mailto", " ");
    assertThat(HarvestConfig.crossrefInFlight(Map.of("zobodat.at", 1), polite))
        .containsEntry("api.crossref.org", 3).containsEntry("zobodat.at", 1);
    assertThat(HarvestConfig.crossrefInFlight(Map.of(), anonymous)).containsEntry("api.crossref.org", 1);
    assertThat(HarvestConfig.intervals(polite)).containsEntry("api.crossref.org", Duration.ofMillis(350));
    assertThat(HarvestConfig.intervals(anonymous)).containsEntry("api.crossref.org", Duration.ofSeconds(1));
    // the configuration wins
    assertThat(HarvestConfig.crossrefInFlight(HarvestConfig.maxInFlight("api.crossref.org=2"), polite))
        .containsEntry("api.crossref.org", 2);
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

  /** A host is read as its limiter key: www.zobodat.at=1 limits zobodat.at, a Pensoft journal host *.pensoft.net. */
  @Test
  void maxInFlightKeysAreLimiterKeys() {
    assertThat(HarvestConfig.maxInFlight("www.zobodat.at=1, zookeys.pensoft.net=3"))
        .containsEntry("zobodat.at", 1).containsEntry("*.pensoft.net", 3).hasSize(2);
  }

  /** ZOBODAT's one request at a time does not depend on a variable that may be forgotten. */
  @Test
  void zobodatIsOneAtATimeWhileTheSwitchIsOn() {
    assertThat(HarvestConfig.maxInFlight("", true)).containsEntry("zobodat.at", 1).hasSize(1);
    assertThat(HarvestConfig.maxInFlight("zobodat.at=4, doaj.org=2", true)).containsEntry("zobodat.at", 1)
        .containsEntry("doaj.org", 2);
    assertThat(HarvestConfig.maxInFlight("", false)).isEmpty();
    // and at least a second between starts
    assertThat(HarvestConfig.zobodatPace(Map.of(), true)).containsEntry("zobodat.at", Duration.ofSeconds(1));
    assertThat(HarvestConfig.zobodatPace(Map.of("zobodat.at", Duration.ofMillis(200)), true))
        .containsEntry("zobodat.at", Duration.ofSeconds(1));
    assertThat(HarvestConfig.zobodatPace(Map.of("zobodat.at", Duration.ofSeconds(3)), true))
        .containsEntry("zobodat.at", Duration.ofSeconds(3));
    assertThat(HarvestConfig.zobodatPace(Map.of(), false)).isEmpty();
    // the PoliteHttp built from them limits every subdomain on the one key
    PoliteHttp http = new PoliteHttp(HarvestConfig.httpClient(), HarvestConfig.zobodatPace(Map.of(), true),
        PoliteHttp.userAgent(), java.time.Clock.systemUTC(), d -> { }, PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES,
        new PublicHost(PublicHost.DNS), TrustedAuthorities.NONE, org.catalogueoflife.garrulus.indexer.http.CrawlPolicy.OFF,
        org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, HarvestConfig.maxInFlight("", true));
    assertThat(http.intervalFor("www.zobodat.at")).isEqualTo(Duration.ofSeconds(1));
  }

  /**
   * While the ZOBODAT switch is off, PoliteHttp refuses zobodat.at and its subdomains before anything is sent (not even a
   * name lookup); with the switch on the request goes its usual way.
   */
  @Test
  void zobodatIsRefusedWhileTheSwitchIsOff() {
    List<String> lookups = new ArrayList<>();
    PublicHost recording = new PublicHost(host -> {
      lookups.add(host);
      throw new java.net.UnknownHostException(host);
    });
    for (boolean on : new boolean[] {false, true}) {
      PoliteHttp http = new PoliteHttp(HarvestConfig.httpClient(), Map.of(), PoliteHttp.userAgent(),
          java.time.Clock.systemUTC(), d -> { }, PoliteHttp.DEFAULT_MAX_RESPONSE_BYTES, recording,
          TrustedAuthorities.NONE, org.catalogueoflife.garrulus.indexer.http.CrawlPolicy.OFF,
          org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, Map.of(),
          org.catalogueoflife.garrulus.indexer.http.challenge.Challenges.NONE,
          HarvestConfig.refusedHosts(new ZobodatProperties(on)));
      for (String url : new String[] {"https://www.zobodat.at/publikation_series.php", "https://zobodat.at/pdf/x.pdf",
          "https://WWW.ZOBODAT.AT./x"}) {
        lookups.clear();
        HttpProblem p = assertThrows(HttpProblem.class, () -> http.get(URI.create(url), Map.of()));
        if (on) {
          assertThat(p).isNotInstanceOf(HostRefused.class); // went its way: the name did not resolve here
          assertThat(lookups).isNotEmpty();
        } else {
          assertThat(p).as(url).isInstanceOf(HostRefused.class);
          assertThat(p.retryable()).isFalse();
          assertThat(lookups).as(url).isEmpty();
          assertThrows(HostRefused.class, () -> http.checkCrawl(URI.create(url)));
        }
      }
      // another host is not refused
      lookups.clear();
      assertThat(assertThrows(HttpProblem.class, () -> http.get(URI.create("https://notzobodat.at/x"), Map.of())))
          .isNotInstanceOf(HostRefused.class);
      assertThat(lookups).isNotEmpty();
    }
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
