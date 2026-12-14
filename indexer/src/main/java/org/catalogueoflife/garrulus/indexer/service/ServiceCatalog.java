package org.catalogueoflife.garrulus.indexer.service;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineFactory;
import org.catalogueoflife.garrulus.indexer.content.institutional.InstitutionalProperties;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;

/**
 * The services of the {@link ServiceRegister}, from the configuration: the external APIs and download hosts the
 * indexer relies on and the local services it calls (gnfinder, a finder service, GROBID, LibreTranslate). Journal
 * sites, OAI repositories, feeds and Pensoft's per-journal hosts are never in it.
 *
 * <p>A service whose property is blank is left out; so are the optional ones that are not in use (the local CLB match
 * bundle, Springer without an API key, CiNii without an app id, Elsevier and Wiley unless the institutional route is
 * on and lists them, gnfinder without the in-process finder). Two services never share an authority: the first in the
 * table keeps it (WARN). Holds: {@code garrulus.services.hold} (10m), per service {@code garrulus.services.<id lower case, _ as ->.hold}.
 */
public final class ServiceCatalog {

  private static final Logger LOG = LoggerFactory.getLogger(ServiceCatalog.class);

  static final String PREFIX = "garrulus.services";
  static final Duration DEFAULT_HOLD = Duration.ofMinutes(10);
  /** Properties under {@link #PREFIX} that are no service ids. */
  private static final Set<String> OWN_KEYS = Set.of("hold", "failures", "fail-fast", "test-poll");
  /** The test request of a service whose test is the root of its host. */
  private static final String ROOT = "ROOT";

  /**
   * A property and its default ({@code application.yml}'s, for an environment without it, e.g. in tests); {@code list}:
   * the value is a comma-separated list of URLs and the first is the service's.
   */
  private record Prop(String key, @Nullable String fallback, boolean list) {
    Prop(String key, @Nullable String fallback) {
      this(key, fallback, false);
    }
  }

  /**
   * @param test {@link #ROOT} for the host's root, else a path (and query) joined to the base URL
   * @param when the service is in the register only when this holds
   * @param blankIsDefault a blank property means its default (gnfinder), not "not used"
   */
  private record Def(String id, String name, List<Prop> props, String test, Predicate<Environment> when,
      boolean blankIsDefault) {
    Def(String id, String name, String key, @Nullable String fallback, String test) {
      this(id, name, List.of(new Prop(key, fallback)), test, env -> true, false);
    }

    Def when(Predicate<Environment> p) {
      return new Def(id, name, props, test, p, blankIsDefault);
    }
  }

  private static final List<Def> TABLE = List.of(
      new Def("OPENALEX", "OpenAlex", "garrulus.openalex.base-url", "https://api.openalex.org", "/"),
      new Def("OPENALEX_CONTENT", "OpenAlex content", "garrulus.openalex.content.base-url",
          "https://content.openalex.org", "/"),
      new Def("OPENALEX_SNAPSHOT", "OpenAlex snapshot", "garrulus.snapshot.base-url",
          "https://openalex.s3.amazonaws.com", "/data/works/manifest"),
      new Def("CROSSREF", "Crossref", "garrulus.crossref.base-url", "https://api.crossref.org", "/works?rows=0"),
      new Def("EUROPEPMC", "Europe PMC", "garrulus.europepmc.base-url",
          "https://www.ebi.ac.uk/europepmc/webservices",
          "/rest/search?query=DOI:%2210.3897/zookeys.1%22&format=json&pageSize=1"),
      new Def("PMC", "PubMed Central (AWS)", "garrulus.pmc.base-url", "https://pmc-oa-opendata.s3.amazonaws.com", "/"),
      new Def("NCBI_IDCONV", "PMC ID Converter (NCBI)", "garrulus.ncbi.idconv.base-url",
          "https://pmc.ncbi.nlm.nih.gov/tools/idconv/api/v1/articles/",
          "/?ids=10.1093/nar/gks1195&idtype=doi&format=json&tool=garrulus")
          .when(env -> !"false".equalsIgnoreCase(env.getProperty("garrulus.ncbi.idconv.enabled", "true").strip())),
      new Def("DATACITE", "DataCite", "garrulus.datacite.base-url", "https://api.datacite.org", "/heartbeat"),
      new Def("ZENODO", "Zenodo", "garrulus.zenodo.base-url", "https://zenodo.org", "/api/records?size=1"),
      new Def("JSTAGE", "J-STAGE", "garrulus.jstage.base-url", "https://api.jstage.jst.go.jp", "/"),
      new Def("CLB", "ChecklistBank", "garrulus.clb.base-url", "https://api.checklistbank.org", "/dataset/3LXR"),
      new Def("CLB_MATCH", "ChecklistBank matching (local)", "garrulus.clb.match-base-url", null, "/dataset"),
      new Def("COL_DOWNLOAD", "COL downloads", "garrulus.finder.xr-zip-url",
          "https://download.checklistbank.org/col/xr_latest_coldp.zip", ROOT),
      new Def("DOAJ", "DOAJ", "garrulus.doaj.base-url", "https://doaj.org/api/v4",
          "/search/journals/issn%3A0000-0000"),
      new Def("PLAZI", "Plazi", List.of(
          new Prop("garrulus.discovery.plazi.base-url", "https://tb.plazi.org/GgServer/srsStats/stats"),
          new Prop("garrulus.links.plazi.base-url", "https://tb.plazi.org/GgServer/srsStats/stats")),
          ROOT, env -> true, false),
      new Def("ISSN", "ISSN International Centre", "garrulus.discovery.issnl.url",
          "https://www.issn.org/wp-content/uploads/2014/03/issnltables.zip", ROOT),
      new Def("PKP_BEACON", "PKP Beacon (Harvard Dataverse)", "garrulus.discovery.pkp-beacon.url",
          "https://dataverse.harvard.edu/api/access/datafile/14084919", ROOT),
      new Def("WIKIDATA", "Wikidata", "garrulus.links.wikidata.base-url", "https://query.wikidata.org/sparql", ROOT),
      new Def("IPNI", "IPNI", "garrulus.links.ipni.base-url", "https://www.ipni.org", "/"),
      new Def("BIODIVERSITY_PMC", "Biodiversity PMC", "garrulus.links.biodiversitypmc.base-url",
          "https://biodiversitypmc.sibils.org", "/"),
      new Def("SPRINGER", "Springer Nature", "garrulus.content.topup.springer.base-url",
          "https://api.springernature.com", ROOT)
          .when(env -> notBlank(env.getProperty("garrulus.content.topup.springer.api-key"))),
      new Def("SCIELO", "SciELO", "garrulus.content.topup.scielo.base-url", "https://articlemeta.scielo.org", "/"),
      new Def("CINII", "CiNii Research", "garrulus.content.topup.cinii.base-url", "https://cir.nii.ac.jp", "/")
          .when(env -> notBlank(env.getProperty("garrulus.content.topup.cinii.app-id"))),
      new Def("ELSEVIER", "Elsevier (institutional)", "garrulus.content.institutional.elsevier.base-url",
          "https://api.elsevier.com", ROOT).when(env -> institutional(env, "ELSEVIER")),
      new Def("WILEY", "Wiley (institutional)", "garrulus.content.institutional.wiley.base-url",
          "https://api.wiley.com", ROOT).when(env -> institutional(env, "WILEY")),
      new Def("GNFINDER", "gnfinder (local)", List.of(new Prop("garrulus.finder.gnfinder-url",
          PipelineFactory.DEFAULT_GNFINDER_URL)), "/api/v1/ping", ServiceCatalog::finderInProcess, true),
      new Def("FINDER", "Finder service (local)", "garrulus.finder.url", null, "/v1/info"),
      new Def("GROBID", "GROBID (local)", "garrulus.content.pdf.grobid-url", null, "/api/isalive"),
      new Def("GROBID_INSTITUTIONAL", "GROBID for Wiley (local)", "garrulus.content.institutional.grobid-url", null,
          "/api/isalive"),
      new Def("LIBRETRANSLATE", "LibreTranslate (local)", "garrulus.translation.url", null, "/languages"),
      // the work search's cluster: the first of the hosts both apps share; no default, so a bare environment has none
      new Def("ELASTICSEARCH", "Elasticsearch (work search)", List.of(new Prop("garrulus.search.es-urls", null, true)),
          "/_cluster/health", env -> true, false));

  private ServiceCatalog() {
  }

  /** The services the configuration gives, in the table's order. */
  public static List<Service> build(Environment env) {
    Duration hold = DurationStyle.detectAndParse(env.getProperty(PREFIX + ".hold", "10m").strip());
    List<String> ignored = new ArrayList<>();
    Map<String, Duration> holds = holds(env, ignored);
    List<Service> out = new ArrayList<>();
    Map<String, String> held = new HashMap<>(); // authority -> service id
    for (Def d : TABLE) {
      if (!d.when().test(env)) continue;
      List<URI> urls = new ArrayList<>();
      for (Prop p : d.props()) {
        URI u = url(env, d, p);
        if (u != null) urls.add(u);
      }
      if (urls.isEmpty()) continue;
      if (d.id().equals("GROBID_INSTITUTIONAL") && "GROBID".equals(held.get(Service.authority(urls.getFirst())))) {
        continue; // Wiley's PDFs go to the same GROBID: one service
      }
      // the URLs whose authority no earlier service holds
      List<URI> kept = new ArrayList<>();
      Set<String> authorities = new LinkedHashSet<>();
      for (URI u : urls) {
        String a = Service.authority(u);
        String owner = held.get(a);
        if (owner != null) {
          LOG.warn("Services {} and {} share {}: it belongs to {}", owner, d.id(), a, owner);
        } else {
          kept.add(u);
          authorities.add(a);
        }
      }
      if (kept.isEmpty()) continue;
      authorities.forEach(a -> held.put(a, d.id()));
      URI base = kept.getFirst();
      boolean apiHost = kept.stream()
          .anyMatch(u -> HarvestOutage.API_HOSTS.contains(u.getHost().toLowerCase(Locale.ROOT)));
      out.add(new Service(d.id(), d.name(), base, authorities, testUrl(base, d.test()),
          holds.getOrDefault(propertyId(d.id()), hold), apiHost));
    }
    return out;
  }

  /** The configured URL of a property: null when blank (unless its blank means the default) or unusable (WARN). */
  private static @Nullable URI url(Environment env, Def d, Prop p) {
    String v = env.getProperty(p.key(), p.fallback() == null ? "" : p.fallback());
    if (p.list()) v = v.split(",", 2)[0];
    if (v.isBlank()) {
      if (!d.blankIsDefault() || p.fallback() == null) return null;
      v = p.fallback();
    }
    try {
      URI u = URI.create(v.strip());
      String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
      if ((scheme.equals("http") || scheme.equals("https")) && u.getHost() != null && Service.authority(u) != null) {
        return u;
      }
    } catch (IllegalArgumentException e) {
      // reported below
    }
    LOG.warn("{}: {} is no http(s) URL with a host, service {} left out of the register", p.key(), v, d.id());
    return null;
  }

  /** {@code <base>} joined to the path, or the root of the base's host. */
  static URI testUrl(URI base, String test) {
    if (test.equals(ROOT)) return URI.create(Service.origin(base) + "/");
    String b = base.toString();
    while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
    return URI.create(b + test);
  }

  /**
   * {@code garrulus.services.<id>.hold}: id (lower case, dashes) → hold. A key that is neither one of the register's own
   * settings nor the hold of a known service, or whose value is no duration, is a WARN and added to {@code ignored}.
   */
  static Map<String, Duration> holds(Environment env, List<String> ignored) {
    Set<String> ids = new HashSet<>();
    for (Def d : TABLE) ids.add(propertyId(d.id()));
    Map<String, Duration> out = new HashMap<>();
    // bound as text, as garrulus.http.min-interval.<host>; environment variables bind with dots:
    // GARRULUS_SERVICES_FAIL_FAST comes as fail.fast, GARRULUS_SERVICES_CLB_MATCH_HOLD as clb.match.hold
    Binder.get(env).bind(PREFIX, Bindable.mapOf(String.class, String.class)).ifBound(m -> m.forEach((key, v) -> {
      String k = key.toLowerCase(Locale.ROOT);
      if (OWN_KEYS.contains(k.replace('.', '-').replace('_', '-'))) return;
      if (!k.endsWith(".hold")) {
        LOG.warn("Unknown property {}.{} ignored", PREFIX, key);
        ignored.add(key);
        return;
      }
      String id = k.substring(0, k.length() - ".hold".length()).replace('.', '-').replace('_', '-');
      if (!ids.contains(id)) {
        LOG.warn("{}.{}: no service {}, ignored", PREFIX, key, id);
        ignored.add(key);
        return;
      }
      try {
        out.put(id, DurationStyle.detectAndParse(v.strip()));
      } catch (IllegalArgumentException e) {
        LOG.warn("{}.{}: {} is no duration, ignored", PREFIX, key, v);
        ignored.add(key);
      }
    }));
    return out;
  }

  /** The id as it appears in properties: lower case, underscores as dashes. */
  static String propertyId(String id) {
    return id.toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** As {@code FinderConfig}: no finder service, and a dictionary or a dictionary directory. */
  private static boolean finderInProcess(Environment env) {
    return !notBlank(env.getProperty("garrulus.finder.url"))
        && (notBlank(env.getProperty("garrulus.finder.dictionary"))
            || notBlank(env.getProperty("garrulus.finder.dictionary-dir")));
  }

  /** The institutional route is on and the publisher is in its allow-list (parsed as the route parses it). */
  private static boolean institutional(Environment env, String publisher) {
    return Boolean.parseBoolean(env.getProperty("garrulus.content.institutional.enabled", "false").strip())
        && InstitutionalProperties.parse(env.getProperty("garrulus.content.institutional.publishers", ""))
            .contains(publisher);
  }

  private static boolean notBlank(@Nullable String s) {
    return s != null && !s.isBlank();
  }
}
