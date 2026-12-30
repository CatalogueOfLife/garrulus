package org.catalogueoflife.garrulus.indexer.content;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.catalogueoflife.garrulus.indexer.content.route.RouteTestSupport.fixture;
import static org.catalogueoflife.garrulus.indexer.content.route.RouteTestSupport.http;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.content.route.EuropePmcRoute;
import org.catalogueoflife.garrulus.indexer.content.route.PensoftRoute;
import org.catalogueoflife.garrulus.indexer.content.route.PmcBucketRoute;
import org.catalogueoflife.garrulus.indexer.content.route.PmcidResolver;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

@WireMockTest
class ResolveContentHandlerIT extends AbstractPostgresIT {

  static final Path BLOBS = tempDir();

  static Path tempDir() {
    try {
      Path p = Files.createTempDirectory("garrulus-blobs");
      p.toFile().deleteOnExit();
      return p;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Stands in for Pensoft, Europe PMC and the PMC bucket in the Spring context: it answers 404 to everything. */
  static final com.github.tomakehurst.wiremock.WireMockServer NOTHING =
      new com.github.tomakehurst.wiremock.WireMockServer(
          com.github.tomakehurst.wiremock.core.WireMockConfiguration.options().dynamicPort());

  static {
    NOTHING.start();
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("garrulus.blobs.dir", BLOBS::toString);
    r.add("garrulus.pensoft.base-url", () -> NOTHING.baseUrl() + "/{slug}");
    r.add("garrulus.europepmc.base-url", NOTHING::baseUrl);
    r.add("garrulus.pmc.base-url", NOTHING::baseUrl);
    r.add("garrulus.ncbi.idconv.base-url", NOTHING::baseUrl);
    r.add("garrulus.openalex.content.base-url", NOTHING::baseUrl);
    r.add("garrulus.http.min-interval.localhost", () -> "0s");
  }

  @Autowired ResolveContentHandler handler;
  @Autowired TaskQueue queue;
  @Autowired WorkMapper works;
  @Autowired SourceMapper sources;
  @Autowired ContentMapper contents;
  @Autowired BlobStore blobs;
  @Autowired LicencePolicy policy;
  @Autowired org.catalogueoflife.garrulus.indexer.finder.Spool spool;
  @Autowired org.catalogueoflife.garrulus.store.index.IndexMapper index;
  @Autowired TransactionTemplate tx;
  @Autowired JdbcTemplate jdbc;
  @Autowired org.catalogueoflife.garrulus.store.content.TextLookupMapper lookups;
  @Autowired org.catalogueoflife.garrulus.store.lang.WorkTextMapper texts;
  @Autowired org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper identifiers;
  @Autowired org.catalogueoflife.garrulus.indexer.lang.ParallelTexts parallelTexts;
  @Autowired org.catalogueoflife.garrulus.indexer.lang.LanguageService languages;

  @BeforeEach
  void clean() throws IOException {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM source");
    try (Stream<Path> s = Files.walk(BLOBS)) {
      s.filter(Files::isRegularFile).forEach(f -> f.toFile().delete());
    }
  }

  private long source(String tier) {
    return jdbc.queryForObject("INSERT INTO source (title, tier, origin) VALUES ('J', ?, 'MANUAL') RETURNING id",
        Long.class, tier);
  }

  private long work(Long sourceId, String title, String abs, String licence, Instant firstSeen) {
    return jdbc.queryForObject("INSERT INTO work (doi, source_id, title, abstract, license, origin, first_seen_at) "
        + "VALUES ('10.1/' || nextval('work_id_seq'), ?, ?, ?, ?, 'LIVE', ?) RETURNING id", Long.class, sourceId, title,
        abs, licence, Timestamp.from(firstSeen));
  }

  private long freeWork(String doi, String pmcid, String abs) {
    return jdbc.queryForObject("INSERT INTO work (doi, pmcid, title, abstract, license, origin) "
        + "VALUES (?, ?, 'T', ?, 'cc-by', 'LIVE') RETURNING id", Long.class, doi, pmcid, abs);
  }

  /** The three free routes against WireMock, in their real order. */
  private ResolveContentHandler freeRoutes(WireMockRuntimeInfo w) {
    String base = w.getHttpBaseUrl();
    PmcidResolver resolver = new PmcidResolver(http(), works, base);
    return new ResolveContentHandler(List.of(new PensoftRoute(http(), base + "/{slug}"),
        new PmcBucketRoute(http(), resolver, base), new EuropePmcRoute(http(), resolver, base)),
        works, sources, contents, blobs, policy, spool, index, queue, tx, Clock.systemUTC());
  }

  private static void pmcBucket() {
    stubFor(get(urlPathEqualTo("/")).willReturn(aResponse().withBody(fixture("pmc/listing-single-version.xml"))));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.xml"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.xml"))));
    stubFor(get(urlPathEqualTo("/PMC9836452.1/PMC9836452.1.json"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.json"))));
  }

  @Test
  void brokenRouteFallsThrough(WireMockRuntimeInfo w) throws Exception {
    // Pensoft answers 200 with an HTML page, Europe PMC has no full text (404), the PMC bucket has the article
    stubFor(get(urlPathEqualTo("/zookeys/article/96414/download/xml/"))
        .willReturn(aResponse().withBody(fixture("pensoft/error-page.html"))));
    stubFor(get(urlPathEqualTo("/rest/PMC9836452/fullTextXML")).willReturn(aResponse().withStatus(404)));
    pmcBucket();
    long id = freeWork("10.3897/zookeys.1137.96414", "PMC9836452", "An abstract.");

    freeRoutes(w).handle(task(id));

    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
    var rows = contents.listByWork(id);
    assertThat(rows).extracting("route").containsExactlyInAnyOrder("PMC", "ABSTRACT");
    var pmc = rows.stream().filter(c -> c.route().equals("PMC")).findFirst().get();
    assertThat(pmc.kind()).isEqualTo("JATS");
    assertThat(pmc.license()).isEqualTo("cc-by");
    assertThat(pmc.retained()).isTrue();
  }

  @Test
  void pmcRouteUsesThePmcidEuropePmcFound(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/zookeys/article/96414/download/xml/")).willReturn(aResponse().withStatus(404)));
    stubFor(get(urlPathEqualTo("/rest/search"))
        .willReturn(aResponse().withBody(fixture("europepmc/search-open-access.json"))));
    stubFor(get(urlPathEqualTo("/rest/PMC9836452/fullTextXML")).willReturn(aResponse().withStatus(404)));
    pmcBucket();
    long id = freeWork("10.3897/zookeys.1137.96414", null, null);

    freeRoutes(w).handle(task(id));

    assertThat(works.get(id).pmcid()).isEqualTo("PMC9836452");
    assertThat(contents.listByWork(id)).extracting("route").containsExactlyInAnyOrder("PMC", "ABSTRACT");
    com.github.tomakehurst.wiremock.client.WireMock.verify(1,
        com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathEqualTo("/rest/search")));
  }

  @Test
  void theBucketIsAskedBeforeEuropePmc(WireMockRuntimeInfo w) throws Exception {
    // both have the article: the bucket's copy is taken and Europe PMC's full text is never downloaded
    stubFor(get(urlPathEqualTo("/zookeys/article/96414/download/xml/")).willReturn(aResponse().withStatus(404)));
    stubFor(get(urlPathEqualTo("/rest/search"))
        .willReturn(aResponse().withBody(fixture("europepmc/search-open-access.json"))));
    stubFor(get(urlPathEqualTo("/rest/PMC9836452/fullTextXML"))
        .willReturn(aResponse().withBody(fixture("pmc/PMC9836452.1.xml"))));
    pmcBucket();
    long id = freeWork("10.3897/zookeys.1137.96414", null, "An abstract.");

    freeRoutes(w).handle(task(id));

    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
    assertThat(contents.listByWork(id)).extracting("route").containsExactlyInAnyOrder("PMC", "ABSTRACT");
    com.github.tomakehurst.wiremock.client.WireMock.verify(0,
        com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathEqualTo("/rest/PMC9836452/fullTextXML")));
  }

  @Test
  void fullTextWinsOverAbstract(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/zookeys/article/218447/download/xml/"))
        .willReturn(aResponse().withBody(fixture("pensoft/zookeys-1297-218447.xml"))));
    long id = freeWork("10.3897/zookeys.1297.218447", null, "Only the abstract.");

    freeRoutes(w).handle(task(id));

    Work work = works.get(id);
    assertThat(work.textLevel()).isEqualTo("FULLTEXT");
    assertThat(work.state()).isEqualTo("CONTENT_RESOLVED");
    var rows = contents.listByWork(id);
    assertThat(rows).extracting("route").containsExactlyInAnyOrder("PENSOFT", "ABSTRACT");
    var pensoft = rows.stream().filter(c -> c.route().equals("PENSOFT")).findFirst().get();
    assertThat(pensoft.kind()).isEqualTo("TAXPUB");
    assertThat(pensoft.retained()).isTrue();
    assertThat(new String(blobs.get(pensoft.docSha256()).get(), StandardCharsets.UTF_8)).contains("Ophelia");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero(); // fulltext: no re-check
  }

  private Task task(long workId) {
    return new Task(1, "RESOLVE_CONTENT", "{\"workId\":" + workId + "}", TaskPriority.LIVE, null, 1, Instant.now(), null,
        null, null, "content:" + workId, null);
  }

  private long blobCount() throws IOException {
    try (Stream<Path> s = Files.walk(BLOBS)) {
      return s.filter(Files::isRegularFile).count();
    }
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  @Test
  void abstractOnlyWork() throws Exception {
    long open = work(null, "Aus bus sp. nov.", "A new species.", "cc-by", Instant.now());
    handler.handle(task(open));
    Work w = works.get(open);
    assertThat(w.state()).isEqualTo("CONTENT_RESOLVED");
    assertThat(w.textLevel()).isEqualTo("ABSTRACT_ONLY");
    var rows = contents.listByWork(open);
    assertThat(rows).hasSize(1);
    var c = rows.getFirst();
    assertThat(c.route()).isEqualTo("ABSTRACT");
    assertThat(c.kind()).isEqualTo("ABSTRACT");
    assertThat(c.retained()).isTrue();
    assertThat(blobs.exists(c.rawSha256())).isTrue();
    assertThat(blobs.exists(c.docSha256())).isTrue();
    assertThat(new String(blobs.get(c.docSha256()).get(), StandardCharsets.UTF_8)).contains("Aus bus sp. nov.");
    assertThat(blobCount()).isEqualTo(2);

    long closed = work(null, "Closed title", "Closed abstract.", null, Instant.now());
    handler.handle(task(closed));
    var cc = contents.listByWork(closed).getFirst();
    assertThat(cc.retained()).isFalse();
    assertThat(cc.rawSha256()).isNotNull();
    assertThat(cc.docSha256()).isNotNull();
    assertThat(blobs.exists(cc.rawSha256())).isFalse();
    assertThat(blobs.exists(cc.docSha256())).isFalse();
    assertThat(blobCount()).isEqualTo(2); // nothing added for the closed work
    assertThat(works.get(closed).textLevel()).isEqualTo("ABSTRACT_ONLY");
  }

  @Test
  void resolveTwiceIsIdempotent() throws Exception {
    long id = work(null, "Aus bus", "Abstract.", "CC BY 4.0", Instant.now());
    handler.handle(task(id));
    long rows = count("SELECT count(*) FROM content");
    long files = blobCount();
    handler.handle(task(id));
    assertThat(count("SELECT count(*) FROM content")).isEqualTo(rows).isEqualTo(1);
    assertThat(blobCount()).isEqualTo(files).isEqualTo(2);
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
  }

  @Test
  void recheckScheduledForCoreAbstractOnly() throws Exception {
    Instant first = Instant.now().minus(Duration.ofDays(10));
    long id = work(source("FOLLOWED"), "T", "A", null, first);
    handler.handle(task(id));
    var rows = jdbc.queryForList("SELECT payload::text p, dedup_key, priority, run_after FROM task WHERE type = 'RESOLVE_CONTENT'");
    assertThat(rows).hasSize(1);
    assertThat(rows.getFirst().get("dedup_key")).isEqualTo("content:" + id + ":recheck:2");
    assertThat(rows.getFirst().get("p").toString().replace(" ", "")).isEqualTo("{\"workId\":" + id + ",\"recheck\":2}");
    assertThat(((Number) rows.getFirst().get("priority")).intValue()).isEqualTo(TaskPriority.LIVE.code());
    Instant at = ((Timestamp) rows.getFirst().get("run_after")).toInstant();
    assertThat(Duration.between(works.get(id).firstSeenAt().plus(Duration.ofDays(30)), at).abs())
        .isLessThan(Duration.ofSeconds(1));

    // running it again does not add a second task
    handler.handle(task(id));
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isEqualTo(1);

    // a work first seen today is re-checked at +7 days
    long fresh = work(source("FOLLOWED"), "T", "A", null, Instant.now());
    handler.handle(task(fresh));
    assertThat(jdbc.queryForObject("SELECT dedup_key FROM task WHERE dedup_key LIKE ?", String.class,
        "content:" + fresh + ":%")).isEqualTo("content:" + fresh + ":recheck:1");
  }

  @Test
  void noRecheckOutsideTheRules() throws Exception {
    handler.handle(task(work(source("CANDIDATE"), "T", "A", null, Instant.now())));
    handler.handle(task(work(null, "T", "A", null, Instant.now())));
    handler.handle(task(work(source("FOLLOWED"), "T", "A", null, Instant.now().minus(Duration.ofDays(91)))));
    handler.handle(task(work(source("FOLLOWED"), "T", "A", null, Instant.now().minus(Duration.ofDays(90)).minusSeconds(5))));
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero();
  }

  /** Today in UTC, as the handler sees it; Postgres current_date follows the session time zone. */
  private static LocalDate utcToday() {
    return LocalDate.now(ZoneOffset.UTC);
  }

  @Test
  void noRecheckForBackfillOrOldPublications() throws Exception {
    long src = source("FOLLOWED");
    long backfill = work(src, "T", "A", null, Instant.now());
    jdbc.update("UPDATE work SET origin = 'BACKFILL' WHERE id = ?", backfill);
    long old = work(src, "T", "A", null, Instant.now());
    jdbc.update("UPDATE work SET publication_date = ? WHERE id = ?", utcToday().minusDays(91), old);
    handler.handle(task(backfill));
    handler.handle(task(old));
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero();

    // recent and undated LIVE or ONBOARDING works are still re-checked
    long recent = work(src, "T", "A", null, Instant.now());
    jdbc.update("UPDATE work SET publication_date = ?, origin = 'ONBOARDING' WHERE id = ?", utcToday().minusDays(89), recent);
    long undated = work(src, "T", "A", null, Instant.now());
    handler.handle(task(recent));
    handler.handle(task(undated));
    assertThat(jdbc.queryForList("SELECT dedup_key FROM task WHERE type = 'RESOLVE_CONTENT' ORDER BY dedup_key", String.class))
        .containsExactlyInAnyOrder("content:" + recent + ":recheck:1", "content:" + undated + ":recheck:1");
  }

  @Test
  void aRecheckOfAWorkThatNoLongerQualifiesResolvesOnceAndSchedulesNothing() throws Exception {
    // queued while the work qualified; by the time it runs, the publication is older than 90 days
    long id = work(source("FOLLOWED"), "T", "A", null, Instant.now().minus(Duration.ofDays(10)));
    jdbc.update("UPDATE work SET publication_date = ? WHERE id = ?", utcToday().minusDays(100), id);
    handler.handle(new Task(1, "RESOLVE_CONTENT", "{\"workId\":" + id + ",\"recheck\":1}", TaskPriority.LIVE, null,
        1, Instant.now(), null, null, null, "content:" + id + ":recheck:1", null));
    assertThat(works.get(id).state()).isEqualTo("CONTENT_RESOLVED");
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero();
  }

  @Test
  void noTitleNoAbstractIsNoText() throws Exception {
    long id = work(source("FOLLOWED"), null, null, null, Instant.now());
    handler.handle(task(id));
    Work w = works.get(id);
    assertThat(w.state()).isEqualTo("CONTENT_RESOLVED");
    assertThat(w.textLevel()).isEqualTo("NO_TEXT");
    assertThat(contents.listByWork(id)).isEmpty();
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero();
  }

  /** A failing and a budget-exhausted route are skipped; the fulltext of a non-open licence is kept as hashes only. */
  @Test
  void routesAreTriedInOrderAndClosedFulltextIsNotStored() throws Exception {
    ContentRoute broken = route("PENSOFT", w -> { throw new IllegalStateException("boom"); });
    ContentRoute broke = route("EUROPEPMC", w -> { throw new BudgetExhaustedException(Instant.now()); });
    Document doc = new Document("work:x", null, List.of(), Map.of());
    ContentRoute good = route("PMC", w -> Optional.of(new FetchedContent("PMC", "JATS",
        "<article/>".getBytes(StandardCharsets.UTF_8), doc, "CC BY-NC 4.0", "https://example.org/x", true)));
    ResolveContentHandler h = new ResolveContentHandler(List.of(broken, broke, good, route("OPENALEX_TEI", w -> {
      throw new AssertionError("a later route must not run after a win");
    })), works, sources, contents, blobs, policy, spool, index, queue, tx, Clock.systemUTC());

    long id = work(source("FOLLOWED"), "T", "A", "cc-by", Instant.now());
    h.handle(task(id));
    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
    var rows = contents.listByWork(id);
    assertThat(rows).extracting("route").containsExactlyInAnyOrder("PMC", "ABSTRACT");
    var pmc = rows.stream().filter(c -> c.route().equals("PMC")).findFirst().get();
    assertThat(pmc.retained()).isFalse();
    assertThat(blobs.exists(pmc.rawSha256())).isFalse();
    assertThat(blobs.exists(pmc.docSha256())).isFalse();
    assertThat(blobCount()).isEqualTo(2); // only the open abstract
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero(); // fulltext: no re-check
  }

  @Test
  void fulltextIsNotDowngradedByAFailingRoute() throws Exception {
    Document doc = new Document("work:x", null, List.of(), Map.of());
    ContentRoute good = route("PMC", w -> Optional.of(new FetchedContent("PMC", "JATS",
        "<article/>".getBytes(StandardCharsets.UTF_8), doc, "cc-by", "https://example.org/x", true)));
    ContentRoute flaky = route("PMC", w -> { throw new IllegalStateException("flaky"); });
    long id = work(source("FOLLOWED"), "T", "A", "cc-by", Instant.now());
    new ResolveContentHandler(List.of(good), works, sources, contents, blobs, policy, spool, index, queue, tx, Clock.systemUTC())
        .handle(task(id));
    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");

    new ResolveContentHandler(List.of(flaky), works, sources, contents, blobs, policy, spool, index, queue, tx, Clock.systemUTC())
        .handle(task(id));
    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
    assertThat(contents.listByWork(id)).hasSize(2);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero();
  }

  /** The task's time limit: whatever a route makes of the interrupt, no other route is asked and nothing is stored. */
  @Test
  void anInterruptedRunEndsWithoutAResult() throws Exception {
    java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
    ContentRoute next = route("PDF", w -> {
      asked.incrementAndGet();
      return Optional.empty();
    });
    long id = work(source("FOLLOWED"), "T", "A", "cc-by", Instant.now());
    List<RuntimeException> thrown = List.of(
        new org.catalogueoflife.garrulus.indexer.http.HttpProblem(java.net.URI.create("https://a.example/x"), 0, false,
            "Interrupted", null),
        new org.catalogueoflife.garrulus.indexer.task.ServiceOutageException("GROBID", Instant.now()),
        new IllegalStateException("Interrupted while waiting for the host limiter"));
    for (RuntimeException e : thrown) {
      ContentRoute cut = route("PMC", w -> {
        Thread.currentThread().interrupt();
        throw e;
      });
      for (List<ContentRoute> routes : List.of(List.of(cut, next), List.of(cut))) {
        try {
          org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ResolveContentHandler(routes, works, sources,
              contents, blobs, policy, spool, index, queue, tx, Clock.systemUTC()).handle(task(id)))
              .hasMessage("Interrupted while looking for the text of work " + id);
        } finally {
          Thread.interrupted();
        }
      }
    }
    assertThat(asked).hasValue(0);
    assertThat(works.get(id).textLevel()).isNull();
    assertThat(contents.listByWork(id)).isEmpty();
    assertThat(count("SELECT count(*) FROM task")).isZero(); // no recheck, no repeat: the task itself is tried again
  }

  @Test
  void laterStateIsNotMovedBackwards() throws Exception {
    long id = work(null, "T", "A", null, Instant.now());
    jdbc.update("UPDATE work SET state = 'NAMES_FOUND' WHERE id = ?", id);
    handler.handle(task(id));
    Work w = works.get(id);
    assertThat(w.state()).isEqualTo("NAMES_FOUND");
    assertThat(w.textLevel()).isEqualTo("ABSTRACT_ONLY");
  }

  /** Full text arriving for an INDEXED work changes content and text level only: it stays INDEXED and listed. */
  @Test
  void indexedWorkStaysIndexedWhenFullTextArrives() throws Exception {
    Document doc = new Document("work:x", null, List.of(), Map.of());
    ContentRoute good = route("PMC", w -> Optional.of(new FetchedContent("PMC", "JATS",
        "<article/>".getBytes(StandardCharsets.UTF_8), doc, "cc-by", "https://example.org/x", true)));
    long id = work(null, "T", "A", "cc-by", Instant.now());
    long ns = index.nameStringId("BOLD:AAA0001", "OTU", null);
    jdbc.update("UPDATE work SET state = 'INDEXED', text_level = 'ABSTRACT_ONLY', names_doc_sha = ?, "
        + "indexed_at = now() WHERE id = ?", "0".repeat(64), id);
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, snippet) VALUES (?, ?, 'b1', 'ABSTRACT', 0, 1, 'x', 1, 'x')", id, ns);

    new ResolveContentHandler(List.of(good), works, sources, contents, blobs, policy, spool, index, queue, tx,
        Clock.systemUTC()).handle(task(id));

    Work w = works.get(id);
    assertThat(w.state()).isEqualTo("INDEXED");
    assertThat(w.textLevel()).isEqualTo("FULLTEXT");
    assertThat(index.mentions(id)).hasSize(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isEqualTo(1);
  }

  /** A document already named into the pending index is not named again. */
  @Test
  void pendingDocumentIsNotNamedAgain() throws Exception {
    long id = work(null, "T", "A", "cc-by", Instant.now());
    handler.handle(task(id));
    String chosen = jdbc.queryForObject("SELECT doc_sha256 FROM content WHERE work_id = ?", String.class, id);
    long run = jdbc.queryForObject("INSERT INTO finder_run (name, version, config_hash) VALUES ('stub', '1', 'x') "
        + "ON CONFLICT (name, version, config_hash, dictionary_key) DO UPDATE SET name = EXCLUDED.name RETURNING id",
        Long.class);
    jdbc.update("UPDATE work SET state = 'INDEXED', names_doc_sha = ?, current_finder_run = ?, pending_doc_sha = ?, "
        + "pending_finder_run = ? WHERE id = ?", "0".repeat(64), run, chosen, run, id);
    jdbc.update("DELETE FROM task");

    handler.handle(task(id));

    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isZero();
    assertThat(works.get(id).state()).isEqualTo("INDEXED");
  }

  // ---- the abstract top-up chain ----

  private ResolveContentHandler withTopUps(List<ContentRoute> routes,
      org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUp... ups) {
    var chain = new org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUps(List.of(ups), works, lookups,
        texts, parallelTexts, languages, tx, Clock.systemUTC());
    return new ResolveContentHandler(routes, works, sources, contents, blobs, policy, spool, index, queue, tx,
        Clock.systemUTC(), chain);
  }

  private org.catalogueoflife.garrulus.indexer.content.topup.EuropePmcAbstract europePmc(WireMockRuntimeInfo w) {
    return new org.catalogueoflife.garrulus.indexer.content.topup.EuropePmcAbstract(http(), identifiers,
        w.getHttpBaseUrl(), true);
  }

  private long noAbstractWork(String doi) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, license, origin) VALUES (?, 'Aus bus sp. nov.', 'cc-by', 'LIVE') RETURNING id",
        Long.class, doi);
  }

  private static void europePmcAbstract() {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withBody(fixture("europepmc/search-core-abstract.json"))));
  }

  @Test
  void europePmcFillsMissingAbstract(WireMockRuntimeInfo w) throws Exception {
    europePmcAbstract();
    long id = noAbstractWork("10.1234/abc.1");

    withTopUps(List.of(), europePmc(w)).handle(task(id));

    Work work = works.get(id);
    assertThat(work.abstractJats()).contains("Aus bus");
    assertThat(work.abstractJatsSource()).isEqualTo("EUROPEPMC");
    assertThat(work.textLevel()).isEqualTo("ABSTRACT_ONLY");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isEqualTo(1);
    assertThat(lookups.triedSince(id, "EUROPEPMC", Instant.now().minus(Duration.ofMinutes(1)))).isTrue();
    assertThat(jdbc.queryForObject("SELECT found FROM text_lookup WHERE work_id = ? AND service = 'EUROPEPMC'",
        Boolean.class, id)).isTrue();
  }

  /** The ABSTRACT row is built from the work read again after the top-up, not from the one read at the start. */
  @Test
  void topUpAbstractIsNamed(WireMockRuntimeInfo w) throws Exception {
    europePmcAbstract();
    long id = noAbstractWork("10.1234/abc.1");

    withTopUps(List.of(), europePmc(w)).handle(task(id));

    var abs = contents.listByWork(id).stream().filter(c -> c.route().equals("ABSTRACT")).findFirst().orElseThrow();
    assertThat(new String(blobs.get(abs.docSha256()).orElseThrow(), StandardCharsets.UTF_8)).contains("A new species");
    String namesDoc = jdbc.queryForObject("SELECT payload::text FROM task WHERE type = 'FIND_NAMES'", String.class);
    assertThat(namesDoc.replace(" ", "")).contains("\"workId\":" + id);
  }

  private static final String ABSTRACT = "Aus bus sp. nov. is described from Japan.";

  /** As CiNii: asked afterwards about the history. */
  private org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUp slow(
      java.util.concurrent.atomic.AtomicInteger asked,
      java.util.function.Supplier<Optional<org.catalogueoflife.garrulus.indexer.content.topup.TopUpResult>> answer) {
    return new org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUp() {
      @Override public String service() { return "CINII"; }
      @Override public boolean enabled() { return true; }
      @Override public boolean applies(Work w, Source s) { return true; }
      @Override public boolean later(Work w) { return "BACKFILL".equals(w.origin()); }
      @Override public Optional<org.catalogueoflife.garrulus.indexer.content.topup.TopUpResult> fetch(Work w, Source s) {
        asked.incrementAndGet();
        return answer.get();
      }
    };
  }

  private static Optional<org.catalogueoflife.garrulus.indexer.content.topup.TopUpResult> found() {
    return Optional.of(new org.catalogueoflife.garrulus.indexer.content.topup.TopUpResult(ABSTRACT, null, null, "CINII",
        List.of(), null));
  }

  private TopUpAbstractHandler later(org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUp up) {
    var chain = new org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUps(List.of(up), works, lookups,
        texts, parallelTexts, languages, tx, Clock.systemUTC());
    return new TopUpAbstractHandler(chain, withTopUps(List.of(), up), works, sources);
  }

  private long historyWork() {
    long id = noAbstractWork("10.1234/slow.1");
    jdbc.update("UPDATE work SET origin = 'BACKFILL' WHERE id = ?", id);
    return id;
  }

  @Test
  void theHistoryDoesNotWaitForASlowAbstractService() throws Exception {
    var asked = new java.util.concurrent.atomic.AtomicInteger();
    var up = slow(asked, ResolveContentHandlerIT::found);
    long id = historyWork();
    Task run = run(id, TaskPriority.BACKFILL, "");

    withTopUps(List.of(), up).handle(run);

    assertThat(asked.get()).isZero();
    assertThat(works.get(id).textLevel()).isEqualTo("TITLE_ONLY");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT dedup_key FROM task WHERE type = 'TOP_UP_ABSTRACT' AND priority = "
        + TaskPriority.BACKFILL.code(), String.class)).isEqualTo("topup:" + id);
    withTopUps(List.of(), up).handle(run); // delivered again
    assertThat(count("SELECT count(*) FROM task WHERE type = 'TOP_UP_ABSTRACT'")).isEqualTo(1);

    jdbc.update("DELETE FROM task");
    later(up).handle(run);

    assertThat(asked.get()).isEqualTo(1);
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    assertThat(works.get(id).abstractText()).isEqualTo(ABSTRACT);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isEqualTo(1);
    // delivered again after it ended between the abstract and the names
    jdbc.update("DELETE FROM task");
    later(up).handle(run);
    assertThat(asked.get()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isEqualTo(1);
    withTopUps(List.of(), up).handle(run); // it has an abstract: nothing is left to ask
    assertThat(count("SELECT count(*) FROM task WHERE type = 'TOP_UP_ABSTRACT'")).isZero();
  }

  @Test
  void aSlowServiceWithoutTheAbstractIsAskedOnce() throws Exception {
    var asked = new java.util.concurrent.atomic.AtomicInteger();
    var up = slow(asked, Optional::empty);
    long id = historyWork();
    later(up).handle(run(id, TaskPriority.BACKFILL, ""));
    withTopUps(List.of(), up).handle(run(id, TaskPriority.BACKFILL, ""));

    assertThat(asked.get()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'TOP_UP_ABSTRACT'")).isZero();
  }

  @Test
  void aSlowServiceThatIsDownIsWaitedForWithoutHoldingTheArticle() throws Exception {
    var up = slow(new java.util.concurrent.atomic.AtomicInteger(), () -> {
      throw new ServiceOutageException("CINII", Instant.now().plusSeconds(60));
    });
    long id = historyWork();

    withTopUps(List.of(), up).handle(run(id, TaskPriority.BACKFILL, ""));
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero(); // no repeat of the article
    assertThatThrownBy(() -> later(up).handle(run(id, TaskPriority.BACKFILL, "")))
        .isInstanceOf(ServiceOutageException.class);
    assertThat(count("SELECT count(*) FROM text_lookup WHERE work_id = " + id)).isZero();
  }

  @Test
  void aNewArticleAsksTheSlowServiceAtOnce() throws Exception {
    var asked = new java.util.concurrent.atomic.AtomicInteger();
    long id = noAbstractWork("10.1234/slow.2");

    withTopUps(List.of(), slow(asked, ResolveContentHandlerIT::found)).handle(run(id, TaskPriority.LIVE, ""));

    assertThat(asked.get()).isEqualTo(1);
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'TOP_UP_ABSTRACT'")).isZero();
  }

  /** An abstract that comes after a full text is kept, the names stay those of the full text. */
  @Test
  void aLateAbstractLeavesAFullTextAlone() throws Exception {
    long id = historyWork();
    jdbc.update("INSERT INTO content (work_id, route, kind, retained, raw_sha256, doc_sha256) "
        + "VALUES (?, 'PMC', 'JATS', false, repeat('a', 64), repeat('b', 64))", id);
    jdbc.update("UPDATE work SET text_level = 'FULLTEXT', names_doc_sha = repeat('b', 64) WHERE id = ?", id);

    later(slow(new java.util.concurrent.atomic.AtomicInteger(), ResolveContentHandlerIT::found))
        .handle(run(id, TaskPriority.BACKFILL, ""));

    assertThat(works.get(id).textLevel()).isEqualTo("FULLTEXT");
    assertThat(works.get(id).abstractText()).isEqualTo(ABSTRACT);
    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isZero();
  }

  @Test
  void triedWithin180DaysSkipped(WireMockRuntimeInfo w) throws Exception {
    europePmcAbstract();
    long id = noAbstractWork("10.1234/abc.1");
    jdbc.update("INSERT INTO text_lookup (work_id, service, tried_at, found) VALUES (?, 'EUROPEPMC', now() - interval '179 days', false)", id);

    withTopUps(List.of(), europePmc(w)).handle(task(id));

    verify(0, getRequestedFor(urlPathEqualTo("/rest/search")));
    assertThat(works.get(id).abstractJats()).isNull();
    assertThat(works.get(id).textLevel()).isEqualTo("TITLE_ONLY"); // the title alone

    jdbc.update("UPDATE text_lookup SET tried_at = now() - interval '181 days' WHERE work_id = ?", id);
    withTopUps(List.of(), europePmc(w)).handle(task(id));
    verify(1, getRequestedFor(urlPathEqualTo("/rest/search")));
    assertThat(works.get(id).abstractJats()).contains("Aus bus");
  }

  @Test
  void existingAbstractNeverReplaced(WireMockRuntimeInfo w) throws Exception {
    europePmcAbstract();
    long id = freeWork("10.1234/abc.1", null, "The harvest's own abstract.");

    withTopUps(List.of(), europePmc(w)).handle(task(id));

    verify(0, getRequestedFor(urlPathEqualTo("/rest/search")));
    assertThat(works.get(id).abstractText()).isEqualTo("The harvest's own abstract.");
    assertThat(works.get(id).abstractJats()).isNull();
    // and a top-up that finds an abstract after another one filled the work cannot replace it either
    assertThat(jdbc.update("UPDATE work SET abstract = abstract WHERE id = ?", id)).isEqualTo(1);
    assertThat(works.fillAbstract(id, "other", null, "SPRINGER")).isZero();
  }

  @Test
  void outageNotRemembered(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")));
    long id = noAbstractWork("10.1234/abc.1");

    withTopUps(List.of(), europePmc(w)).handle(task(id)); // not a reprocess: logged and skipped

    assertThat(count("SELECT count(*) FROM text_lookup")).isZero();
    assertThat(works.get(id).state()).isEqualTo("CONTENT_RESOLVED");
  }

  @Test
  void outageOnReprocessDefersTheTask(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")));
    Document doc = new Document("work:x", null, List.of(), Map.of());
    ContentRoute good = route("PMC", x -> Optional.of(new FetchedContent("PMC", "JATS",
        "<article/>".getBytes(StandardCharsets.UTF_8), doc, "cc-by", "https://example.org/x", true)));
    long id = noAbstractWork("10.1234/abc.1");

    var h = withTopUps(List.of(good), europePmc(w));
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> h.handle(new Task(1, "RESOLVE_CONTENT",
        "{\"workId\":" + id + ",\"reprocess\":true}", TaskPriority.LIVE, null, 1, Instant.now(), null, null, null,
        "x", null))).isInstanceOf(org.catalogueoflife.garrulus.indexer.task.ServiceOutageException.class);

    assertThat(count("SELECT count(*) FROM text_lookup")).isZero();
  }

  @Test
  void aMissIsRemembered(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withBody(fixture("europepmc/search-empty.json"))));
    long id = noAbstractWork("10.1234/abc.1");

    withTopUps(List.of(), europePmc(w)).handle(task(id));

    assertThat(jdbc.queryForObject("SELECT found FROM text_lookup WHERE work_id = ? AND service = 'EUROPEPMC'",
        Boolean.class, id)).isFalse();
  }

  @Test
  void scieloAddsParallelsAndDeclaredLanguage(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/works/10.1590/s1984-4689.v42.e24044"))
        .willReturn(aResponse().withBody(fixture("scielo/crossref-work-S1984-46702025000100400.json"))));
    stubFor(get(urlPathEqualTo("/api/v1/article/"))
        .willReturn(aResponse().withBody(fixture("scielo/article-S1984-46702025000100400.json"))));
    long src = jdbc.queryForObject("INSERT INTO source (title, tier, origin, issns) VALUES ('Linguas', 'FOLLOWED', 'MANUAL', "
        + "ARRAY['1984-4670']) RETURNING id", Long.class);
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, title, abstract, abstract_source, year, "
        + "publication_date, origin) VALUES ('10.1590/s1984-4689.v42.e24044', ?, 'Filogenia e taxonomia', "
        + "'Um resumo que ja existe.', 'CROSSREF_JATS', 2025, '2025-01-16', 'LIVE') RETURNING id", Long.class, src);
    var scielo = new org.catalogueoflife.garrulus.indexer.content.topup.ScieloAbstract(http(),
        new org.catalogueoflife.garrulus.indexer.content.topup.ScieloPids(
            new org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient(http(), null, w.getHttpBaseUrl()), null,
            java.time.Clock.systemUTC(), 0),
        w.getHttpBaseUrl(), "10.1590/=scl");

    withTopUps(List.of(), scielo).handle(task(id));

    assertThat(works.get(id).abstractText()).isEqualTo("Um resumo que ja existe."); // never replaced
    assertThat(jdbc.queryForList("SELECT field || ':' || lang || ':' || kind || ':' || source FROM work_text "
        + "WHERE work_id = ? ORDER BY 1", String.class, id)).containsExactly("ABSTRACT:en:PARALLEL:SCIELO",
        "ABSTRACT:pt:PARALLEL:SCIELO", "TITLE:en:PARALLEL:SCIELO", "TITLE:pt:PARALLEL:SCIELO");
    assertThat(jdbc.queryForList("SELECT kind || ':' || source || ':' || lang FROM work_language_evidence WHERE work_id = ?",
        String.class, id)).contains("DECLARED:SCIELO:en");
    assertThat(jdbc.queryForObject("SELECT found FROM text_lookup WHERE work_id = ? AND service = 'SCIELO'",
        Boolean.class, id)).isTrue();

    // asked once per work: a second resolve within the period does not ask again
    withTopUps(List.of(), scielo).handle(task(id));
    verify(1, getRequestedFor(urlPathEqualTo("/api/v1/article/")));
  }

  @Test
  void aSpentBudgetOfTheTeiRouteDefersATeiRun() throws Exception {
    ContentRoute tei = route("OPENALEX_TEI", x -> { throw new BudgetExhaustedException(Instant.parse("2030-01-02T00:05:00Z")); });
    long id = work(source("FOLLOWED"), "T", "A", "cc-by", Instant.now());
    var h = withTopUps(List.of(tei));
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> h.handle(new Task(1, "RESOLVE_CONTENT",
        "{\"workId\":" + id + ",\"tei\":true}", TaskPriority.LIVE, null, 1, Instant.now(), null, null, null, "x",
        null))).isInstanceOfSatisfying(org.catalogueoflife.garrulus.indexer.task.ServiceOutageException.class,
        e -> assertThat(e.retryAt()).isEqualTo(Instant.parse("2030-01-02T00:05:00Z")));
    // a run that was not queued for TEI just goes on without it
    withTopUps(List.of(tei)).handle(task(id));
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
  }

  @Test
  void noTextWorkIsRecheckedWhenATopUpWasDown(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")));
    long src = source("FOLLOWED");
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, origin, first_seen_at) VALUES ('10.1234/nt.1', ?, "
        + "'LIVE', now()) RETURNING id", Long.class, src);

    withTopUps(List.of(), europePmc(w)).handle(task(id));

    assertThat(works.get(id).textLevel()).isEqualTo("NO_TEXT");
    assertThat(resolveTasks()).extracting(t -> t.get("dedup_key"))
        .containsExactly("content:" + id + ":recheck:1", "content:" + id + ":retry:1");

    // a definite miss is not retried
    jdbc.update("DELETE FROM task");
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withBody(fixture("europepmc/search-empty.json"))));
    withTopUps(List.of(), europePmc(w)).handle(task(id));
    assertThat(count("SELECT count(*) FROM task WHERE type = 'RESOLVE_CONTENT'")).isZero();
  }

  @Test
  void noTextWorkIsRecheckedWhenATopUpsCapWasSpent() throws Exception {
    var capped = new org.catalogueoflife.garrulus.indexer.content.topup.AbstractTopUp() {
      @Override public String service() { return "SPRINGER"; }
      @Override public boolean enabled() { return true; }
      @Override public boolean applies(Work x, org.catalogueoflife.garrulus.store.source.Source s) { return true; }
      @Override public java.util.Optional<org.catalogueoflife.garrulus.indexer.content.topup.TopUpResult> fetch(
          Work x, org.catalogueoflife.garrulus.store.source.Source s) {
        throw new BudgetExhaustedException("SPRINGER_META", Instant.now().plus(java.time.Duration.ofHours(3)));
      }
    };
    long src = source("FOLLOWED");
    long id = jdbc.queryForObject("INSERT INTO work (doi, source_id, origin, first_seen_at) VALUES ('10.1234/nt.2', ?, "
        + "'LIVE', now()) RETURNING id", Long.class, src);

    withTopUps(List.of(), capped).handle(task(id));

    assertThat(works.get(id).textLevel()).isEqualTo("NO_TEXT");
    assertThat(jdbc.queryForObject("SELECT dedup_key FROM task WHERE type = 'RESOLVE_CONTENT'", String.class))
        .isEqualTo("content:" + id + ":recheck:1");
    assertThat(count("SELECT count(*) FROM text_lookup WHERE work_id = " + id)).isZero(); // a spent cap is no answer
  }

  private Task run(long workId, TaskPriority priority, String more) {
    return new Task(1, "RESOLVE_CONTENT", "{\"workId\":" + workId + more + "}", priority, null, 1, Instant.now(), null,
        null, null, "x", null);
  }

  private List<Map<String, Object>> resolveTasks() {
    return jdbc.queryForList("SELECT dedup_key, payload::text AS payload, priority, run_after FROM task "
        + "WHERE type = 'RESOLVE_CONTENT' ORDER BY dedup_key");
  }

  /** The host of the work's PDF is busy: the abstract is stored and named now, the PDF asked again at the host's turn. */
  @Test
  void aBusyPdfHostIsAskedAgainAtItsTurn() throws Exception {
    Instant turn = Instant.now().plus(Duration.ofHours(9)).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
    ContentRoute pdf = route("PDF", x -> {
      throw new org.catalogueoflife.garrulus.indexer.task.ServiceOutageException(
          org.catalogueoflife.garrulus.indexer.content.pdf.PdfRoute.HOST_BUSY, turn);
    });
    long id = work(null, "Aus bus", "An abstract.", "cc-by", Instant.now());
    jdbc.update("UPDATE work SET origin = 'BACKFILL' WHERE id = ?", id);

    withTopUps(List.of(pdf)).handle(run(id, TaskPriority.BACKFILL, ",\"freeOnly\":true"));

    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    assertThat(count("SELECT count(*) FROM task WHERE type = 'FIND_NAMES'")).isEqualTo(1);
    Map<String, Object> next = resolveTasks().getFirst();
    assertThat(resolveTasks()).hasSize(1);
    assertThat(next.get("dedup_key")).isEqualTo("content:" + id + ":retry:1");
    assertThat(next.get("payload").toString().replace(" ", ""))
        .isEqualTo("{\"busy\":1,\"retry\":1,\"workId\":" + id + ",\"freeOnly\":true}");
    assertThat(((Number) next.get("priority")).intValue()).isEqualTo(TaskPriority.BACKFILL.code());
    assertThat(((Timestamp) next.get("run_after")).toInstant()).isEqualTo(turn);

    // busy again and again: from the fourth time on further apart than the host's turn (9 hours here)
    Duration[] least = {null, null, Duration.ofHours(6), Duration.ofDays(1), Duration.ofDays(3)};
    for (int k = 1; k <= 5; k++) {
      jdbc.update("DELETE FROM task");
      Instant before = Instant.now();
      withTopUps(List.of(pdf)).handle(run(id, TaskPriority.BACKFILL,
          ",\"freeOnly\":true,\"retry\":" + k + ",\"busy\":" + k));
      Map<String, Object> t = resolveTasks().getFirst();
      assertThat(resolveTasks()).hasSize(1);
      assertThat(t.get("dedup_key")).isEqualTo("content:" + id + ":retry:" + (k + 1));
      Instant at = ((Timestamp) t.get("run_after")).toInstant();
      if (k <= 3) assertThat(at).isEqualTo(turn);
      else assertThat(at).isBetween(before.plus(least[k - 1]).minusMillis(1), Instant.now().plus(least[k - 1]));
    }
    // the sixth repeat is the last: PDF_PENDING has the candidate from then on
    jdbc.update("DELETE FROM task");
    withTopUps(List.of(pdf)).handle(run(id, TaskPriority.BACKFILL, ",\"freeOnly\":true,\"retry\":6,\"busy\":6"));
    assertThat(resolveTasks()).isEmpty();

    // a new article does not wait behind the backfill's queue for that host
    long live = work(null, "Aus bus", "An abstract.", "cc-by", Instant.now());
    withTopUps(List.of(pdf)).handle(run(live, TaskPriority.LIVE, ""));
    assertThat(((Timestamp) resolveTasks().getFirst().get("run_after")).toInstant())
        .isBefore(Instant.now().plus(Duration.ofMinutes(61)));
  }

  /**
   * Europe PMC is down while a backfill work is resolved: nothing else would ever ask for it again, so the run is
   * repeated 6 hours, a day and 3 days later.
   */
  @Test
  void anOutageRepeatsTheRunOfABackfillWork(WireMockRuntimeInfo w) throws Exception {
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withStatus(503).withHeader("Retry-After", "0")));
    long id = noAbstractWork("10.1234/abc.1");
    jdbc.update("UPDATE work SET origin = 'BACKFILL' WHERE id = ?", id);
    String[] payloads = {"", ",\"retry\":1", ",\"retry\":2"};
    Duration[] delays = {Duration.ofHours(6), Duration.ofDays(1), Duration.ofDays(3)};
    for (int i = 0; i < 3; i++) {
      jdbc.update("DELETE FROM task");
      Instant before = Instant.now();
      // once as a top-up that is down, else as a full-text route
      ContentRoute down = route("EUROPEPMC", x -> {
        throw new org.catalogueoflife.garrulus.indexer.http.HttpProblem(java.net.URI.create("http://x"), 503, true,
            "HTTP 503", null);
      });
      var h = i == 0 ? withTopUps(List.of(), europePmc(w)) : withTopUps(List.of(down));

      h.handle(run(id, TaskPriority.BACKFILL, ",\"freeOnly\":true" + payloads[i]));

      assertThat(works.get(id).textLevel()).isEqualTo("TITLE_ONLY");
      assertThat(resolveTasks()).hasSize(1);
      Map<String, Object> t = resolveTasks().getFirst();
      assertThat(t.get("dedup_key")).isEqualTo("content:" + id + ":retry:" + (i + 1));
      assertThat(t.get("payload").toString()).contains("\"freeOnly\": true");
      assertThat(((Number) t.get("priority")).intValue()).isEqualTo(TaskPriority.BACKFILL.code());
      Instant at = ((Timestamp) t.get("run_after")).toInstant();
      assertThat(at).isBetween(before.plus(delays[i]).minusMillis(1), Instant.now().plus(delays[i]));
    }
    jdbc.update("DELETE FROM task");
    withTopUps(List.of(), europePmc(w)).handle(run(id, TaskPriority.BACKFILL, ",\"retry\":3"));
    assertThat(resolveTasks()).isEmpty();

    // Europe PMC answers again: nothing more to repeat
    stubFor(get(urlPathEqualTo("/rest/search")).willReturn(aResponse().withBody(fixture("europepmc/search-empty.json"))));
    withTopUps(List.of(), europePmc(w)).handle(run(id, TaskPriority.BACKFILL, ",\"retry\":1"));
    assertThat(resolveTasks()).isEmpty();
  }

  /** A work sent away by a busy PDF host still has its three repeats after an outage, and the other way round. */
  @Test
  void busyHostsAndOutagesAreCountedApart() throws Exception {
    Instant turn = Instant.now().plus(Duration.ofMinutes(5)).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
    ContentRoute busy = route("PDF", x -> {
      throw new org.catalogueoflife.garrulus.indexer.task.ServiceOutageException(
          org.catalogueoflife.garrulus.indexer.content.pdf.PdfRoute.HOST_BUSY, turn);
    });
    ContentRoute down = route("EUROPEPMC", x -> {
      throw new org.catalogueoflife.garrulus.indexer.http.HttpProblem(java.net.URI.create("http://x"), 503, true,
          "HTTP 503", null);
    });
    long id = work(null, "Aus bus", "An abstract.", "cc-by", Instant.now());
    record Case(List<ContentRoute> routes, String payload, String next, @org.jspecify.annotations.Nullable Duration after) {}
    for (Case c : List.of(
        // the first outage after three busy turns: 6 hours, as if it were the first repeat
        new Case(List.of(down), ",\"retry\":3,\"busy\":3", "{\"busy\":3,\"retry\":4,\"workId\":" + id + "}", Duration.ofHours(6)),
        // busy for the first time after all three outages
        new Case(List.of(busy), ",\"retry\":3", "{\"busy\":1,\"retry\":4,\"workId\":" + id + "}", null),
        // both at once count as an outage, while one is left
        new Case(List.of(down, busy), ",\"retry\":1", "{\"retry\":2,\"workId\":" + id + "}", Duration.ofDays(1)),
        new Case(List.of(down, busy), ",\"retry\":3", "{\"busy\":1,\"retry\":4,\"workId\":" + id + "}", null))) {
      jdbc.update("DELETE FROM task");
      Instant before = Instant.now();

      withTopUps(c.routes()).handle(run(id, TaskPriority.BACKFILL, c.payload()));

      assertThat(resolveTasks()).hasSize(1);
      Map<String, Object> t = resolveTasks().getFirst();
      assertThat(t.get("payload").toString().replace(" ", "")).isEqualTo(c.next());
      Instant at = ((Timestamp) t.get("run_after")).toInstant();
      if (c.after() == null) assertThat(at).isEqualTo(turn);
      else assertThat(at).isBetween(before.plus(c.after()).minusMillis(1), Instant.now().plus(c.after()));
    }
    jdbc.update("DELETE FROM task");
    withTopUps(List.of(down)).handle(run(id, TaskPriority.BACKFILL, ",\"retry\":7,\"busy\":4"));
    assertThat(resolveTasks()).isEmpty(); // three outages were repeated already
  }

  /** The candidates whose hosts were down are PDF_PENDING's, daily. */
  @Test
  void downPdfHostsRepeatNothing() throws Exception {
    ContentRoute pdf = route("PDF", x -> {
      throw new org.catalogueoflife.garrulus.indexer.task.ServiceOutageException(
          org.catalogueoflife.garrulus.indexer.content.pdf.PdfRoute.HOSTS_DOWN, Instant.now().plusSeconds(1800));
    });
    long id = work(null, "Aus bus", "An abstract.", "cc-by", Instant.now());
    withTopUps(List.of(pdf)).handle(run(id, TaskPriority.BACKFILL, ""));
    assertThat(works.get(id).textLevel()).isEqualTo("ABSTRACT_ONLY");
    assertThat(resolveTasks()).isEmpty();
  }

  @Test
  void aTeiRunSkipsAWorkThatHasFullTextNow() throws Exception {
    ContentRoute tei = route("OPENALEX_TEI", x -> { throw new AssertionError("must not run"); });
    long id = work(source("FOLLOWED"), "T", "A", "cc-by", Instant.now());
    jdbc.update("UPDATE work SET text_level = 'FULLTEXT', state = 'INDEXED' WHERE id = ?", id);
    withTopUps(List.of(tei)).handle(new Task(1, "RESOLVE_CONTENT", "{\"workId\":" + id + ",\"tei\":true}",
        TaskPriority.REPROCESS, null, 1, Instant.now(), null, null, null, "x", null));
    assertThat(contents.listByWork(id)).isEmpty();
  }

  private interface Fetch {
    Optional<FetchedContent> get(Work w);
  }

  private static ContentRoute route(String name, Fetch f) {
    return new ContentRoute() {
      public String route() { return name; }
      public boolean applies(Work w, Source s) { return true; }
      public Optional<FetchedContent> fetch(Work w, Source s) { return f.get(w); }
    };
  }
}
