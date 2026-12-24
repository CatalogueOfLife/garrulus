package org.catalogueoflife.garrulus.store.work;

import static org.catalogueoflife.garrulus.store.work.LegacyUpserts.legacyInsertIfNew;
import static org.catalogueoflife.garrulus.store.work.LegacyUpserts.legacyUpsert;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.ident.WorkSightingMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class WorkUpsertIT extends AbstractPostgresIT {

  @Autowired WorkMapper works;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
  @Autowired WorkIdentifierMapper identifiers;
  @Autowired WorkSightingMapper sightings;
  @Autowired org.springframework.transaction.PlatformTransactionManager txManager;

  private static Work work(String openalexId, String doi, String title, String origin) {
    return new Work(null, openalexId, doi, null, title, null, null, null, null, null, null, null, null, null, null,
        null, null, null, origin, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
  }

  @Test
  void insertIfNewInsertsOnlyUnknownWorksAndNeverTouchesExistingOnes() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long live = legacyUpsert(upsert, work("W-live", "10.1/live", "Live title", "LIVE")).id();
    Instant firstSeen = works.get(live).firstSeenAt();

    // same DOI (other spelling), other OpenAlex id; then same OpenAlex id, no DOI
    assertThat(legacyInsertIfNew(upsert, work("W-other", "https://doi.org/10.1/LIVE", "Snapshot title", "BACKFILL"))).isEmpty();
    assertThat(legacyInsertIfNew(upsert, work("W-live", null, "Snapshot title", "BACKFILL"))).isEmpty();
    Work kept = works.get(live);
    assertThat(kept.title()).isEqualTo("Live title");
    assertThat(kept.origin()).isEqualTo("LIVE");
    assertThat(kept.firstSeenAt()).isEqualTo(firstSeen);
    assertThat(works.findByOpenalexId("W-other")).isNull();

    var created = legacyInsertIfNew(upsert, work("W-new", "DOI:10.1/New", "A &amp; <i>B</i>", "BACKFILL"));
    assertThat(created).isPresent();
    Work w = works.get(created.get());
    assertThat(w.doi()).isEqualTo("10.1/new");
    assertThat(w.title()).isEqualTo("A & B");
    assertThat(w.origin()).isEqualTo("BACKFILL");
    assertThat(legacyInsertIfNew(upsert, work("W-new", "10.1/new", "Again", "BACKFILL"))).isEmpty();
  }

  @Test
  void setPmcidWritesOnlyWhenEmpty() {
    long id = legacyUpsert(new WorkUpsert(works, identifiers, sightings), work(null, "10.1/pmcid", "T", "LIVE")).id();
    assertThat(works.setPmcid(id, "PMC1")).isEqualTo(1);
    assertThat(works.setPmcid(id, "PMC2")).isZero();
    assertThat(works.get(id).pmcid()).isEqualTo("PMC1");
  }

  @Test
  void upsertMergesByDoiAndKeepsOriginAndFirstSeen() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    WorkUpsert.UpsertResult first = legacyUpsert(upsert, work(null, "10.3897/ZooKeys.1.2", null, "LIVE"));
    assertThat(first.created()).isTrue();
    Work stored = works.get(first.id());
    Instant firstSeen = stored.firstSeenAt();

    WorkUpsert.UpsertResult second =
        legacyUpsert(upsert, work("W1", "https://doi.org/10.3897/zookeys.1.2", "A title", "ONBOARDING"));
    assertThat(second.created()).isFalse();
    assertThat(second.id()).isEqualTo(first.id());

    Work merged = works.get(first.id());
    assertThat(merged.doi()).isEqualTo("10.3897/zookeys.1.2");
    assertThat(merged.openalexId()).isEqualTo("W1");
    assertThat(merged.title()).isEqualTo("A title");
    assertThat(merged.origin()).isEqualTo("LIVE");
    assertThat(merged.state()).isEqualTo("DISCOVERED");
    assertThat(merged.firstSeenAt()).isEqualTo(firstSeen);
    assertThat(works.findByDoi("10.3897/zookeys.1.2").id()).isEqualTo(first.id());
    assertThat(works.findByOpenalexId("W1").id()).isEqualTo(first.id());
  }

  @Test
  void nullIncomingNeverWipesAndStateIsKept() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    Work full = new Work(null, "W-keep", "doi:10.1/KEEP", null, "Title", LocalDate.of(2026, 1, 2), (short) 2026, "1",
        "2", "3-4", "[{\"name\":\"Doe\"}]", "article", "en", "gold", "cc-by", "https://x", "abs", null, "LIVE",
        null, null, null, null, null, null, null, "<abstract/>", "PMC1", true, null, null, null, null);
    long id = legacyUpsert(upsert, full).id();
    works.setState(id, "MATCHED", "FULLTEXT");

    legacyUpsert(upsert, work("W-keep", "10.1/keep", null, "BACKFILL"));
    Work w = works.get(id);
    assertThat(w.doi()).isEqualTo("10.1/keep");
    assertThat(w.title()).isEqualTo("Title");
    assertThat(w.volume()).isEqualTo("1");
    assertThat(w.authors()).contains("Doe");
    assertThat(w.abstractJats()).isEqualTo("<abstract/>");
    assertThat(w.pmcid()).isEqualTo("PMC1");
    assertThat(w.openalexHasTei()).isTrue();
    assertThat(w.state()).isEqualTo("MATCHED");
    assertThat(w.textLevel()).isEqualTo("FULLTEXT");
    assertThat(w.origin()).isEqualTo("LIVE");

    legacyUpsert(upsert, new Work(null, "W-keep", null, null, "New title", null, null, null, null, null, null, null, null,
        null, null, null, null, null, "SWEEP", null, null, null, null, null, null, null, "<abstract2/>", null,
        false, null, null, null, null));
    Work w2 = works.get(id);
    assertThat(w2.title()).isEqualTo("Title"); // frozen: the finder has named the work
    assertThat(w2.abstractJats()).isEqualTo("<abstract2/>");
    assertThat(w2.openalexHasTei()).isFalse();
    assertThat(w2.pmcid()).isEqualTo("PMC1");
  }

  @Test
  void teiAppearedOnlyForAResolvedWorkWithoutFullText() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    Work noTei = new Work(null, "W-tei", "10.7/tei", null, "T", null, null, null, null, null, null, null, null, null,
        null, null, null, null, "LIVE", null, null, null, null, null, null, null, null, null, false, null, null, null,
        null);
    Work tei = new Work(null, "W-tei", "10.7/tei", null, "T", null, null, null, null, null, null, null, null, null,
        null, null, null, null, "LIVE", null, null, null, null, null, null, null, null, null, true, null, null, null,
        null);
    long id = legacyUpsert(upsert, noTei).id();

    // still DISCOVERED: the first resolve will see the flag
    assertThat(legacyUpsert(upsert, tei).teiAppeared()).isFalse();
    jdbc.update("UPDATE work SET openalex_has_tei = false, state = 'CONTENT_RESOLVED', text_level = 'ABSTRACT_ONLY' WHERE id = ?", id);
    assertThat(legacyUpsert(upsert, tei).teiAppeared()).isTrue();
    assertThat(legacyUpsert(upsert, tei).teiAppeared()).isFalse(); // it was there already

    jdbc.update("UPDATE work SET openalex_has_tei = false, text_level = 'FULLTEXT' WHERE id = ?", id);
    assertThat(legacyUpsert(upsert, tei).teiAppeared()).isFalse(); // the work has its full text
  }

  @Test
  void doiFormsNormalise() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long id = legacyUpsert(upsert, work(null, "http://dx.doi.org/10.5/ABC", null, "LIVE")).id();
    assertThat(works.get(id).doi()).isEqualTo("10.5/abc");
    assertThat(legacyUpsert(upsert, work(null, "DOI:10.5/Abc", null, "LIVE"))).isEqualTo(
        new WorkUpsert.UpsertResult(id, false, false, null, null));
  }

  @Test
  void concurrentUpsertsMakeOneRow() throws Exception {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<WorkUpsert.UpsertResult>> fs = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        fs.add(pool.submit(() -> legacyUpsert(upsert, work(null, "10.9999/Concurrent", "T", "LIVE"))));
      }
      long created = 0;
      long id = -1;
      for (Future<WorkUpsert.UpsertResult> f : fs) {
        WorkUpsert.UpsertResult r = f.get(30, TimeUnit.SECONDS);
        if (r.created()) {
          created++;
        }
        assertThat(id == -1 || id == r.id()).isTrue();
        id = r.id();
      }
      assertThat(created).isEqualTo(1);
    } finally {
      pool.shutdownNow();
    }
    assertThat(works.findByDoi("10.9999/concurrent")).isNotNull();
  }

  @Test
  void listCrossrefOnlyHonoursCheckedAt() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long id = legacyUpsert(upsert, work(null, "10.7/crossref-only", "T", "LIVE")).id();
    assertThat(works.listCrossrefOnly(1000)).extracting(Work::id).contains(id);
  }

  @Test
  void countByStateAndTextLevel() {
    long id = legacyUpsert(new WorkUpsert(works, identifiers, sightings), work(null, "10.1/count", "T", "LIVE")).id();
    works.setState(id, "MATCHED", "FULLTEXT");
    assertThat(works.countByStateAndTextLevel()).anySatisfy(r -> {
      assertThat(r).containsEntry("state", "MATCHED").containsEntry("text_level", "FULLTEXT");
      assertThat(((Number) r.get("n")).longValue()).isGreaterThanOrEqualTo(1);
    });
  }

  @Test
  void abstractChangedOnlyForAResolvedWork() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    WorkUpsert.UpsertResult created = legacyUpsert(upsert, work(null, "10.1/late", "T", "LIVE"));
    assertThat(created.abstractChanged()).isFalse();
    Work withJats = new Work(null, null, "10.1/late", null, null, null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, "<abstract/>", null, null, null, null, null, null);

    // still DISCOVERED: the first RESOLVE_CONTENT has not run yet
    assertThat(legacyUpsert(upsert, withJats).abstractChanged()).isFalse();
    long id = created.id();
    jdbc.update("UPDATE work SET abstract_jats = NULL, state = 'CONTENT_RESOLVED' WHERE id = ?", id);

    WorkUpsert.UpsertResult added = legacyUpsert(upsert, withJats);
    assertThat(added.abstractChanged()).isTrue();
    assertThat(added.abstractSha()).hasSize(12);
    assertThat(works.get(id).abstractJats()).isEqualTo("<abstract/>");
    WorkUpsert.UpsertResult again = legacyUpsert(upsert, withJats);
    assertThat(again.abstractChanged()).isFalse();
    assertThat(again.abstractSha()).isNull();
  }

  /** A feed's record: JATS abstract only (origin as the layer writer would set it). */
  private static Work feedWork(String doi) {
    return new Work(null, null, doi, null, "A new species of Aus from Chile", null, null, null, null, null, null,
        "article", null, null, null, null, null, null, "LIVE", null, null, null, null, null, null, null,
        "<jats:p>A teaser about Aus bus.</jats:p>", null, null, null, null, "FEED", null);
  }

  /** OpenAlex's record: plain abstract text only. */
  private static Work plainWork(String doi) {
    return new Work(null, null, doi, null, "A new species of Aus from Chile", null, null, null, null, null, null,
        "article", null, null, null, null, "The OpenAlex abstract of Aus bus.", "OPENALEX_INVERTED", "LIVE", null, null,
        null, null, null, null, null, null, null, null, null, null, null, null);
  }

  @Test
  void aFeedJatsNeverStaysNextToPlainAbstractText() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    Work feed = feedWork("10.1234/feed-jats");
    Work plain = plainWork("10.1234/feed-jats");

    // feed first, plain text later: the feed's JATS is cleared in the same write
    long id = upsert.upsert(feed, Layer.FEED, List.of()).id();
    assertThat(jdbc.queryForMap("SELECT abstract, abstract_jats, abstract_jats_source FROM work WHERE id = " + id))
        .containsEntry("abstract", null).containsEntry("abstract_jats_source", "FEED");
    upsert.upsert(plain, Layer.OPENALEX, List.of());
    var row = jdbc.queryForMap("SELECT abstract, abstract_source, abstract_jats, abstract_jats_source, fts::text AS fts "
        + "FROM work WHERE id = " + id);
    assertThat(row).containsEntry("abstract", "The OpenAlex abstract of Aus bus.")
        .containsEntry("abstract_source", "OPENALEX_INVERTED").containsEntry("abstract_jats", null)
        .containsEntry("abstract_jats_source", null);
    assertThat((String) row.get("fts")).doesNotContain("teaser");

    // plain text first, feed later: no feed JATS is stored
    long id2 = upsert.upsert(plainWork("10.1234/feed-jats-2"), Layer.OPENALEX, List.of()).id();
    upsert.upsert(feedWork("10.1234/feed-jats-2"), Layer.FEED, List.of());
    assertThat(jdbc.queryForMap("SELECT abstract, abstract_jats, abstract_jats_source FROM work WHERE id = " + id2))
        .containsEntry("abstract", "The OpenAlex abstract of Aus bus.").containsEntry("abstract_jats", null)
        .containsEntry("abstract_jats_source", null);
  }

  @Test
  void aPlainAbstractArrivingLateIsAChange() {
    // a title-only work, named already; the OAI layer brings the plain-text abstract later
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long id = upsert.upsert(work(null, "10.1234/plain-late", "A new species of Aus from Chile", "LIVE"),
        Layer.CROSSREF, List.of()).id();
    jdbc.update("UPDATE work SET state = 'INDEXED', text_level = 'ABSTRACT_ONLY' WHERE id = ?", id);
    Work withText = new Work(null, null, "10.1234/plain-late", null, null, null, null, null, null, null, null, null,
        null, null, null, null, "Aus bus is described.", "OAI", null, null, null, null, null, null, null, null, null,
        null, null, null, null, null, null);

    WorkUpsert.UpsertResult r = upsert.upsert(withText, Layer.OAI, List.of());
    assertThat(r.abstractChanged()).isTrue();
    assertThat(works.get(id).abstractText()).isEqualTo("Aus bus is described.");
    assertThat(upsert.upsert(withText, Layer.OAI, List.of()).abstractChanged()).isFalse();

    // a better plain text replacing an inverted index changes it too, with another sha
    jdbc.update("UPDATE work SET abstract = 'aus bus', abstract_source = 'OPENALEX_INVERTED' WHERE id = ?", id);
    WorkUpsert.UpsertResult better = upsert.upsert(withText, Layer.OAI, List.of());
    assertThat(better.abstractChanged()).isTrue();
    assertThat(better.abstractSha()).isEqualTo(r.abstractSha());
  }

  @Test
  void upsertCleansTitlesOnInsertAndMerge() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long id = legacyUpsert(upsert, work("W-dirty", null, "A <i>Carabus</i>\n  of Mulsant &amp; Rey", "LIVE")).id();
    assertThat(works.get(id).title()).isEqualTo("A Carabus of Mulsant & Rey");
    legacyUpsert(upsert, work(null, "10.1/dirty", "x", "LIVE"));
    legacyUpsert(upsert, work("W-dirty", "10.1/dirty-2", "The <b>new</b>\ttitle", "LIVE"));
    assertThat(works.get(id).title()).isEqualTo("The new title");
  }

  // ---- identifiers, title match, sightings

  private long source() {
    return jdbc.queryForObject("INSERT INTO source (title, origin) VALUES ('J', 'MANUAL') RETURNING id", Long.class);
  }

  private static Work rec(String doi, Long sourceId, int year, String title, String firstAuthor) {
    String authors = firstAuthor == null ? null : "[{\"name\":\"" + firstAuthor + "\",\"orcid\":null}]";
    return new Work(null, null, doi, sourceId, title, null, (short) year, null, null, null, authors, null, null, null,
        null, null, null, null, "LIVE", null, null, null, null, null, null, null, null, null, null, null, null, null,
        null);
  }

  private static List<Identifier> ids(Identifier... ids) {
    return List.of(ids);
  }

  private static Identifier doi(String raw) {
    return IdScheme.id(IdScheme.DOI, raw);
  }

  private static Identifier oai(String raw) {
    return IdScheme.id(IdScheme.OAI, raw);
  }

  private int sightingCount(long workId, String layer) {
    return jdbc.queryForObject("SELECT count(*) FROM work_sighting WHERE work_id = ? AND layer = ?", Integer.class,
        workId, layer);
  }

  @Test
  void doiSpellingsLandOnOneWork() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    var a = upsert.upsert(rec("https://doi.org/10.1234/Spell", null, 2025, null, null), Layer.CROSSREF,
        ids(doi("https://doi.org/10.1234/Spell")));
    var b = upsert.upsert(rec("doi:10.1234/spell", null, 2025, null, null), Layer.OPENALEX,
        ids(doi("doi:10.1234/spell")));
    // the DOI only as an identifier: the column is filled from it
    var c = upsert.upsert(rec(null, null, 2025, null, null), Layer.OAI,
        ids(doi("10.1234/SPELL"), oai("oai:repo.example:spell")));
    assertThat(a.created()).isTrue();
    assertThat(b.id()).isEqualTo(a.id());
    assertThat(c.id()).isEqualTo(a.id());
    assertThat(b.created() || c.created()).isFalse();
    assertThat(works.get(a.id()).doi()).isEqualTo("10.1234/spell");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_identifier WHERE scheme = 'DOI' AND value LIKE "
        + "'10.1234/spell'", Integer.class)).isEqualTo(1);
    assertThat(identifiers.list(a.id())).containsExactlyInAnyOrder(new Identifier("DOI", "10.1234/spell"),
        new Identifier("OAI", "oai:repo.example:spell"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work WHERE doi = '10.1234/spell'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void oaiRecordWithoutDoiJoinsWorkByTitle() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var cr = upsert.upsert(rec("10.1234/t-oai", src, 2025, "A new species of <i>Aus</i> from the Andes", "Jane Doe"),
        Layer.CROSSREF, ids(doi("10.1234/t-oai")));
    var oa = upsert.upsert(rec(null, src, 2025, "A NEW SPECIES OF AUS FROM THE ANDES.", "Doe, J."), Layer.OAI,
        ids(oai("oai:repo.example:t-oai")));
    assertThat(oa.id()).isEqualTo(cr.id());
    assertThat(oa.created()).isFalse();
    assertThat(oa.duplicateOf()).isNull();
    Work w = works.get(cr.id());
    assertThat(w.title()).isEqualTo("A new species of Aus from the Andes");
    assertThat(identifiers.list(cr.id())).contains(new Identifier("OAI", "oai:repo.example:t-oai"));
    assertThat(sightingCount(cr.id(), "OAI")).isEqualTo(1);
  }

  @Test
  void doiRecordJoinsDoiLessWorkByTitle() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var oa = upsert.upsert(rec(null, src, 2024, "A NEW SPECIES OF AUS FROM PERU", "Smith, A."), Layer.OAI,
        ids(oai("oai:repo.example:t-doi")));
    assertThat(oa.created()).isTrue();
    var cr = upsert.upsert(rec("10.1234/t-doi", src, 2024, "A new species of Aus from Peru", "Anna Smith"),
        Layer.CROSSREF, ids(doi("10.1234/t-doi")));
    assertThat(cr.id()).isEqualTo(oa.id());
    assertThat(cr.created()).isFalse();
    Work w = works.get(oa.id());
    assertThat(w.doi()).isEqualTo("10.1234/t-doi");
    assertThat(w.title()).isEqualTo("A new species of Aus from Peru");
    assertThat(w.metaLayer()).isEqualTo("CROSSREF");
    assertThat(identifiers.list(oa.id())).containsExactlyInAnyOrder(new Identifier("DOI", "10.1234/t-doi"),
        new Identifier("OAI", "oai:repo.example:t-doi"));
  }

  @Test
  void titleMatchNeverJoinsDifferentDois() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    String title = "A second new species of Aus from Bolivia";
    var a = upsert.upsert(rec("10.1234/dd-a", src, 2023, title, null), Layer.CROSSREF, ids(doi("10.1234/dd-a")));
    var b = upsert.upsert(rec("10.1234/dd-b", src, 2023, title, null), Layer.CROSSREF, ids(doi("10.1234/dd-b")));
    assertThat(b.id()).isNotEqualTo(a.id());
    assertThat(b.created()).isTrue();
    assertThat(b.duplicateOf()).isNull();
  }

  @Test
  void titleMatchNeedsSameSourceYearAndFirstAuthor() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    long other = source();
    String title = "A third new species of Aus from Ecuador";
    long id = upsert.upsert(rec("10.1234/sya", src, 2022, title, "Jane Doe"), Layer.CROSSREF,
        ids(doi("10.1234/sya"))).id();
    assertThat(upsert.upsert(rec(null, other, 2022, title, "Jane Doe"), Layer.OAI, ids(oai("oai:r:sya1"))).id())
        .isNotEqualTo(id);
    assertThat(upsert.upsert(rec(null, src, 2021, title, "Jane Doe"), Layer.OAI, ids(oai("oai:r:sya2"))).id())
        .isNotEqualTo(id);
    assertThat(upsert.upsert(rec(null, src, 2022, title, "John Roe"), Layer.OAI, ids(oai("oai:r:sya3"))).id())
        .isNotEqualTo(id);
    // no authors on one side: the author check does not apply
    assertThat(upsert.upsert(rec(null, src, 2022, title, null), Layer.OAI, ids(oai("oai:r:sya4"))).id())
        .isEqualTo(id);
  }

  private static Work vp(String doi, Long sourceId, int year, String title, String firstAuthor, String volume,
      String pages) {
    Work w = rec(doi, sourceId, year, title, firstAuthor);
    return new Work(null, null, w.doi(), sourceId, title, null, (short) year, volume, null, pages, w.authors(), null,
        null, null, null, null, null, null, "LIVE", null, null, null, null, null, null, null, null, null, null, null,
        null, null, null);
  }

  private static Work vpi(String doi, Long sourceId, int year, String title, String firstAuthor, String volume,
      String issue, String pages) {
    Work w = vp(doi, sourceId, year, title, firstAuthor, volume, pages);
    return new Work(null, null, w.doi(), sourceId, title, null, (short) year, volume, issue, pages, w.authors(), null,
        null, null, null, null, null, null, "LIVE", null, null, null, null, null, null, null, null, null, null, null,
        null, null, null);
  }

  /** Two issues of one volume often both start at page 1: the same volume and first page with another issue is no join. */
  @Test
  void volumePageDifferentIssueNoJoin() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var cr = upsert.upsert(vpi("10.1234/vp-i1", src, 2007, "Neue Arten der Gattung Cus", "Jane Doe", "38", "1", "1-12"),
        Layer.CROSSREF, ids(doi("10.1234/vp-i1")));
    var zo = upsert.upsert(vpi(null, src, 2007, "Ein ganz anderer Titel", "Doe, J.", "38_2", "2", "1 - 20"), Layer.HTML,
        ids(zobodat("4731")));
    assertThat(zo.id()).isNotEqualTo(cr.id());
    assertThat(zo.created()).isTrue();
    // the same issue, written otherwise, joins
    var same = upsert.upsert(vpi(null, src, 2007, "Noch ein anderer Titel", "Doe, J.", "38_1", "01", "1 - 12"),
        Layer.HTML, ids(zobodat("4732")));
    assertThat(same.id()).isEqualTo(cr.id());
  }

  /** One side without an issue: the issue check does not apply. */
  @Test
  void volumePageOneSideWithoutIssueJoins() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var cr = upsert.upsert(vpi("10.1234/vp-i2", src, 2008, "Neue Arten der Gattung Dus", "Jane Doe", "40", null, "33-40"),
        Layer.CROSSREF, ids(doi("10.1234/vp-i2")));
    var zo = upsert.upsert(vpi(null, src, 2008, "Ein ganz anderer Titel", "Doe, J.", "40_3", "3", "33 - 40"), Layer.HTML,
        ids(zobodat("4733")));
    assertThat(zo.id()).isEqualTo(cr.id());
    var oai = upsert.upsert(vpi(null, src, 2008, "Ein dritter Titel", null, "41", "2", "5-9"), Layer.OAI,
        ids(oai("oai:repo.example:vp-i3")));
    assertThat(upsert.upsert(vpi(null, src, 2008, "Ein vierter Titel", null, "41", null, "5"), Layer.HTML,
        ids(zobodat("4734"))).id()).isEqualTo(oai.id());
  }

  private static Identifier zobodat(String raw) {
    return IdScheme.id(IdScheme.ZOBODAT, raw);
  }

  @Test
  void volumePageJoinsDoiWork() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var cr = upsert.upsert(vp("10.1234/vp-a", src, 2006, "Neue Arten der Gattung Aus", "Jane Doe", "38", "1045-1059"),
        Layer.CROSSREF, ids(doi("10.1234/vp-a")));
    var zo = upsert.upsert(vp(null, src, 2006, "Neue Arten der Gattung Aus - New species of the genus Aus from Peru",
        "Doe, J.", "38_2", "1045 - 1059"), Layer.HTML, ids(zobodat("4711")));
    assertThat(zo.id()).isEqualTo(cr.id());
    assertThat(zo.created()).isFalse();
    assertThat(zo.duplicateOf()).isNull();
    assertThat(identifiers.list(cr.id())).containsExactlyInAnyOrder(new Identifier("DOI", "10.1234/vp-a"),
        new Identifier("ZOBODAT", "4711"));
    assertThat(works.get(cr.id()).doi()).isEqualTo("10.1234/vp-a");
    // found again by its own identifier
    assertThat(upsert.upsert(vp(null, src, 2006, "Neue Arten", null, null, null), Layer.HTML, ids(zobodat("4711"))).id())
        .isEqualTo(cr.id());
  }

  @Test
  void volumePageJoinsDoiLessWorkAndFirstPageIsTheLeadingNumber() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var a = upsert.upsert(vp(null, src, 2010, "Erste Fassung des Titels", "Jane Doe", "12", " 77-90"), Layer.OAI,
        ids(oai("oai:repo.example:vp-b")));
    var b = upsert.upsert(vp(null, src, 2010, "Ganz anderer Titel in zwei Sprachen", null, "12", "77"), Layer.HTML,
        ids(zobodat("4712")));
    assertThat(b.id()).isEqualTo(a.id());
    // another first page, another volume, no page or no volume: nothing joins
    assertThat(upsert.upsert(vp(null, src, 2010, "Noch ein Titel eins", null, "12", "78-90"), Layer.HTML,
        ids(zobodat("4713"))).id()).isNotEqualTo(a.id());
    assertThat(upsert.upsert(vp(null, src, 2010, "Noch ein Titel zwei", null, "13", "77"), Layer.HTML,
        ids(zobodat("4714"))).id()).isNotEqualTo(a.id());
    assertThat(upsert.upsert(vp(null, src, 2010, "Noch ein Titel drei", null, "12", null), Layer.HTML,
        ids(zobodat("4715"))).id()).isNotEqualTo(a.id());
    assertThat(upsert.upsert(vp(null, src, 2010, "Noch ein Titel vier", null, null, "77"), Layer.HTML,
        ids(zobodat("4716"))).id()).isNotEqualTo(a.id());
    assertThat(upsert.upsert(vp(null, src, 2010, "Noch ein Titel fuenf", null, "12", "S77"), Layer.HTML,
        ids(zobodat("4717"))).id()).isNotEqualTo(a.id());
  }

  @Test
  void volumePageDifferentAuthorNoJoin() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var cr = upsert.upsert(vp("10.1234/vp-c", src, 2006, "Neue Arten der Gattung Bus", "Jane Doe", "38", "1045-1059"),
        Layer.CROSSREF, ids(doi("10.1234/vp-c")));
    var zo = upsert.upsert(vp(null, src, 2006, "Ein anderer Titel", "Roe, J.", "38", "1045-1059"), Layer.HTML,
        ids(zobodat("4721")));
    assertThat(zo.id()).isNotEqualTo(cr.id());
    assertThat(zo.created()).isTrue();
  }

  @Test
  void volumePageOtherYearNoJoin() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    long other = source();
    var cr = upsert.upsert(vp("10.1234/vp-d", src, 2006, "Neue Arten der Gattung Cus", "Jane Doe", "38", "1045-1059"),
        Layer.CROSSREF, ids(doi("10.1234/vp-d")));
    assertThat(upsert.upsert(vp(null, src, 2007, "Ein anderer Titel", "Doe, J.", "38", "1045-1059"), Layer.HTML,
        ids(zobodat("4731"))).id()).isNotEqualTo(cr.id());
    assertThat(upsert.upsert(vp(null, other, 2006, "Ein anderer Titel", "Doe, J.", "38", "1045-1059"), Layer.HTML,
        ids(zobodat("4732"))).id()).isNotEqualTo(cr.id());
  }

  @Test
  void volumePageNeverJoinsARecordWithADoi() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var a = upsert.upsert(vp("10.1234/vp-e1", src, 2006, "Neue Arten der Gattung Dus", "Jane Doe", "38", "1045-1059"),
        Layer.CROSSREF, ids(doi("10.1234/vp-e1")));
    var b = upsert.upsert(vp("10.1234/vp-e2", src, 2006, "Ein anderer Titel", "Jane Doe", "38", "1045-1059"),
        Layer.CROSSREF, ids(doi("10.1234/vp-e2")));
    assertThat(b.id()).isNotEqualTo(a.id());
    assertThat(b.duplicateOf()).isNull();
    // a DOI-less work with the same page: a record with a DOI does not use this rule either
    var c = upsert.upsert(vp(null, src, 2005, "Ein dritter Titel", "Jane Doe", "40", "1-10"), Layer.OAI,
        ids(oai("oai:repo.example:vp-e3")));
    var d = upsert.upsert(vp("10.1234/vp-e4", src, 2005, "Ein vierter ganz anderer Titel", "Jane Doe", "40", "1-10"),
        Layer.CROSSREF, ids(doi("10.1234/vp-e4")));
    assertThat(d.id()).isNotEqualTo(c.id());
  }

  @Test
  void volumePageAmbiguousNoJoin() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var a = upsert.upsert(vp("10.1234/vp-f1", src, 2006, "Erster Titel des Bandes", "Jane Doe", "38", "1045-1059"),
        Layer.CROSSREF, ids(doi("10.1234/vp-f1")));
    var b = upsert.upsert(vp("10.1234/vp-f2", src, 2006, "Zweiter Titel des Bandes", "Jane Doe", "38", "1045-1050"),
        Layer.CROSSREF, ids(doi("10.1234/vp-f2")));
    // same first page 1045 in the same volume: two candidates, a join would pick one of them blindly
    var zo = upsert.upsert(vp(null, src, 2006, "Dritter Titel des Bandes", "Doe, J.", "38", "1045 - 1052"), Layer.HTML,
        ids(zobodat("4741")));
    assertThat(zo.id()).isNotEqualTo(a.id()).isNotEqualTo(b.id());
    assertThat(zo.created()).isTrue();
  }

  @Test
  void volumePageNeverJoinsAWorkWithAnotherSiteId() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var a = upsert.upsert(vp(null, src, 2008, "Kurze Notiz eins", "Jane Doe", "5", "99"), Layer.HTML,
        ids(zobodat("4751")));
    var b = upsert.upsert(vp(null, src, 2008, "Kurze Notiz zwei", "Doe, J.", "5", "99"), Layer.HTML,
        ids(zobodat("4752")));
    assertThat(b.created()).isTrue();
    assertThat(b.id()).isNotEqualTo(a.id());
    assertThat(identifiers.list(a.id())).containsExactly(new Identifier("ZOBODAT", "4751"));
    // another strong scheme: a DOI-less OAI record with another OAI id
    var c = upsert.upsert(vp(null, src, 2009, "Kurze Notiz drei", null, "6", "10"), Layer.OAI,
        ids(oai("oai:repo.example:vp-g1")));
    var d = upsert.upsert(vp(null, src, 2009, "Kurze Notiz vier", null, "6", "10"), Layer.OAI,
        ids(oai("oai:repo.example:vp-g2")));
    assertThat(d.id()).isNotEqualTo(c.id());
  }

  @Test
  void volumePageSkipsTheCandidateWithAnotherIdAndJoinsTheOther() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var withId = upsert.upsert(vp(null, src, 2008, "Erste Notiz der Seite", "Jane Doe", "7", "20"), Layer.HTML,
        ids(zobodat("4761")));
    var doiWork = upsert.upsert(vp("10.1234/vp-h", src, 2008, "Zweite Notiz der Seite", "Jane Doe", "7", "20-22"),
        Layer.CROSSREF, ids(doi("10.1234/vp-h")));
    assertThat(doiWork.id()).isNotEqualTo(withId.id());
    // two candidates, one holds ZOBODAT 4721: the record (4722) skips it and joins the DOI work
    var zo = upsert.upsert(vp(null, src, 2008, "Dritte Fassung des Titels", "Doe, J.", "7", "20"), Layer.HTML,
        ids(zobodat("4762")));
    assertThat(zo.id()).isEqualTo(doiWork.id());
    assertThat(identifiers.list(doiWork.id())).containsExactlyInAnyOrder(new Identifier("DOI", "10.1234/vp-h"),
        new Identifier("ZOBODAT", "4762"));
    // the same record again finds the DOI work by its identifier; the 4721 work stays alone
    assertThat(identifiers.list(withId.id())).containsExactly(new Identifier("ZOBODAT", "4761"));
  }

  @Test
  void genericTitlesNeverMatch() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    String generic = "Corrigendum to: A new species of Aus from Chile";
    var a = upsert.upsert(rec(null, src, 2025, generic, null), Layer.OAI, ids(oai("oai:r:gen1")));
    var b = upsert.upsert(rec(null, src, 2025, generic, null), Layer.OAI, ids(oai("oai:r:gen2")));
    assertThat(b.id()).isNotEqualTo(a.id());
    var c = upsert.upsert(rec(null, src, 2025, "Aus bus", null), Layer.OAI, ids(oai("oai:r:gen3")));
    var d = upsert.upsert(rec(null, src, 2025, "Aus bus", null), Layer.OAI, ids(oai("oai:r:gen4")));
    assertThat(d.id()).isNotEqualTo(c.id());
  }

  @Test
  void pmcidMatchesWorkFirstSeenByDoi() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long id = upsert.upsert(rec("10.1234/pmc", null, 2025, "T", null), Layer.CROSSREF, ids(doi("10.1234/pmc")))
        .id();
    identifiers.insertAll(id, List.of(IdScheme.id(IdScheme.PMCID, "PMC424242")), "OPENALEX");
    // Europe PMC: no DOI, another title, other identifiers
    var r = upsert.upsert(rec(null, null, 2025, "Another spelling of the title", null), Layer.EUROPEPMC,
        ids(IdScheme.id(IdScheme.PMCID, "424242"), IdScheme.id(IdScheme.PMID, "4242")));
    assertThat(r.id()).isEqualTo(id);
    assertThat(r.created()).isFalse();
    assertThat(works.get(id).pmcid()).isEqualTo("PMC424242");
    assertThat(identifiers.list(id)).contains(new Identifier("PMID", "4242"));
    assertThat(sightingCount(id, "EUROPEPMC")).isEqualTo(1);
  }

  @Test
  void sightingPerLayerOnce() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    var a = upsert.upsert(rec(null, null, 2025, "Sighted twice", null), Layer.OAI, ids(oai("oai:r:sight")));
    var b = upsert.upsert(rec(null, null, 2025, "Sighted twice", null), Layer.OAI, ids(oai("oai:r:sight")));
    assertThat(b.id()).isEqualTo(a.id());
    assertThat(sightingCount(a.id(), "OAI")).isEqualTo(1);
    upsert.upsert(rec("10.1234/sight", null, 2025, null, null), Layer.CROSSREF,
        ids(doi("10.1234/sight"), oai("oai:r:sight")));
    assertThat(jdbc.queryForList("SELECT layer FROM work_sighting WHERE work_id = ? ORDER BY layer", String.class,
        a.id())).containsExactly("CROSSREF", "OAI");
  }

  @Test
  void duplicateOfReportedWhenIdsPointToTwoWorks() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long older = upsert.upsert(rec(null, null, 2025, "Seen by OAI first", null), Layer.OAI,
        ids(oai("oai:r:dup"))).id();
    long byDoi = upsert.upsert(rec("10.1234/dup", null, 2025, "Seen by Crossref first", null), Layer.CROSSREF,
        ids(doi("10.1234/dup"))).id();
    assertThat(byDoi).isGreaterThan(older);

    var r = upsert.upsert(rec("10.1234/dup", null, 2025, null, null), Layer.OAI,
        ids(doi("10.1234/dup"), oai("oai:r:dup")));
    assertThat(r.id()).isEqualTo(byDoi); // the DOI comes first in the matching order
    assertThat(r.created()).isFalse();
    assertThat(r.duplicateOf()).isEqualTo(older);
    // the identifier stays with the other work until MERGE_WORKS moves it
    assertThat(identifiers.list(byDoi)).containsExactly(new Identifier("DOI", "10.1234/dup"));
    assertThat(identifiers.list(older)).containsExactly(new Identifier("OAI", "oai:r:dup"));
  }

  /** A preprint's versions share an identifier but have a DOI each: MERGE_WORKS refused the pair night after night. */
  @Test
  void aWorkWithAnotherDoiIsNoDuplicate() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long v1 = upsert.upsert(rec("10.1234/pre.v1", null, 2025, "A preprint", null), Layer.OAI,
        ids(doi("10.1234/pre.v1"), oai("oai:r:pre"))).id();
    var v2 = upsert.upsert(rec("10.1234/pre.v2", null, 2025, "A preprint", null), Layer.CROSSREF,
        ids(doi("10.1234/pre.v2")));
    assertThat(v2.id()).isNotEqualTo(v1);
    var again = upsert.upsert(rec("10.1234/pre.v2", null, 2025, "A preprint", null), Layer.OAI,
        ids(doi("10.1234/pre.v2"), oai("oai:r:pre")));
    assertThat(again.id()).isEqualTo(v2.id());
    assertThat(again.duplicateOf()).isNull();
  }

  @Test
  void aRepeatedRecordWithAuthorsIsNotWrittenAgain() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    Work in = rec("10.1234/again", null, 2025, "Read every night", "A. Doe");
    long id = upsert.upsert(in, Layer.CROSSREF, ids(doi("10.1234/again"))).id();
    jdbc.update("UPDATE work SET modified = '2026-01-01T00:00:00Z' WHERE id = ?", id);
    upsert.upsert(in, Layer.CROSSREF, ids(doi("10.1234/again")));
    assertThat(works.get(id).modified()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
  }

  private static Identifier url(String raw) {
    return IdScheme.id(IdScheme.URL, raw);
  }

  @Test
  void urlMergesTwoDoiLessRecordsOfOneJournal() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long journal = source();
    var a = upsert.upsert(rec(null, journal, 2025, "Feed title", null), Layer.FEED,
        ids(url("https://j.example.org/article/12/?utm_source=rss")));
    // the next poll: another title spelling and year, the same page; a URL-only record joins whatever the title
    var b = upsert.upsert(rec(null, journal, 2024, "Quite another title", null), Layer.FEED,
        ids(url("HTTPS://J.example.org/article/12#abstract")));
    assertThat(a.created()).isTrue();
    assertThat(b.created()).isFalse();
    assertThat(b.id()).isEqualTo(a.id());
    assertThat(b.duplicateOf()).isNull();
    assertThat(identifiers.list(a.id())).containsExactly(new Identifier("URL", "https://j.example.org/article/12"));
  }

  @Test
  void urlJoinsARecordWithAStrongIdOnlyWithTheSameTitle() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long journal = source();
    // an OAI dc:identifier two records carry (a repository's landing page of the issue): two titles, two works
    var a = upsert.upsert(rec(null, journal, 2025, "A new beetle from an imaginary valley", null), Layer.OAI,
        ids(oai("oai:r5:1"), url("https://j5.example.org/view/1")));
    var b = upsert.upsert(rec(null, journal, 2025, "Moths of an invented island and their hosts", null), Layer.OAI,
        ids(oai("oai:r5:2"), url("https://j5.example.org/view/1")));
    assertThat(b.created()).isTrue();
    assertThat(b.id()).isNotEqualTo(a.id());
    assertThat(b.duplicateOf()).isNull();
    // the same title joins (markup and case aside)
    var c = upsert.upsert(rec(null, journal, 2025, "A new <i>Beetle</i> from an imaginary valley", null), Layer.OAI,
        ids(oai("oai:r5:3"), url("https://j5.example.org/view/1")));
    assertThat(c.id()).isEqualTo(a.id());
    assertThat(c.created()).isFalse();
    // short titles have no key: they join only when equal (case aside) ...
    var d = upsert.upsert(rec(null, journal, 2025, "Notes on beetles", null), Layer.OAI,
        ids(oai("oai:r5:4"), url("https://j5.example.org/view/2")));
    var e = upsert.upsert(rec(null, journal, 2025, "NOTES ON  BEETLES", null), Layer.OAI,
        ids(oai("oai:r5:5"), url("https://j5.example.org/view/2")));
    assertThat(e.id()).isEqualTo(d.id());
    assertThat(e.created()).isFalse();
    // ... and never when they differ
    var f = upsert.upsert(rec(null, journal, 2025, "Notes on moths", null), Layer.OAI,
        ids(oai("oai:r5:6"), url("https://j5.example.org/view/2")));
    assertThat(f.created()).isTrue();
    assertThat(f.id()).isNotEqualTo(d.id());
    // a title with a key never joins a short one
    var g = upsert.upsert(rec(null, journal, 2025, "Notes on the beetles of an invented valley", null), Layer.OAI,
        ids(oai("oai:r5:7"), url("https://j5.example.org/view/2")));
    assertThat(g.created()).isTrue();
    // a URL-only record (a feed item) joins the URL's holder whatever its title
    var h = upsert.upsert(rec(null, journal, 2025, "Notes on moths, corrected", null), Layer.FEED,
        ids(url("https://j5.example.org/view/2")));
    assertThat(h.id()).isEqualTo(d.id());
    assertThat(h.created()).isFalse();
  }

  @Test
  void urlOfAnotherJournalNeverMerges() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long first = source();
    long second = source();
    var a = upsert.upsert(rec(null, first, 2025, "Same page, one journal", null), Layer.OAI,
        ids(url("https://shared.example.org/issue/1")));
    var b = upsert.upsert(rec(null, second, 2025, "Same page, another journal", null), Layer.OAI,
        ids(url("https://shared.example.org/issue/1")));
    assertThat(b.created()).isTrue();
    assertThat(b.id()).isNotEqualTo(a.id());
    assertThat(b.duplicateOf()).isNull();
    // (URL, value) is unique across works: the first journal keeps it, the second work simply does not record it
    assertThat(identifiers.list(a.id())).containsExactly(new Identifier("URL", "https://shared.example.org/issue/1"));
    assertThat(identifiers.list(b.id())).isEmpty();
    assertThat(sightingCount(b.id(), "OAI")).isEqualTo(1);
    // and the second journal's next poll still finds its own work (by title, as it holds no URL id)
    var c = upsert.upsert(rec(null, second, 2025, "Same page, another journal", null), Layer.OAI,
        ids(url("https://shared.example.org/issue/1")));
    assertThat(c.id()).isEqualTo(b.id());
    assertThat(c.created()).isFalse();
  }

  @Test
  void urlNeverMergesTwoDifferentDois() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long journal = source();
    var a = upsert.upsert(rec("10.1234/urla", journal, 2025, "Article A", null), Layer.OAI,
        ids(doi("10.1234/urla"), url("https://j3.example.org/listing")));
    var b = upsert.upsert(rec("10.1234/urlb", journal, 2025, "Article B", null), Layer.OAI,
        ids(doi("10.1234/urlb"), url("https://j3.example.org/listing")));
    assertThat(b.created()).isTrue();
    assertThat(b.id()).isNotEqualTo(a.id());
    assertThat(b.duplicateOf()).isNull();
    assertThat(works.get(a.id()).doi()).isEqualTo("10.1234/urla");
    assertThat(works.get(b.id()).doi()).isEqualTo("10.1234/urlb");
    assertThat(identifiers.list(a.id())).containsExactlyInAnyOrder(new Identifier("DOI", "10.1234/urla"),
        new Identifier("URL", "https://j3.example.org/listing"));
    // a DOI-less record of the page still joins a work (accepted limitation), and the same DOI joins by URL
    var c = upsert.upsert(rec("10.1234/urla", journal, 2025, null, null), Layer.OAI,
        ids(url("https://j3.example.org/listing")));
    assertThat(c.id()).isEqualTo(a.id());
  }

  @Test
  void urlIsNotMatchedWithoutASource() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    var a = upsert.upsert(rec(null, null, 2025, null, null), Layer.OAI, ids(url("https://nosource.example.org/a")));
    var b = upsert.upsert(rec(null, null, 2025, null, null), Layer.OAI, ids(url("https://nosource.example.org/a")));
    assertThat(b.created()).isTrue();
    assertThat(b.id()).isNotEqualTo(a.id());
    assertThat(b.duplicateOf()).isNull();
  }

  @Test
  void urlDuplicateOfOnlyWithinTheJournal() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long journal = source();
    long viaUrl = upsert.upsert(rec(null, journal, 2025, "Found by its page", null), Layer.OAI,
        ids(url("https://j2.example.org/a"))).id();
    long viaDoi = upsert.upsert(rec("10.1234/urldup", journal, 2025, "Known by Crossref", null), Layer.CROSSREF,
        ids(doi("10.1234/urldup"))).id();
    var r = upsert.upsert(rec("10.1234/urldup", journal, 2025, "Found by its page", null), Layer.OAI,
        ids(doi("10.1234/urldup"), url("https://j2.example.org/a")));
    assertThat(r.id()).isEqualTo(viaDoi);
    assertThat(r.duplicateOf()).isEqualTo(viaUrl);
  }

  @Test
  void crossrefOverwritesOaiTitleButOaiDoesNotOverwriteCrossref() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long id = upsert.upsert(rec("10.1234/ow", null, 2025, "Oai title of a paper", null), Layer.OAI,
        ids(doi("10.1234/ow"), oai("oai:r:ow"))).id();
    assertThat(works.get(id).metaLayer()).isEqualTo("OAI");
    upsert.upsert(rec("10.1234/ow", null, 2025, "Crossref title of a paper", null), Layer.CROSSREF,
        ids(doi("10.1234/ow")));
    assertThat(works.get(id).title()).isEqualTo("Crossref title of a paper");
    upsert.upsert(rec(null, null, 2025, "Oai title of the paper again", null), Layer.OAI, ids(oai("oai:r:ow")));
    Work w = works.get(id);
    assertThat(w.title()).isEqualTo("Crossref title of a paper");
    assertThat(w.metaLayer()).isEqualTo("CROSSREF");
  }

  @Test
  void insertIfNewWritesIdentifiersAndSighting() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    var id = upsert.insertIfNew(rec("10.1234/ifn", src, 2025, "Inserted by the backfill", null), Layer.OPENALEX,
        ids(doi("10.1234/ifn"), IdScheme.id(IdScheme.OPENALEX, "W424242")));
    assertThat(id).isPresent();
    Work w = works.get(id.get());
    assertThat(w.openalexId()).isEqualTo("W424242");
    assertThat(w.metaLayer()).isEqualTo("OPENALEX");
    assertThat(identifiers.list(id.get())).hasSize(2);
    assertThat(sightingCount(id.get(), "OPENALEX")).isEqualTo(1);
    assertThat(upsert.insertIfNew(rec(null, src, 2025, "Inserted by the backfill", null), Layer.OAI,
        ids(oai("oai:r:ifn")))).isEmpty(); // a title match is an existing work
    assertThat(identifiers.list(id.get())).hasSize(2);
  }

  @Test
  void aWorkNeedsAnIdentifier() {
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> new WorkUpsert(works, identifiers, sightings).upsert(
        rec(null, null, 2025, "No identifiers at all here", null), Layer.OAI, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void doiLessRecordJoinsNoneOfTwoWorksWithDifferentDois() {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    String title = "A new species of Aus from Uruguay, with an erratum";
    long a = upsert.upsert(rec("10.1234/amb-a", src, 2023, title, null), Layer.CROSSREF, ids(doi("10.1234/amb-a")))
        .id();
    long b = upsert.upsert(rec("10.1234/amb-b", src, 2023, title, null), Layer.CROSSREF, ids(doi("10.1234/amb-b")))
        .id();
    // ambiguous: joining either would later ask MERGE_WORKS to merge two DOIs
    var r = upsert.upsert(rec(null, src, 2023, title, null), Layer.OAI, ids(oai("oai:r:amb")));
    assertThat(r.created()).isTrue();
    assertThat(r.id()).isNotIn(a, b);
    assertThat(r.duplicateOf()).isNull();
    // one DOI among the candidates is not ambiguous
    long c = upsert.upsert(rec("10.1234/amb-c", src, 2023, "Only one DOI work has this title", null), Layer.CROSSREF,
        ids(doi("10.1234/amb-c"))).id();
    upsert.upsert(rec(null, src, 2023, "Only one DOI work has this title", null), Layer.OAI, ids(oai("oai:r:amb-c1")));
    assertThat(identifiers.list(c)).contains(new Identifier("OAI", "oai:r:amb-c1"));
  }

  @Test
  void concurrentLayersWithoutSharedIdentifierMakeOneWork() throws Exception {
    WorkUpsert upsert = new WorkUpsert(works, identifiers, sightings);
    long src = source();
    String title = "A concurrent new species of Aus from Paraguay";
    var tx = new org.springframework.transaction.support.TransactionTemplate(txManager);
    var crossrefInside = new java.util.concurrent.CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<WorkUpsert.UpsertResult> cr = pool.submit(() -> tx.execute(s -> {
        var r = upsert.upsert(rec("10.1234/conc", src, 2025, title, null), Layer.CROSSREF, ids(doi("10.1234/conc")));
        crossrefInside.countDown();
        try {
          Thread.sleep(500); // still uncommitted while the OAI record arrives
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        return r;
      }));
      assertThat(crossrefInside.await(30, TimeUnit.SECONDS)).isTrue();
      Future<WorkUpsert.UpsertResult> oa = pool.submit(() -> tx.execute(s ->
          upsert.upsert(rec(null, src, 2025, title, null), Layer.OAI, ids(oai("oai:r:conc")))));
      assertThat(oa.get(30, TimeUnit.SECONDS).id()).isEqualTo(cr.get(30, TimeUnit.SECONDS).id());
    } finally {
      pool.shutdownNow();
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work WHERE source_id = ?", Integer.class, src)).isEqualTo(1);
  }
}
