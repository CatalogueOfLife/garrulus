package org.catalogueoflife.garrulus.indexer.licence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.licence.WorkLicence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorkLicencesTest {

  private static final Instant T = Instant.parse("2026-12-01T00:00:00Z");
  private static final String KAMNIRO = "https://kamniro.elpub.ru/jour/about/editorialPolicies#openAccessPolicy";

  @BeforeEach
  void pages() {
    LicencePolicy.setPages(Map.of("kamniro.elpub.ru/jour/about/editorialpolicies",
        new LicencePolicy.PageState("boai", true)));
  }

  @AfterEach
  void noPages() {
    LicencePolicy.setPages(Map.of());
  }

  private static List<WorkLicence> rows(Object... layerValueSeen) {
    List<WorkLicence> out = new ArrayList<>();
    for (int i = 0; i < layerValueSeen.length; i += 3) {
      out.add(new WorkLicence(1, (String) layerValueSeen[i], (short) i, i, (String) layerValueSeen[i + 1],
          (Instant) layerValueSeen[i + 2]));
    }
    return out;
  }

  @Test
  void theBestRankedLayerWithALicenceWins() {
    assertThat(WorkLicences.recompute(rows("CROSSREF", "http://creativecommons.org/licenses/by-nc/4.0/", T,
        "OPENALEX", "cc-by", T), null, "OPENALEX")).isEqualTo("cc-by");
  }

  @Test
  void aSuspendedPageGivesNothing() {
    assertThat(WorkLicences.recompute(rows("CROSSREF", KAMNIRO, T), "boai", "CROSSREF")).isNull();
  }

  @Test
  void theAccessLayerWithoutValuesKeepsItsLicence() {
    assertThat(WorkLicences.recompute(List.of(), "cc-by", "OAI")).isEqualTo("cc-by");
    // Crossref (rank 1) gives nothing now; OAI (rank 2) has no values: its stored licence stays
    assertThat(WorkLicences.recompute(rows("CROSSREF", KAMNIRO, T), "cc-by-sa", "OAI")).isEqualTo("cc-by-sa");
  }

  @Test
  void theLaterOfEqualRanksWins() {
    assertThat(WorkLicences.recompute(rows("OAI", "CC BY 4.0", T, "MAGTECH", "https://creativecommons.org/licenses/by-sa/4.0/",
        T.plusSeconds(60)), null, null)).isEqualTo("cc-by-sa");
    assertThat(WorkLicences.recompute(rows("OAI", "CC BY 4.0", T.plusSeconds(60), "MAGTECH",
        "https://creativecommons.org/licenses/by-sa/4.0/", T), null, null)).isEqualTo("cc-by");
  }

  @Test
  void aLicenceOfNoKnownLayerIsKeptWhenNoValueGivesOne() {
    // a work whose licence came from no recorded layer keeps it rather than lose its full text to a guess
    assertThat(WorkLicences.recompute(rows("CROSSREF", "https://www.elsevier.com/tdm/userlicense/1.0/", T), "cc-by",
        null)).isEqualTo("cc-by");
    assertThat(WorkLicences.recompute(rows("CROSSREF", "http://creativecommons.org/licenses/by-nc/4.0/", T), "cc-by",
        null)).isEqualTo("cc-by-nc");
  }

  @Test
  void aLicenceTheChangedValueGaveIsNotKeptByTheFallback() {
    // the work's boai came from the page (via Crossref); OpenAlex, its access layer, never had a licence
    assertThat(WorkLicences.recompute(rows("CROSSREF", KAMNIRO, T), "boai", "OPENALEX", "boai")).isNull();
    assertThat(WorkLicences.recompute(rows("CROSSREF", KAMNIRO, T), "boai", null, "boai")).isNull();
    // a licence other than the replaced reading is still the access layer's
    assertThat(WorkLicences.recompute(rows("CROSSREF", KAMNIRO, T), "cc-by", "OPENALEX", "boai")).isEqualTo("cc-by");
  }

  @Test
  void nothingMapsNothing() {
    assertThat(WorkLicences.recompute(rows("CROSSREF", "https://www.elsevier.com/tdm/userlicense/1.0/", T), null,
        "CROSSREF")).isNull();
  }
}
