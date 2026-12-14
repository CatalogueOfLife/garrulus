package org.catalogueoflife.garrulus.indexer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

class ServiceCatalogTest {

  static MockEnvironment env() {
    MockEnvironment env = new MockEnvironment();
    ConfigurationPropertySources.attach(env); // Spring Boot does this for the real environment
    return env;
  }

  static Service find(List<Service> services, String id) {
    return services.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null);
  }

  @Test
  void theIdConverterIsLeftOutWhenSwitchedOff() {
    org.springframework.mock.env.MockEnvironment e = env();
    e.setProperty("garrulus.ncbi.idconv.enabled", "false");
    assertThat(ids(ServiceCatalog.build(e))).doesNotContain("NCBI_IDCONV");
    Service ncbi = find(ServiceCatalog.build(env()), "NCBI_IDCONV");
    assertThat(ncbi.testUrl()).isEqualTo(URI.create("https://pmc.ncbi.nlm.nih.gov/tools/idconv/api/v1/articles/"
        + "?ids=10.1093/nar/gks1195&idtype=doi&format=json&tool=garrulus"));
  }

  @Test
  void elasticsearchUsesTheFirstSearchUrl() {
    assertThat(ids(ServiceCatalog.build(env()))).doesNotContain("ELASTICSEARCH");
    Service es = find(ServiceCatalog.build(env().withProperty("garrulus.search.es-urls", "http://a:9200,http://b:9200")),
        "ELASTICSEARCH");
    assertThat(es.baseUrl()).isEqualTo(URI.create("http://a:9200"));
    assertThat(es.authorities()).containsExactly("http://a:9200");
    assertThat(es.testUrl()).isEqualTo(URI.create("http://a:9200/_cluster/health"));
    assertThat(es.unknownHostIsOutage()).isFalse();
  }

  @Test
  void elasticsearchIsHeldShortByTheApplicationYml() throws java.io.IOException {
    MockEnvironment env = env();
    var loader = new org.springframework.boot.env.YamlPropertySourceLoader();
    for (var source : loader.load("application", new org.springframework.core.io.ClassPathResource("application.yml"))) {
      env.getPropertySources().addLast(source);
    }
    Service es = find(ServiceCatalog.build(env), "ELASTICSEARCH");
    assertThat(es.hold()).isEqualTo(Duration.ofSeconds(30));
    assertThat(find(ServiceCatalog.build(env), "CROSSREF").hold()).isEqualTo(Duration.ofMinutes(10));
    List<String> ignored = new java.util.ArrayList<>();
    ServiceCatalog.holds(env, ignored);
    assertThat(ignored).isEmpty();
  }

  static List<String> ids(List<Service> services) {
    return services.stream().map(Service::id).toList();
  }

  @Test
  void defaultsGiveTheExternalServices() {
    List<Service> services = ServiceCatalog.build(env());
    assertThat(ids(services)).containsExactly("OPENALEX", "OPENALEX_CONTENT", "OPENALEX_SNAPSHOT", "CROSSREF",
        "EUROPEPMC", "PMC", "NCBI_IDCONV", "DATACITE", "ZENODO", "JSTAGE", "CLB", "COL_DOWNLOAD", "DOAJ", "PLAZI", "ISSN",
        "PKP_BEACON", "WIKIDATA", "IPNI", "BIODIVERSITY_PMC", "SCIELO");
    assertThat(ids(services)).doesNotContain("CLB_MATCH", "GROBID", "SPRINGER", "CINII", "ELSEVIER", "WILEY",
        "GNFINDER", "FINDER", "LIBRETRANSLATE");

    Service crossref = find(services, "CROSSREF");
    assertThat(crossref.name()).isEqualTo("Crossref");
    assertThat(crossref.baseUrl()).isEqualTo(URI.create("https://api.crossref.org"));
    assertThat(crossref.authorities()).containsExactly("https://api.crossref.org:443");
    assertThat(crossref.testUrl()).isEqualTo(URI.create("https://api.crossref.org/works?rows=0"));
    assertThat(crossref.hold()).isEqualTo(Duration.ofMinutes(10));

    assertThat(find(services, "EUROPEPMC").testUrl()).isEqualTo(URI.create(
        "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=DOI:%2210.3897/zookeys.1%22&format=json&pageSize=1"));
    assertThat(find(services, "CLB").testUrl()).isEqualTo(URI.create("https://api.checklistbank.org/dataset/3LXR"));
    assertThat(find(services, "OPENALEX").testUrl()).isEqualTo(URI.create("https://api.openalex.org/"));
    assertThat(find(services, "OPENALEX_SNAPSHOT").testUrl())
        .isEqualTo(URI.create("https://openalex.s3.amazonaws.com/data/works/manifest"));
    assertThat(find(services, "DOAJ").testUrl())
        .isEqualTo(URI.create("https://doaj.org/api/v4/search/journals/issn%3A0000-0000"));
    assertThat(find(services, "COL_DOWNLOAD").testUrl()).isEqualTo(URI.create("https://download.checklistbank.org/"));
    assertThat(find(services, "PKP_BEACON").testUrl()).isEqualTo(URI.create("https://dataverse.harvard.edu/"));
    assertThat(find(services, "DATACITE").testUrl()).isEqualTo(URI.create("https://api.datacite.org/heartbeat"));
    assertThat(find(services, "ZENODO").testUrl()).isEqualTo(URI.create("https://zenodo.org/api/records?size=1"));
  }

  @Test
  void optionalServicesWithTheirSettings() {
    MockEnvironment env = env().withProperty("garrulus.clb.match-base-url", "http://localhost:18100")
        .withProperty("garrulus.content.topup.springer.api-key", "k")
        .withProperty("garrulus.content.topup.cinii.app-id", "a")
        .withProperty("garrulus.content.institutional.enabled", "true")
        .withProperty("garrulus.content.institutional.publishers", "ELSEVIER,WILEY")
        .withProperty("garrulus.finder.dictionary", "/data/dictionary-1.bin")
        .withProperty("garrulus.content.pdf.grobid-url", "http://localhost:8070")
        .withProperty("garrulus.translation.url", "http://127.0.0.1:5055/");
    List<Service> services = ServiceCatalog.build(env);
    assertThat(ids(services)).contains("CLB_MATCH", "SPRINGER", "CINII", "ELSEVIER", "WILEY", "GNFINDER", "GROBID",
        "LIBRETRANSLATE").doesNotContain("FINDER", "GROBID_INSTITUTIONAL");
    assertThat(find(services, "CLB_MATCH").testUrl()).isEqualTo(URI.create("http://localhost:18100/dataset"));
    assertThat(find(services, "CLB_MATCH").authorities()).containsExactly("http://localhost:18100");
    assertThat(find(services, "GNFINDER").testUrl()).isEqualTo(URI.create("http://localhost:8778/api/v1/ping"));
    assertThat(find(services, "GROBID").testUrl()).isEqualTo(URI.create("http://localhost:8070/api/isalive"));
    assertThat(find(services, "LIBRETRANSLATE").testUrl()).isEqualTo(URI.create("http://127.0.0.1:5055/languages"));
    assertThat(find(services, "SPRINGER").testUrl()).isEqualTo(URI.create("https://api.springernature.com/"));
    // the table's order
    assertThat(ids(services).indexOf("GNFINDER")).isLessThan(ids(services).indexOf("GROBID"));
    assertThat(ids(services).indexOf("CLB")).isLessThan(ids(services).indexOf("CLB_MATCH"));
  }

  @Test
  void institutionalPublishersOnlyWhenAllowed() {
    List<Service> one = ServiceCatalog.build(env().withProperty("garrulus.content.institutional.enabled", "true")
        .withProperty("garrulus.content.institutional.publishers", " elsevier ,"));
    assertThat(ids(one)).contains("ELSEVIER").doesNotContain("WILEY");
    assertThat(ids(ServiceCatalog.build(env().withProperty("garrulus.content.institutional.enabled", "true"))))
        .doesNotContain("ELSEVIER", "WILEY"); // an empty allow-list
    assertThat(ids(ServiceCatalog.build(env().withProperty("garrulus.content.institutional.enabled", "false")
        .withProperty("garrulus.content.institutional.publishers", "ELSEVIER,WILEY"))))
        .doesNotContain("ELSEVIER", "WILEY"); // switched off
  }

  @Test
  void gnfinderOnlyWithTheFinderInProcess() {
    assertThat(ids(ServiceCatalog.build(env().withProperty("garrulus.finder.dictionary-dir", "/data/dict")
        .withProperty("garrulus.finder.gnfinder-url", "http://gn.lan:9000")))).contains("GNFINDER");
    assertThat(find(ServiceCatalog.build(env().withProperty("garrulus.finder.dictionary-dir", "/data/dict")
        .withProperty("garrulus.finder.gnfinder-url", "http://gn.lan:9000")), "GNFINDER").authorities())
        .containsExactly("http://gn.lan:9000");
    // a remote finder service: no gnfinder of ours
    List<Service> remote = ServiceCatalog.build(env().withProperty("garrulus.finder.dictionary", "/d.bin")
        .withProperty("garrulus.finder.url", "http://localhost:8095"));
    assertThat(ids(remote)).contains("FINDER").doesNotContain("GNFINDER");
    assertThat(find(remote, "FINDER").testUrl()).isEqualTo(URI.create("http://localhost:8095/v1/info"));
    // no finder at all
    assertThat(ids(ServiceCatalog.build(env().withProperty("garrulus.finder.dictionary", " "))))
        .doesNotContain("GNFINDER", "FINDER");
  }

  @Test
  void europepmcHoldOverride() {
    MockEnvironment env = env().withProperty("garrulus.services.europepmc.hold", "30m")
        .withProperty("garrulus.services.hold", "5m")
        .withProperty("garrulus.services.clb-match.hold", "1m")
        .withProperty("garrulus.clb.match-base-url", "http://localhost:18100");
    List<Service> services = ServiceCatalog.build(env);
    assertThat(find(services, "EUROPEPMC").hold()).isEqualTo(Duration.ofMinutes(30));
    assertThat(find(services, "CROSSREF").hold()).isEqualTo(Duration.ofMinutes(5));
    assertThat(find(services, "CLB_MATCH").hold()).isEqualTo(Duration.ofMinutes(1));
  }

  @Test
  void holdOverrideFromTheEnvironmentVariable() {
    StandardEnvironment env = new StandardEnvironment();
    env.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
        new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            Map.of("GARRULUS_SERVICES_EUROPEPMC_HOLD", "30m", "GARRULUS_SERVICES_CLB_MATCH_HOLD", "2m",
                "GARRULUS_CLB_MATCH_BASE_URL", "http://localhost:18100")));
    env.getPropertySources().addLast(new org.springframework.core.env.MapPropertySource("yml",
        Map.of("garrulus.clb.match-base-url", "${GARRULUS_CLB_MATCH_BASE_URL:}")));
    ConfigurationPropertySources.attach(env);
    List<Service> services = ServiceCatalog.build(env);
    assertThat(find(services, "EUROPEPMC").hold()).isEqualTo(Duration.ofMinutes(30));
    assertThat(find(services, "CLB_MATCH").hold()).isEqualTo(Duration.ofMinutes(2));
  }

  @Test
  void ownSettingsFromEnvironmentVariablesAreNoServiceIds() {
    StandardEnvironment env = new StandardEnvironment();
    env.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
        new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            Map.of("GARRULUS_SERVICES_FAIL_FAST", "false", "GARRULUS_SERVICES_TEST_POLL", "5s",
                "GARRULUS_SERVICES_HOLD", "10m", "GARRULUS_SERVICES_FAILURES", "3",
                "GARRULUS_SERVICES_NOSUCH_HOLD", "1m")));
    ConfigurationPropertySources.attach(env);
    List<String> ignored = new java.util.ArrayList<>();
    ServiceCatalog.holds(env, ignored);
    assertThat(ignored).containsExactly("nosuch.hold"); // only the unknown id is reported
  }

  @Test
  void aServiceWhoseFirstAuthorityIsTakenKeepsItsOwnUrl() {
    // Plazi's discovery URL on the CLB authority (a dev setup): CLB keeps it, Plazi keeps only its links URL
    List<Service> services = ServiceCatalog.build(env()
        .withProperty("garrulus.clb.base-url", "http://localhost:18100")
        .withProperty("garrulus.discovery.plazi.base-url", "http://localhost:18100/stats"));
    Service plazi = find(services, "PLAZI");
    assertThat(plazi.authorities()).containsExactly("https://tb.plazi.org:443");
    assertThat(plazi.baseUrl()).isEqualTo(URI.create("https://tb.plazi.org/GgServer/srsStats/stats"));
    assertThat(plazi.testUrl()).isEqualTo(URI.create("https://tb.plazi.org/"));
    assertThat(plazi.unknownHostIsOutage()).isTrue();

    // the other way round: the API host's URL is the one taken, the kept one is no API host
    Service local = find(ServiceCatalog.build(env()
        .withProperty("garrulus.links.plazi.base-url", "http://plazi.lan:8080/stats")
        .withProperty("garrulus.clb.base-url", "https://tb.plazi.org")), "PLAZI");
    assertThat(local.authorities()).containsExactly("http://plazi.lan:8080");
    assertThat(local.baseUrl()).isEqualTo(URI.create("http://plazi.lan:8080/stats"));
    assertThat(local.unknownHostIsOutage()).isFalse();
  }

  @Test
  void sharedAuthorityKeepsTheFirst() {
    List<Service> services = ServiceCatalog.build(env());
    assertThat(ids(services).stream().filter("PLAZI"::equals)).hasSize(1);
    Service plazi = find(services, "PLAZI");
    assertThat(plazi.authorities()).containsExactly("https://tb.plazi.org:443");
    assertThat(plazi.testUrl()).isEqualTo(URI.create("https://tb.plazi.org/"));

    // the two Plazi URLs on two hosts: one service with both
    Service two = find(ServiceCatalog.build(env().withProperty("garrulus.links.plazi.base-url",
        "http://plazi.lan:8080/stats")), "PLAZI");
    assertThat(two.authorities()).containsExactlyInAnyOrder("https://tb.plazi.org:443", "http://plazi.lan:8080");

    // GROBID for Wiley on the same GROBID: one service
    List<Service> grobid = ServiceCatalog.build(env().withProperty("garrulus.content.pdf.grobid-url",
        "http://localhost:8070").withProperty("garrulus.content.institutional.grobid-url", "http://LOCALHOST:8070/"));
    assertThat(ids(grobid)).contains("GROBID").doesNotContain("GROBID_INSTITUTIONAL");
    List<Service> grobids = ServiceCatalog.build(env().withProperty("garrulus.content.pdf.grobid-url",
        "http://localhost:8070").withProperty("garrulus.content.institutional.grobid-url", "http://localhost:8071"));
    assertThat(ids(grobids)).contains("GROBID", "GROBID_INSTITUTIONAL");

    // a dev setup with the match bundle on the CLB authority: the first (CLB) wins
    List<Service> clb = ServiceCatalog.build(env().withProperty("garrulus.clb.base-url", "http://localhost:18100")
        .withProperty("garrulus.clb.match-base-url", "http://localhost:18100/"));
    assertThat(ids(clb)).contains("CLB").doesNotContain("CLB_MATCH");
  }

  @Test
  void unknownOverrideIsIgnored() {
    MockEnvironment env = env().withProperty("garrulus.services.nosuch.hold", "1m")
        .withProperty("garrulus.services.failures", "4").withProperty("garrulus.services.fail-fast", "false")
        .withProperty("garrulus.services.test-poll", "5s");
    List<Service> services = ServiceCatalog.build(env);
    assertThat(services).isNotEmpty().allSatisfy(s -> assertThat(s.hold()).isEqualTo(Duration.ofMinutes(10)));
  }

  @Test
  void aBlankOrBrokenPropertyLeavesTheServiceOut() {
    List<Service> services = ServiceCatalog.build(env().withProperty("garrulus.zenodo.base-url", "")
        .withProperty("garrulus.links.ipni.base-url", "::bad"));
    assertThat(ids(services)).doesNotContain("ZENODO", "IPNI").contains("CROSSREF");
  }

  @Test
  void europepmcHostIsAnApiHost() {
    MockEnvironment env = env().withProperty("garrulus.content.pdf.grobid-url", "http://localhost:8070");
    List<Service> services = ServiceCatalog.build(env);
    assertThat(find(services, "EUROPEPMC").unknownHostIsOutage()).isTrue();
    assertThat(find(services, "CROSSREF").unknownHostIsOutage()).isTrue();
    assertThat(find(services, "PLAZI").unknownHostIsOutage()).isTrue();
    assertThat(find(services, "DATACITE").unknownHostIsOutage()).isFalse();
    assertThat(find(services, "GROBID").unknownHostIsOutage()).isFalse();
  }
}
