package org.catalogueoflife.garrulus.store.work;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class WorkMergerTest {

  private static Work work(String title, String license, String metaLayer, String accessLayer, String state) {
    return new Work(1L, null, null, null, title, null, null, null, null, null, null, null, null, null, license,
        null, null, null, "HARVEST", state, "NONE", null, null, null, Instant.EPOCH, null, null, null, null, null,
        metaLayer, null, accessLayer);
  }

  private static Work work(String title, String license, String metaLayer, String state) {
    return work(title, license, metaLayer, null, state);
  }

  private static Work abs(String text, String textSource, String jats, String jatsSource) {
    return new Work(1L, null, null, null, "T", null, null, null, null, null, null, null, null, null, null, null,
        text, textSource, "HARVEST", "DISCOVERED", "NONE", null, null, null, Instant.EPOCH, null, jats, null, null,
        null, "CROSSREF", jatsSource, null);
  }

  @Test
  void crossrefTitleBeatsOpenalex() {
    var r = WorkMerger.merge(work("Open title", null, "OPENALEX", "DISCOVERED"), work("Crossref title", null, null,
        "DISCOVERED"), Layer.CROSSREF);
    assertThat(r.work().title()).isEqualTo("Crossref title");
    assertThat(r.work().metaLayer()).isEqualTo("CROSSREF");
    assertThat(r.changed()).isTrue();
  }

  @Test
  void oaiOnlyFillsNullsUnderCrossref() {
    Work stored = work("Crossref title", null, "CROSSREF", "DISCOVERED");
    Work in = new Work(null, null, null, null, "OAI title", null, (short) 2020, null, null, null, null, null, null,
        null, null, null, null, null, "HARVEST", "DISCOVERED", "NONE", null, null, null, null, null, null, null,
        null, null, null, null, null);
    var r = WorkMerger.merge(stored, in, Layer.OAI);
    assertThat(r.work().title()).isEqualTo("Crossref title");
    assertThat(r.work().year()).isEqualTo((short) 2020);
    assertThat(r.work().metaLayer()).isEqualTo("CROSSREF");
  }

  @Test
  void openalexLicenceBeatsCrossref() {
    var r = WorkMerger.merge(work("T", "cc-by", "CROSSREF", "DISCOVERED"), work("X", "cc0", null, "DISCOVERED"),
        Layer.OPENALEX);
    assertThat(r.work().license()).isEqualTo("cc0");
    assertThat(r.work().title()).isEqualTo("T");
    assertThat(r.work().metaLayer()).isEqualTo("CROSSREF");
  }

  @Test
  void titleFrozenAfterNaming() {
    for (String state : new String[] {"NAMES_FOUND", "MATCHED", "INDEXED", "NOTIFIED"}) {
      var r = WorkMerger.merge(work("Old", null, "OPENALEX", state), work("New", null, null, "DISCOVERED"),
          Layer.CROSSREF);
      assertThat(r.work().title()).as(state).isEqualTo("Old");
    }
  }

  @Test
  void jatsAbstractNotReplacedByPlain() {
    Work stored = abs("plain from jats", "CROSSREF_JATS", "<jats/>", "CROSSREF");
    var r = WorkMerger.merge(stored, abs("inverted words", "OPENALEX_INVERTED", null, null), Layer.OPENALEX);
    assertThat(r.work().abstractJats()).isEqualTo("<jats/>");
    assertThat(r.work().abstractText()).isEqualTo("plain from jats");
    assertThat(r.changed()).isFalse();
    // a better JATS kind replaces, and its source goes with it
    var r2 = WorkMerger.merge(abs("t", "EUROPEPMC_JATS", "<epmc/>", "EUROPEPMC"),
        abs("c", "CROSSREF_JATS", "<cr/>", "CROSSREF"), Layer.CROSSREF);
    assertThat(r2.work().abstractJats()).isEqualTo("<cr/>");
    assertThat(r2.work().abstractJatsSource()).isEqualTo("CROSSREF");
    // a worse JATS kind does not
    var r3 = WorkMerger.merge(abs("c", "CROSSREF_JATS", "<cr/>", "CROSSREF"),
        abs("t", "EUROPEPMC_JATS", "<epmc/>", "EUROPEPMC"), Layer.EUROPEPMC);
    assertThat(r3.work().abstractJats()).isEqualTo("<cr/>");
    assertThat(r3.work().abstractJatsSource()).isEqualTo("CROSSREF");
    // plain text beats an inverted index
    var r4 = WorkMerger.merge(abs("inv", "OPENALEX_INVERTED", null, null), abs("plain", "PUBLISHER", null, null),
        Layer.OAI);
    assertThat(r4.work().abstractText()).isEqualTo("plain");
    assertThat(r4.work().abstractSource()).isEqualTo("PUBLISHER");
  }

  @Test
  void equalKindReplacesOnlyFromTheSameSource() {
    // OAI JATS and Europe PMC JATS rank the same: the other layer does not flip the stored abstract night after night
    var other = WorkMerger.merge(abs(null, null, "<oai/>", "OAI"), abs(null, null, "<epmc/>", "EUROPEPMC"),
        Layer.EUROPEPMC);
    assertThat(other.work().abstractJats()).isEqualTo("<oai/>");
    assertThat(other.changed()).isFalse();
    // the abstract's own source may correct it
    var same = WorkMerger.merge(abs(null, null, "<oai/>", "OAI"), abs(null, null, "<oai v2/>", "OAI"), Layer.OAI);
    assertThat(same.work().abstractJats()).isEqualTo("<oai v2/>");
    // plain text: OAI against PUBLISHER, both of the plain kind
    var plain = WorkMerger.merge(abs("publisher", "PUBLISHER", null, null), abs("oai", "OAI", null, null), Layer.OAI);
    assertThat(plain.work().abstractText()).isEqualTo("publisher");
    var plainSame = WorkMerger.merge(abs("oai", "OAI", null, null), abs("oai fixed", "OAI", null, null), Layer.OAI);
    assertThat(plainSame.work().abstractText()).isEqualTo("oai fixed");
  }

  @Test
  void emptyNeverReplaces() {
    Work stored = abs("text", "PUBLISHER", "<j/>", "OAI");
    var r = WorkMerger.merge(stored, abs("  ", "CROSSREF_JATS", "", "CROSSREF"), Layer.CROSSREF);
    assertThat(r.work().abstractText()).isEqualTo("text");
    assertThat(r.work().abstractJats()).isEqualTo("<j/>");
    assertThat(r.work().abstractJatsSource()).isEqualTo("OAI");
    Work in = work(null, null, null, "DISCOVERED");
    assertThat(WorkMerger.merge(work("T", "cc0", "OPENALEX", "DISCOVERED"), in, Layer.CROSSREF).work().title())
        .isEqualTo("T");
  }

  @Test
  void originAndStateNeverChange() {
    Work in = new Work(9L, null, null, null, "N", null, null, null, null, null, null, null, null, null, null, null,
        null, null, "BACKFILL", "INDEXED", "FULL", null, null, null, Instant.now(), null, null, null, null, null,
        null, null, null);
    var r = WorkMerger.merge(work("T", null, "OPENALEX", "DISCOVERED"), in, Layer.CROSSREF);
    assertThat(r.work().origin()).isEqualTo("HARVEST");
    assertThat(r.work().state()).isEqualTo("DISCOVERED");
    assertThat(r.work().textLevel()).isEqualTo("NONE");
    assertThat(r.work().firstSeenAt()).isEqualTo(Instant.EPOCH);
    assertThat(r.work().id()).isEqualTo(1L);
  }

  @Test
  void unchangedWhenNothingNew() {
    Work stored = work("T", "cc0", "CROSSREF", "CROSSREF", "DISCOVERED");
    var r = WorkMerger.merge(stored, work("T", "cc0", null, "DISCOVERED"), Layer.CROSSREF);
    assertThat(r.changed()).isFalse();
    assertThat(r.work()).isEqualTo(stored);
  }

  private static Work authors(String json) {
    return new Work(1L, null, null, null, "T", null, null, null, null, null, json, null, null, null, null, null, null,
        null, "HARVEST", "DISCOVERED", "NONE", null, null, null, Instant.EPOCH, null, null, null, null, null,
        "CROSSREF", null, null);
  }

  /** Every work Crossref or OpenAlex sent again counted as changed: the column gives its JSON back in jsonb's spelling. */
  @Test
  void theSameAuthorsInAnotherJsonSpellingAreNoChange() {
    Work stored = authors("[{\"name\": \"A. Doe\", \"orcid\": null}]");
    assertThat(WorkMerger.merge(stored, authors("[{\"orcid\":null,\"name\":\"A. Doe\"}]"), Layer.CROSSREF).changed())
        .isFalse();
    var r = WorkMerger.merge(stored, authors("[{\"name\":\"B. Doe\",\"orcid\":null}]"), Layer.CROSSREF);
    assertThat(r.changed()).isTrue();
    assertThat(r.work().authors()).contains("B. Doe");
  }

  @Test
  void crossrefLicenceDoesNotOverwriteOpenalexLicenceOnCrossrefOwnedWork() {
    Work stored = work("T", "openalex-licence", "CROSSREF", "OPENALEX", "DISCOVERED");
    var r = WorkMerger.merge(stored, work("T", "crossref-licence", null, "DISCOVERED"), Layer.CROSSREF);
    assertThat(r.work().license()).isEqualTo("openalex-licence");
    assertThat(r.work().accessLayer()).isEqualTo("OPENALEX");
    assertThat(r.work().metaLayer()).isEqualTo("CROSSREF");
  }

  @Test
  void accessOwnerTrackedSeparately() {
    // an OpenAlex-owned work: Crossref wins biblio (metaLayer moves) but not access
    Work stored = work("Open", "cc0", "OPENALEX", "OPENALEX", "DISCOVERED");
    var r = WorkMerger.merge(stored, work("Cross", "cc-by", null, "DISCOVERED"), Layer.CROSSREF);
    assertThat(r.work().title()).isEqualTo("Cross");
    assertThat(r.work().metaLayer()).isEqualTo("CROSSREF");
    assertThat(r.work().license()).isEqualTo("cc0");
    assertThat(r.work().accessLayer()).isEqualTo("OPENALEX");
    // OAI (access rank 2) beats an unowned access value and becomes the access owner
    var r2 = WorkMerger.merge(work("T", null, "CROSSREF", "DISCOVERED"), work("T", "cc-by", null, "DISCOVERED"),
        Layer.OAI);
    assertThat(r2.work().license()).isEqualTo("cc-by");
    assertThat(r2.work().accessLayer()).isEqualTo("OAI");
    assertThat(r2.work().metaLayer()).isEqualTo("CROSSREF");
    // a later OpenAlex licence takes over
    var r3 = WorkMerger.merge(r2.work(), work("T", "cc0", null, "DISCOVERED"), Layer.OPENALEX);
    assertThat(r3.work().license()).isEqualTo("cc0");
    assertThat(r3.work().accessLayer()).isEqualTo("OPENALEX");
  }

  @Test
  void abstractOnlyRecordDoesNotClaimBiblioOwner() {
    // an unowned work gets an abstract-only record (e.g. a Crossref JATS abstract): the owner stays open, so a later
    // OpenAlex title still lands
    Work stored = work("Open title", null, null, "DISCOVERED");
    Work in = new Work(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        "text", "CROSSREF_JATS", "HARVEST", "DISCOVERED", "NONE", null, null, null, null, null, "<jats/>", null, null,
        null, null, "CROSSREF", null);
    var r = WorkMerger.merge(stored, in, Layer.CROSSREF);
    assertThat(r.work().abstractJats()).isEqualTo("<jats/>");
    assertThat(r.work().metaLayer()).isNull();
    var r2 = WorkMerger.merge(r.work(), work("Better title", null, null, "DISCOVERED"), Layer.OPENALEX);
    assertThat(r2.work().title()).isEqualTo("Better title");
    assertThat(r2.work().metaLayer()).isEqualTo("OPENALEX");
  }

  @Test
  void openalexTeiFlagFollowsIncomingAndCheckedAtFills() {
    Work stored = new Work(1L, null, null, null, "T", null, null, null, null, null, null, null, null, null, null, null,
        null, null, "HARVEST", "DISCOVERED", "NONE", null, null, null, Instant.EPOCH, null, null, null, true, null,
        "OPENALEX", null, null);
    Work in = new Work(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, "HARVEST", "DISCOVERED", "NONE", null, null, null, null, null, null, null, false,
        Instant.ofEpochSecond(5), null, null, null);
    var r = WorkMerger.merge(stored, in, Layer.OPENALEX);
    assertThat(r.work().openalexHasTei()).isFalse();
    assertThat(r.work().openalexCheckedAt()).isEqualTo(Instant.ofEpochSecond(5));
    // null leaves the flag alone
    assertThat(WorkMerger.merge(stored, work(null, null, null, "DISCOVERED"), Layer.CROSSREF).work().openalexHasTei())
        .isTrue();
  }

  // ---- the FEED abstract ranks below every other source ----

  private static final String ABSTRACT_A = "<jats:p>An abstract from the OAI layer.</jats:p>";
  private static final String ABSTRACT_F = "<jats:p>An abstract from the feed.</jats:p>";

  @Test
  void feedJatsThenOaiJatsOaiWins() {
    Work stored = abs(null, null, ABSTRACT_F, "FEED");
    var r = WorkMerger.merge(stored, abs(null, null, ABSTRACT_A, "OAI"), Layer.OAI);
    assertThat(r.work().abstractJats()).isEqualTo(ABSTRACT_A);
    assertThat(r.work().abstractJatsSource()).isEqualTo("OAI");
    var m = WorkMerger.merge(stored, abs(null, null, ABSTRACT_A, "MAGTECH"), Layer.MAGTECH);
    assertThat(m.work().abstractJatsSource()).isEqualTo("MAGTECH");
    var c = WorkMerger.merge(stored, abs(null, null, ABSTRACT_A, "CROSSREF"), Layer.CROSSREF);
    assertThat(c.work().abstractJatsSource()).isEqualTo("CROSSREF");
  }

  @Test
  void oaiJatsThenFeedJatsOaiStays() {
    var r = WorkMerger.merge(abs(null, null, ABSTRACT_A, "OAI"), abs(null, null, ABSTRACT_F, "FEED"), Layer.FEED);
    assertThat(r.work().abstractJats()).isEqualTo(ABSTRACT_A);
    assertThat(r.work().abstractJatsSource()).isEqualTo("OAI");
    assertThat(r.changed()).isFalse();
  }

  @Test
  void feedJatsRefreshesFromTheFeedItself() {
    var r = WorkMerger.merge(abs(null, null, ABSTRACT_F, "FEED"), abs(null, null, "<jats:p>Newer.</jats:p>", "FEED"),
        Layer.FEED);
    assertThat(r.work().abstractJats()).isEqualTo("<jats:p>Newer.</jats:p>");
  }

  @Test
  void openalexPlainThenFeedJatsStoresNoFeedJats() {
    Work openalex = abs("The OpenAlex abstract.", "OPENALEX_INVERTED", null, null);
    var r = WorkMerger.merge(openalex, abs(null, null, ABSTRACT_F, "FEED"), Layer.FEED);
    assertThat(r.work().abstractJats()).isNull();
    assertThat(r.work().abstractJatsSource()).isNull();
    assertThat(r.work().abstractText()).isEqualTo("The OpenAlex abstract.");
    assertThat(r.changed()).isFalse();
    assertThat(WorkUpsert.effectiveAbstract(r.work())).isEqualTo("The OpenAlex abstract.");
  }

  @Test
  void feedJatsThenOpenalexPlainClearsTheFeedJats() {
    Work feed = abs(null, null, ABSTRACT_F, "FEED");
    var r = WorkMerger.merge(feed, abs("The OpenAlex abstract.", "OPENALEX_INVERTED", null, null), Layer.OPENALEX);
    assertThat(r.work().abstractText()).isEqualTo("The OpenAlex abstract.");
    assertThat(r.work().abstractSource()).isEqualTo("OPENALEX_INVERTED");
    assertThat(r.work().abstractJats()).isNull();
    assertThat(r.work().abstractJatsSource()).isNull();
    assertThat(r.changed()).isTrue();
  }

  @Test
  void aFeedJatsAloneStaysAndOtherJatsKeepsPlainText() {
    Work alone = abs(null, null, ABSTRACT_F, "FEED");
    assertThat(WorkUpsert.effectiveAbstract(alone)).isEqualTo(ABSTRACT_F);
    assertThat(WorkMerger.merge(alone, abs(null, null, ABSTRACT_F, "FEED"), Layer.FEED).work().abstractJats())
        .isEqualTo(ABSTRACT_F);
    // JATS of another source next to plain text is the normal case and is kept
    Work oai = abs("The OpenAlex abstract.", "OPENALEX_INVERTED", ABSTRACT_A, "OAI");
    var r = WorkMerger.merge(oai, abs(null, null, ABSTRACT_F, "FEED"), Layer.FEED);
    assertThat(r.work().abstractJats()).isEqualTo(ABSTRACT_A);
    assertThat(r.work().abstractJatsSource()).isEqualTo("OAI");
  }

  @Test
  void zenodoJatsReplacesFeedJats() {
    var r = WorkMerger.merge(abs(null, null, ABSTRACT_F, "FEED"), abs(null, null, ABSTRACT_A, "ZENODO"), Layer.ZENODO);
    assertThat(r.work().abstractJats()).isEqualTo(ABSTRACT_A);
    assertThat(r.work().abstractJatsSource()).isEqualTo("ZENODO");
    var back = WorkMerger.merge(abs(null, null, ABSTRACT_A, "ZENODO"), abs(null, null, ABSTRACT_F, "FEED"), Layer.FEED);
    assertThat(back.work().abstractJats()).isEqualTo(ABSTRACT_A);
    assertThat(back.work().abstractJatsSource()).isEqualTo("ZENODO");
    assertThat(back.changed()).isFalse();
    for (String src : new String[] {"DATACITE", "JSTAGE"}) {
      assertThat(WorkMerger.merge(abs(null, null, ABSTRACT_F, "FEED"), abs(null, null, ABSTRACT_A, src), Layer.valueOf(src))
          .work().abstractJatsSource()).isEqualTo(src);
    }
  }
}
