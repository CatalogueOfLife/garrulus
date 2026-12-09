package org.catalogueoflife.garrulus.indexer.route;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.PatternSyntaxException;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.layer.blr.ZenodoClient;
import org.catalogueoflife.garrulus.indexer.layer.datacite.DataCiteLayer;
import org.catalogueoflife.garrulus.indexer.layer.jstage.JStageLayer;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Every row of {@code routes-seed.tsv} is a route its layer accepts: the indexer's own rules (the ones that
 * {@code VERIFY_ROUTE} and the harvests apply before any request), valid ISSNs, a known layer and one row per ISSN and
 * layer. The web admin check is stricter in places and lives in another module.
 */
class SeedRoutesFileTest {

  private static final Set<String> LAYERS =
      Set.of("OAI", "MAGTECH", "EUROPEPMC", "FEED", "ZENODO", "DATACITE", "JSTAGE");

  private static List<SeedRoutesHandler.Entry> entries() throws Exception {
    return SeedRoutesHandler.read();
  }

  private static String text(JsonNode cfg, String key) {
    String v = cfg.path(key).asString("").strip();
    return v.isEmpty() ? null : v;
  }

  private static String publicHttps(String url) {
    URI uri = URI.create(url);
    if (!"https".equals(uri.getScheme()) || uri.getHost() == null || !uri.getHost().contains(".")) {
      return "not an https URL with a host: " + url;
    }
    return null;
  }

  /** What the indexer's own rules say against the row's config, or null. */
  static String problem(SeedRoutesHandler.Entry e) {
    JsonNode cfg = FinderJson.mapper().readTree(e.config());
    switch (e.layer()) {
      case "OAI": {
        String base = text(cfg, "base");
        if (base == null) return "no base";
        String bad = publicHttps(base);
        if (bad != null) return bad;
        String filter = text(cfg, "sourceFilter");
        if (filter != null) {
          try {
            OaiLayer.sourceFilter(cfg);
          } catch (PatternSyntaxException x) {
            return "sourceFilter does not compile";
          }
          if ("jats".equals(text(cfg, "prefix"))) return "sourceFilter with prefix jats";
          if (text(cfg, "set") != null) return "sourceFilter next to a set";
        } else if (text(cfg, "set") == null && !cfg.path("issns").isArray()) {
          return "no set, no sourceFilter and no issns: every record of the endpoint would be taken";
        }
        return null;
      }
      case "MAGTECH":
        return text(cfg, "site") == null || text(cfg, "issn") == null ? "site and issn are needed" : null;
      case "FEED":
        return text(cfg, "url") == null ? "no url" : publicHttps(text(cfg, "url"));
      case "ZENODO": {
        String community = text(cfg, "community");
        String title = text(cfg, "journalTitle");
        if (community == null && title == null) return "community or journalTitle is needed";
        if (community != null && !ZenodoClient.validCommunity(community)) return "invalid community " + community;
        if (title != null && title.length() > 200) return "journalTitle is too long";
        return null;
      }
      case "DATACITE":
        return DataCiteLayer.problem(cfg);
      case "JSTAGE":
        return JStageLayer.problem(cfg);
      default:
        return null;
    }
  }

  @Test
  void everyRowIsAValidRouteOfAKnownLayer() throws Exception {
    assertThat(entries()).isNotEmpty().allSatisfy(e -> {
      assertThat(e.layer()).as("layer of %s", e).isIn(LAYERS);
      assertThat(e.issns()).as("issns of %s", e).isNotEmpty()
          .allSatisfy(i -> assertThat(Issn.normalise(i)).as("ISSN %s", i).isEqualTo(i));
      assertThat(problem(e)).as("config of %s", e).isNull();
    });
  }

  @Test
  void noIssnHasTwoRoutesOfTheSameLayer() throws Exception {
    Set<String> seen = new HashSet<>();
    for (SeedRoutesHandler.Entry e : entries()) {
      for (String issn : e.issns()) {
        assertThat(seen.add(issn + " " + e.layer())).as("%s has a second %s route", issn, e.layer()).isTrue();
      }
    }
  }

  @Test
  void theValidatorCatchesWhatItShould() {
    assertThat(problem(new SeedRoutesHandler.Entry(List.of("1234-5679"), "ZENODO", "{\"community\":\"No Such!\"}")))
        .isNotNull();
    assertThat(problem(new SeedRoutesHandler.Entry(List.of("1234-5679"), "JSTAGE", "{\"cdjournal\":\"\"}"))).isNotNull();
    assertThat(problem(new SeedRoutesHandler.Entry(List.of("1234-5679"), "DATACITE", "{\"prefix\":\"x\"}"))).isNotNull();
    assertThat(problem(new SeedRoutesHandler.Entry(List.of("1234-5679"), "OAI",
        "{\"base\":\"https://a.example.org/oai\",\"sourceFilter\":\"([\"}"))).isNotNull();
    assertThat(problem(new SeedRoutesHandler.Entry(List.of("1234-5679"), "OAI",
        "{\"base\":\"https://a.example.org/oai\",\"prefix\":\"jats\",\"sourceFilter\":\"^A\"}"))).isNotNull();
    assertThat(problem(new SeedRoutesHandler.Entry(List.of("1234-5679"), "FEED", "{\"url\":\"ftp://a.example.org/x\"}")))
        .isNotNull();
  }

  @Test
  void theResearchRoutesArePresent() throws Exception {
    List<SeedRoutesHandler.Entry> all = entries();
    assertThat(all).filteredOn(e -> e.layer().equals("ZENODO")).hasSize(11);
    assertThat(all).filteredOn(e -> e.layer().equals("DATACITE")).hasSize(4);
    assertThat(all).filteredOn(e -> e.layer().equals("JSTAGE")).hasSize(6);
    assertThat(all).filteredOn(e -> e.layer().equals("FEED")).hasSize(6);
    assertThat(all).filteredOn(e -> e.layer().equals("OAI")).extracting(SeedRoutesHandler.Entry::config)
        .anyMatch(c -> c.contains("\"sourceFilter\":\"^Cainozoic Research\\\\b\""))
        .anyMatch(c -> c.contains("\"sourceFilter\":\"^Gorteria\\\\b\""))
        .anyMatch(c -> c.contains("publication:taxrpt"))
        .anyMatch(c -> c.contains("publication:biolmongol"));
  }
}
