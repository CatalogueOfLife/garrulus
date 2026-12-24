package org.catalogueoflife.garrulus.indexer.registry.sample;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.catalogueoflife.garrulus.finder.api.Act;
import org.catalogueoflife.garrulus.finder.api.ActType;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.cost.OpenAlexBudget;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.finder.ReloadableNameFinder;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClientTest;
import org.catalogueoflife.garrulus.indexer.content.pdf.SamplePdfText;
import org.catalogueoflife.garrulus.indexer.layer.html.HtmlLayer;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapters;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.match.ClbClient;
import org.catalogueoflife.garrulus.indexer.stats.LevelProperties;
import org.catalogueoflife.garrulus.indexer.stats.SourceCategoriser;
import org.catalogueoflife.garrulus.indexer.match.XrReleaseService;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.store.registry.SourceSample;
import org.catalogueoflife.garrulus.store.registry.SourceSampleMapper;
import org.catalogueoflife.garrulus.store.registry.SourceSignalMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskState;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;

@WireMockTest
class SampleSourceHandlerIT extends AbstractPostgresIT {

  static final String ISSN = "1175-5326";
  static final String MATCH = "/clb/dataset/316691/match/nameusage";
  static final String ABS = "A long enough abstract that describes a revision of the genus in some detail. ";

  @Autowired SourceMapper sources;
  @Autowired SourceRouteMapper routes;
  @Autowired SourceSignalMapper signals;
  @Autowired SourceSampleMapper samples;
  @Autowired IndexMapper index;
  @Autowired ApiUsageMapper usage;
  @Autowired TransactionTemplate tx;
  @Autowired JdbcTemplate jdbc;
  @Autowired org.catalogueoflife.garrulus.store.task.TaskQueue queue;
  @Autowired org.catalogueoflife.garrulus.store.task.TaskMapper tasks;

  Clock clock = Clock.systemUTC();
  Function<Document, FinderResult> findFn;

  /** Per document: two distinct names (Carabus xyzzyus twice), one OTU, and an act when the text says "sp. nov.". */
  NameFinder finder = new NameFinder() {
    @Override
    public FinderInfo info() {
      return new FinderInfo("stub", "1", "cfg1", null);
    }

    @Override
    public FinderResult find(Document doc, FinderOptions opts) {
      return findFn.apply(doc);
    }
  };

  @BeforeEach
  void clean(WireMockRuntimeInfo w) {
    // the static stubFor/verify must reach this class's server: AbstractBackfillIT points the static default at its
    // own server and leaves it there, which once made every stub of this class miss in a full run (2026-11-29)
    WireMock.configureFor(w.getWireMock());
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM source_route");
    jdbc.update("DELETE FROM source_signal");
    jdbc.update("DELETE FROM source_sample");
    jdbc.update("DELETE FROM xr_release");
    jdbc.update("UPDATE source SET continued_by = NULL");
    jdbc.update("DELETE FROM source s WHERE NOT EXISTS (SELECT 1 FROM work w WHERE w.source_id = s.id)");
    index.addRelease(316691, "COL XR test", true);
    findFn = SampleSourceHandlerIT::standard;
  }

  private static FinderResult standard(Document doc) {
    Block b = doc.blocks().get(0);
    List<Mention> ms = new ArrayList<>();
    String t = b.text();
    ms.add(m("m1", b, "Carabus xyzzyus", NameKind.BINOMIAL));
    ms.add(new Mention("m2", b.id(), 0, 1, t.substring(0, 1), "Aus bus", NameKind.BINOMIAL, null, null, null, 0.9,
        new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of()));
    ms.add(new Mention("m3", b.id(), 0, 1, t.substring(0, 1), "Carabus xyzzyus", NameKind.BINOMIAL, null, null, null,
        0.9, new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of()));
    ms.add(new Mention("m4", b.id(), 0, 1, t.substring(0, 1), "BOLD:AAA1234", NameKind.OTU, null, null, null, 1.0,
        new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of()));
    List<Act> acts = new ArrayList<>();
    if (doc.blocks().stream().anyMatch(x -> x.text().contains("sp. nov."))) {
      acts.add(new Act("a1", ActType.SP_NOV, "sp. nov.", "m1", 0.9));
    }
    return new FinderResult(new FinderInfo("stub", "1", "cfg1", null), ms, acts, List.of(), List.of(), Map.of());
  }

  private static Mention m(String id, Block b, String name, NameKind kind) {
    return new Mention(id, b.id(), 0, 1, b.text().substring(0, 1), name, kind, null, null, null, 0.9,
        new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of());
  }

  // --- wiring -----------------------------------------------------------------------------------------------------

  private SampleSourceHandler handler(WireMockRuntimeInfo w) {
    return handler(w, finder);
  }

  private SampleSourceHandler handler(WireMockRuntimeInfo w, NameFinder f) {
    return handler(w, f, null, SamplePdfText.OFF);
  }

  private SampleSourceHandler handler(WireMockRuntimeInfo w, NameFinder f, SiteAdapter site, SamplePdfText pdfs) {
    PoliteHttp http = EuropePmcSearchClientTest.http();
    String base = w.getHttpBaseUrl();
    HarvestOutage outage = new HarvestOutage(Duration.ofMinutes(30), clock);
    OpenAlexBudget budget = new OpenAlexBudget(usage, new BigDecimal("1.00"), new BigDecimal("0.30"), clock);
    HtmlLayer html = site == null ? null
        : new HtmlLayer(http, routes, sources, null, null, new SiteAdapters(List.of(site)), clock, 50, 2000);
    SampleFetcher fetcher = new SampleFetcher(http, new CrossrefClient(http, null, base + "/crossref"),
        new OpenAlexClient(http, budget, null, base + "/openalex"),
        new OaiLayer(http, routes, sources, new MockEnvironment(), clock), routes, outage, clock, base + "/epmc",
        html, pdfs);
    ClbClient clb = new ClbClient(http, base + "/clb", outage);
    StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("finder", f));
    ObjectProvider<NameFinder> provider = beans.getBeanProvider(NameFinder.class);
    return new SampleSourceHandler(provider, fetcher, clb, new XrReleaseService(index, clb), sources, samples,
        new CandidateScorer(signals, samples, sources, new MockEnvironment()), tx, clock, LevelProperties.DEFAULTS,
        org.catalogueoflife.garrulus.indexer.service.ServiceRegister.NONE, queue);
  }

  private static Task task(long sourceId, String extra) {
    return new Task(0, SampleSourceHandler.TYPE, "{\"sourceId\":" + sourceId + extra + "}", TaskPriority.BACKFILL,
        TaskState.RUNNING, 1, null, null, null, null, null, null);
  }

  private static Task task(long sourceId) {
    return new Task(0, SampleSourceHandler.TYPE, "{\"sourceId\":" + sourceId + "}", TaskPriority.BACKFILL,
        TaskState.RUNNING, 1, null, null, null, null, null, null);
  }

  private long candidate(String openalexId, String... issns) {
    return sources.insertCandidate(new Source(null, openalexId, null, List.of(issns), "Zootaxa test", null, null, null,
        null, null, "DOAJ", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        null, null, null));
  }

  private static String fixture(String name) throws Exception {
    try (var in = SampleSourceHandlerIT.class.getResourceAsStream("/clb/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static ResponseDefinitionBuilder json(String body) {
    return aResponse().withHeader("Content-Type", "application/json").withBody(body);
  }

  private static void stubClb() throws Exception {
    stubFor(get(urlPathEqualTo(MATCH)).atPriority(10).willReturn(json(fixture("match-none.json"))));
    stubFor(get(urlPathEqualTo(MATCH)).withQueryParam("scientificName", equalTo("Carabus xyzzyus"))
        .willReturn(json(fixture("match-carabus-xyzzyus.json"))));
  }

  /** {@code n} Crossref items published in the last weeks, the first {@code withAct} of them with "sp. nov." */
  private static String crossref(int n, int withAct) {
    StringBuilder sb = new StringBuilder("{\"status\":\"ok\",\"message\":{\"items\":[");
    LocalDate d = LocalDate.now(ZoneOffset.UTC).minusDays(10);
    for (int i = 0; i < n; i++) {
      if (i > 0) sb.append(',');
      sb.append("{\"DOI\":\"10.9999/sample").append(i).append("\",\"title\":[\"Article ").append(i)
          .append(i < withAct ? " sp. nov." : "").append("\"],\"abstract\":\"<jats:p>").append(ABS)
          .append("</jats:p>\",\"type\":\"journal-article\",\"published\":{\"date-parts\":[[").append(d.getYear())
          .append(',').append(d.getMonthValue()).append(',').append(d.getDayOfMonth()).append("]]}}");
    }
    return sb.append("]}}").toString();
  }

  private static void stubCrossref(int n, int withAct) {
    stubFor(get(urlPathEqualTo("/crossref/works")).willReturn(json(crossref(n, withAct))));
  }

  private static void stubNoOtherRoutes() {
    stubFor(get(urlPathEqualTo("/epmc/rest/search")).willReturn(json("{\"hitCount\":0,\"resultList\":{\"result\":[]}}")));
    stubFor(get(urlPathEqualTo("/openalex/works")).willReturn(json("{\"results\":[],\"meta\":{}}")));
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  // --- tests ------------------------------------------------------------------------------------------------------

  @Test
  void sampleStoresAggregatesOnly(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 3);
    long id = candidate("S1", ISSN);
    signals.upsert(id, "DOAJ", "", "{}");
    int[] before = {count("work"), count("mention"), count("name_string"), count("name_match"),
        count("classification_context"), count("work_identifier"), count("name_ubiquity")};

    handler(w).handle(task(id));

    verify(getRequestedFor(urlPathEqualTo("/crossref/works"))
        .withQueryParam("filter", containing("issn:" + ISSN))
        .withQueryParam("filter", containing("type:journal-article"))
        .withQueryParam("filter", containing("from-pub-date:" + LocalDate.now(ZoneOffset.UTC).minusYears(2)))
        .withQueryParam("sort", equalTo("published")).withQueryParam("order", equalTo("desc"))
        .withQueryParam("rows", equalTo("20")));
    assertThat(count("source_sample")).isEqualTo(1);
    SourceSample s = samples.latest(id);
    assertThat(s.route()).isEqualTo("CROSSREF");
    assertThat(s.articles()).isEqualTo(6);
    assertThat(s.withAbstract()).isEqualTo(6);
    assertThat(s.namesPerArticle()).isEqualTo(2f); // two distinct names; the OTU and the repeat do not count
    assertThat(s.actShare()).isCloseTo(0.5f, within(1e-6f));
    assertThat(s.taxgroups()).startsWith("{").isNotEqualTo("{}"); // Carabus xyzzyus matched, Aus bus not
    assertThat(s.error()).isNull();
    var titles = org.catalogueoflife.garrulus.finder.api.FinderJson.mapper().readTree(s.titles());
    assertThat(titles).hasSize(6);
    assertThat(titles.get(0).path("title").asString()).isEqualTo("Article 0 sp. nov.");
    assertThat(titles.get(0).path("names").asInt()).isEqualTo(2);
    assertThat(titles.get(0).path("act").asBoolean()).isTrue();
    assertThat(titles.get(5).path("act").asBoolean()).isFalse();
    Source src = sources.get(id);
    assertThat(src.candidateScore()).isEqualTo(
        CandidateScore.of(new CandidateScore.Signals(1, 0, 0, false), new CandidateScore.SampleStats(6, 2, 0.5)));
    assertThat(src.candidateScoredAt()).isNotNull();
    // the sample papers live only inside the task
    assertThat(new int[] {count("work"), count("mention"), count("name_string"), count("name_match"),
        count("classification_context"), count("work_identifier"), count("name_ubiquity")}).containsExactly(before);
  }

  @Test
  void fallsBackToOaiWhenCrossrefHasTooFew(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(3, 0);
    stubNoOtherRoutes();
    LocalDate d = LocalDate.now(ZoneOffset.UTC).minusDays(20);
    stubFor(get(urlPathEqualTo("/oai")).willReturn(aResponse().withHeader("Content-Type", "text/xml")
        .withBody(oai(7, d))));
    int works = count("work");
    long id = candidate("S2", ISSN);
    insertRoute(id, "VERIFIED", "{\"base\":\"" + w.getHttpBaseUrl() + "/oai\",\"set\":null,\"prefix\":\"oai_dc\"}");

    handler(w).handle(task(id));

    SourceSample s = samples.latest(id);
    assertThat(s.route()).isEqualTo("OAI");
    assertThat(s.articles()).isEqualTo(7);
    verify(getRequestedFor(urlPathEqualTo("/crossref/works")));
    verify(getRequestedFor(urlPathEqualTo("/oai")).withQueryParam("verb", equalTo("ListRecords"))
        .withQueryParam("from", equalTo(LocalDate.now(ZoneOffset.UTC).minusYears(2).toString())));
    verify(0, getRequestedFor(urlPathEqualTo("/epmc/rest/search")));
    assertThat(count("work")).isEqualTo(works);
  }

  @Test
  void aVerifiedHtmlRouteIsSampledWithTheTextOfItsPdfs(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubNoOtherRoutes();
    long id = candidate("S7"); // no ISSN: only the HTML route is left
    jdbc.update("UPDATE source SET tier = 'CANDIDATE', origin = 'ZOBODAT' WHERE id = ?", id);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'HTML', '{\"adapter\":\"fake\"}'::jsonb, 'VERIFIED', 'SEED')", id);
    SampleFetcherTest.FakeSite site = new SampleFetcherTest.FakeSite();
    int year = LocalDate.now(ZoneOffset.UTC).getYear() - 8; // far outside the two-year window of the other routes
    site.issue("v1", year, SampleFetcherTest.entry("Carabus xyzzyus pdf one", year, null, "http://site.invalid/1.pdf"),
        SampleFetcherTest.entry("Pdf two", year, null, "http://site.invalid/2.pdf"),
        SampleFetcherTest.entry("Pdf three", year, null, "http://site.invalid/3.pdf"),
        SampleFetcherTest.entry("No pdf four", year, null, null),
        SampleFetcherTest.entry("With abstract five", year, "<p>" + ABS + ABS + "</p>", null));
    SamplePdfText pdfs = uri -> SamplePdfText.Result.of("Text of " + uri.getPath() + ". " + ABS);
    int works = count("work");
    int pdfRows = count("work_pdf");

    handler(w, finder, site, pdfs).handle(task(id));

    SourceSample s = samples.latest(id);
    assertThat(s.route()).isEqualTo("HTML");
    assertThat(s.articles()).isEqualTo(5);
    assertThat(s.withAbstract()).isEqualTo(4); // the PDFs' text and the abstract; the article without any has a title only
    assertThat(s.error()).isNull();
    assertThat(count("work")).isEqualTo(works); // transient: no work is made
    assertThat(count("work_pdf")).isEqualTo(pdfRows);
  }

  /** A candidate with one HTML route (the fake site) of this status; the other routes give nothing. */
  private long htmlCandidate(String openalexId, String status, SampleFetcherTest.FakeSite site) {
    long id = candidate(openalexId);
    jdbc.update("UPDATE source SET tier = 'CANDIDATE', origin = 'ZOBODAT' WHERE id = ?", id);
    jdbc.update("INSERT INTO source_route (source_id, layer, config, status, origin) VALUES "
        + "(?, 'HTML', '{\"adapter\":\"fake\"}'::jsonb, ?, 'SEED')", id, status);
    int year = LocalDate.now(ZoneOffset.UTC).getYear() - 8;
    site.issue("v1", year, SampleFetcherTest.entry("Pdf one", year, null, "http://site.invalid/1.pdf"),
        SampleFetcherTest.entry("Pdf two", year, null, "http://site.invalid/2.pdf"),
        SampleFetcherTest.entry("Pdf three", year, null, "http://site.invalid/3.pdf"),
        SampleFetcherTest.entry("Pdf four", year, null, "http://site.invalid/4.pdf"),
        SampleFetcherTest.entry("Pdf five", year, null, "http://site.invalid/5.pdf"));
    return id;
  }

  private boolean due(long id) {
    return samples.dueForSampling(java.time.Instant.now().minus(SampleScheduler.RESAMPLE_AFTER),
        LocalDate.now(ZoneOffset.UTC).getYear() - 2, LevelProperties.DEFAULTS.minWorks(), 1000).contains(id);
  }

  private static final SamplePdfText PDF_TEXT = uri -> SamplePdfText.Result.of("Text of " + uri.getPath() + ". " + ABS);

  @Test
  void aPendingHtmlRouteStoresNoRowAndTheJournalIsDueAgain(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubNoOtherRoutes();
    SampleFetcherTest.FakeSite site = new SampleFetcherTest.FakeSite();
    long id = htmlCandidate("S8", "PENDING", site);
    assertThat(due(id)).isTrue();

    handler(w, finder, site, PDF_TEXT).handle(task(id));

    assertThat(samples.latest(id)).isNull(); // no row, not even an empty one
    assertThat(site.listings).isZero(); // the unverified route is never read
    // not due for two weeks (no new try every night), then due again
    assertThat(samples.unmeasuredUntil(id)).isBetween(java.time.Instant.now().plus(Duration.ofDays(13)),
        java.time.Instant.now().plus(Duration.ofDays(15)));
    assertThat(due(id)).isFalse();
    jdbc.update("UPDATE source SET sample_unmeasured_until = now() - interval '1 minute' WHERE id = ?", id);
    assertThat(due(id)).isTrue();
    // once the route is verified the journal is measured, and the mark is gone
    jdbc.update("UPDATE source_route SET status = 'VERIFIED' WHERE source_id = ?", id);
    handler(w, finder, site, PDF_TEXT).handle(task(id));
    assertThat(samples.latest(id).route()).isEqualTo("HTML");
    assertThat(samples.unmeasuredUntil(id)).isNull();
    assertThat(due(id)).isFalse();
  }

  @Test
  void aSwitchedOffAdapterStoresNoRowAndSendsNothing(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubNoOtherRoutes();
    SampleFetcherTest.FakeSite site = new SampleFetcherTest.FakeSite();
    site.off = true;
    long id = htmlCandidate("S9", "VERIFIED", site);
    java.util.List<String> asked = new java.util.ArrayList<>();

    handler(w, finder, site, uri -> {
      asked.add(uri.toString());
      return SamplePdfText.Result.of("x");
    }).handle(task(id));

    assertThat(samples.latest(id)).isNull();
    assertThat(asked).isEmpty();
    assertThat(due(id)).isFalse(); // for two weeks
    assertThat(samples.unmeasuredUntil(id)).isNotNull();
    assertThat(sources.get(id).candidateScoredAt()).isNull(); // not rescored either
  }

  @Test
  void noPdfTextToBeHadStoresNoRow(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubNoOtherRoutes();
    SampleFetcherTest.FakeSite site = new SampleFetcherTest.FakeSite();
    long id = htmlCandidate("S10", "VERIFIED", site);

    handler(w, finder, site, uri -> SamplePdfText.Result.UNAVAILABLE).handle(task(id));

    assertThat(samples.latest(id)).isNull(); // five bare titles would be scored on another scale
    assertThat(due(id)).isFalse(); // for two weeks
  }

  /**
   * A busy PDF host defers the task by a successor that counts the deferrals; after the last one the articles read are
   * the sample.
   */
  @Test
  void aBusyPdfHostDefersThreeTimesThenTheArticlesReadAreTheSample(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubNoOtherRoutes();
    SampleFetcherTest.FakeSite site = new SampleFetcherTest.FakeSite();
    long id = htmlCandidate("S11", "VERIFIED", site);
    // two of the five PDFs answer "later" every time
    SamplePdfText pdfs = uri -> uri.getPath().endsWith("/1.pdf") || uri.getPath().endsWith("/2.pdf")
        ? SamplePdfText.Result.LATER : PDF_TEXT.text(uri);
    jdbc.update("DELETE FROM task");

    handler(w, finder, site, pdfs).handle(task(id));
    assertThat(samples.latest(id)).isNull();
    var next = jdbc.queryForMap("SELECT id, payload::text AS p, dedup_key, run_after FROM task "
        + "WHERE type = 'SAMPLE_SOURCE'");
    assertThat((String) next.get("p")).contains("\"busy\": 1");
    assertThat(next.get("dedup_key")).isEqualTo("sample:" + id + ":busy:1");
    assertThat(next.get("run_after")).isNotNull();
    assertThat(tasks.get(((Number) next.get("id")).longValue()).priority()).isEqualTo(TaskPriority.BACKFILL);
    assertThat(due(id)).isFalse(); // a task of it is queued

    handler(w, finder, site, pdfs).handle(task(id, ",\"busy\":2"));
    assertThat(count("task WHERE dedup_key = 'sample:" + id + ":busy:3'")).isEqualTo(1);
    assertThat(samples.latest(id)).isNull();

    handler(w, finder, site, pdfs).handle(task(id, ",\"busy\":3"));
    SourceSample s = samples.latest(id);
    assertThat(s.route()).isEqualTo("HTML");
    assertThat(s.articles()).isEqualTo(3); // the three PDFs read
    assertThat(count("task WHERE dedup_key = 'sample:" + id + ":busy:4'")).isZero();
  }

  @Test
  void unverifiedOrBrokenOaiRouteIsNeverFetched(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(2, 0);
    stubNoOtherRoutes();
    stubFor(get(urlPathEqualTo("/oai")).willReturn(aResponse().withBody(oai(7, LocalDate.now(ZoneOffset.UTC)))));
    long id = candidate("S3", ISSN);
    String cfg = "{\"base\":\"" + w.getHttpBaseUrl() + "/oai\",\"set\":null,\"prefix\":\"oai_dc\"}";
    insertRoute(id, "PENDING", cfg);
    insertRoute(id, "BROKEN", cfg.replace("\"oai\"", "\"oai2\"").replace("/oai\"", "/oai2\""));

    handler(w).handle(task(id));

    verify(0, getRequestedFor(urlPathMatching("/oai.*")));
    assertThat(samples.latest(id).route()).isEqualTo("CROSSREF"); // the largest of the small ones
    assertThat(samples.latest(id).articles()).isEqualTo(2);
  }

  /** {@code n} Europe PMC results, the first {@code withAbstract} of them with an abstract. */
  private static String epmc(int n, int withAbstract) {
    StringBuilder sb = new StringBuilder("{\"hitCount\":" + n + ",\"resultList\":{\"result\":[");
    for (int i = 0; i < n; i++) {
      sb.append(i > 0 ? "," : "").append("{\"title\":\"Epmc ").append(i).append("\",\"doi\":\"10.9999/e").append(i)
          .append(i < withAbstract ? "\",\"abstractText\":\"" + ABS : "").append("\",\"pubYear\":\"2026\"}");
    }
    return sb.append("]}}").toString();
  }

  @Test
  void aRouteOfBareTitlesDoesNotWinOverOneWithAbstracts(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubNoOtherRoutes();
    // a publisher that gives Crossref no abstracts
    stubFor(get(urlPathEqualTo("/crossref/works"))
        .willReturn(json(crossref(8, 0).replaceAll(",\"abstract\":\".*?</jats:p>\"", ""))));
    stubFor(get(urlPathEqualTo("/epmc/rest/search")).willReturn(json(epmc(6, 6))));
    long id = candidate("S3", ISSN);
    handler(w).handle(task(id));
    assertThat(samples.latest(id).route()).isEqualTo("EUROPEPMC");
    assertThat(samples.latest(id).withAbstract()).isEqualTo(6);

    // no route has five abstracts: the one with the most of them, if it has five articles
    stubFor(get(urlPathEqualTo("/epmc/rest/search")).willReturn(json(epmc(6, 2))));
    long some = candidate("S4", "2118-9773");
    handler(w).handle(task(some));
    assertThat(samples.latest(some).route()).isEqualTo("EUROPEPMC");

    // three with abstracts are too few to score a journal: the titles stay the sample, as before
    stubFor(get(urlPathEqualTo("/epmc/rest/search")).willReturn(json(epmc(3, 3))));
    long few = candidate("S5", "1313-2989");
    handler(w).handle(task(few));
    assertThat(samples.latest(few).route()).isEqualTo("CROSSREF");
    assertThat(samples.latest(few).articles()).isEqualTo(8);
    assertThat(samples.latest(few).withAbstract()).isZero();
  }

  @Test
  void fallsBackToEuropePmcAndOpenAlex(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(0, 0);
    StringBuilder epmc = new StringBuilder("{\"hitCount\":6,\"resultList\":{\"result\":[");
    for (int i = 0; i < 6; i++) {
      epmc.append(i > 0 ? "," : "").append("{\"title\":\"Epmc ").append(i).append("\",\"doi\":\"10.9999/e").append(i)
          .append("\",\"abstractText\":\"").append(ABS).append("\",\"pubYear\":\"2026\"}");
    }
    stubFor(get(urlPathEqualTo("/epmc/rest/search")).willReturn(json(epmc + "]}}")));
    long id = candidate(null, ISSN);
    handler(w).handle(task(id));
    assertThat(samples.latest(id).route()).isEqualTo("EUROPEPMC");
    verify(getRequestedFor(urlPathEqualTo("/epmc/rest/search")).withQueryParam("sort", equalTo("P_PDATE_D desc"))
        .withQueryParam("pageSize", equalTo("20"))
        .withQueryParam("query", containing("FIRST_PDATE:[" + LocalDate.now(ZoneOffset.UTC).minusYears(2))));

    // no ISSN route has enough: OpenAlex by source id, the abstract rebuilt from the inverted index
    stubFor(get(urlPathEqualTo("/epmc/rest/search")).willReturn(json("{\"hitCount\":0,\"resultList\":{\"result\":[]}}")));
    StringBuilder oa = new StringBuilder("{\"results\":[");
    for (int i = 0; i < 5; i++) {
      oa.append(i > 0 ? "," : "").append("{\"id\":\"https://openalex.org/W").append(i).append("\",\"title\":\"OA ")
          .append(i).append("\",\"publication_date\":\"2026-01-0").append(i + 1)
          .append("\",\"abstract_inverted_index\":{\"Revision\":[0],\"of\":[1],\"Carabus\":[2]}}");
    }
    stubFor(get(urlPathEqualTo("/openalex/works")).willReturn(json(oa + "],\"meta\":{}}")));
    long id2 = candidate("S171471881", "2118-9773");
    handler(w).handle(task(id2));
    SourceSample s = samples.latest(id2);
    assertThat(s.route()).isEqualTo("OPENALEX");
    assertThat(s.articles()).isEqualTo(5);
    verify(getRequestedFor(urlPathEqualTo("/openalex/works"))
        .withQueryParam("filter", containing("primary_location.source.id:S171471881"))
        .withQueryParam("sort", equalTo("publication_date:desc")).withQueryParam("per_page", equalTo("20")));
  }

  @Test
  void noRouteKeepsSignalScore(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(0, 0);
    stubNoOtherRoutes();
    long id = candidate(null, ISSN);
    signals.upsert(id, "DOAJ", "", "{}");
    signals.upsert(id, "PLAZI", "", "{\"articles\":9}");

    handler(w).handle(task(id));

    SourceSample s = samples.latest(id);
    assertThat(s.route()).isNull();
    assertThat(s.articles()).isZero();
    assertThat(s.namesPerArticle()).isNull();
    assertThat(sources.get(id).candidateScore())
        .isEqualTo(CandidateScore.of(new CandidateScore.Signals(2, 9, 0, false), null));
    assertThat(sources.get(id).candidateScore()).isPositive();
  }

  @Test
  void signalsOfSeveralKeysAreSummed(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(0, 0);
    stubNoOtherRoutes();
    long id = candidate(null, ISSN);
    signals.upsert(id, "COL_REFERENCES", "", "{\"references\":20,\"datasets\":2,\"title\":\"A\"}");
    signals.upsert(id, "COL_REFERENCES", "zootaxa", "{\"references\":30,\"datasets\":1,\"title\":\"Zootaxa\"}");
    signals.upsert(id, "PLAZI", "x", "{\"treatments\":5,\"articles\":4,\"label\":\"X\"}");
    signals.upsert(id, "PLAZI", "y", "{\"treatments\":5,\"articles\":5,\"label\":\"Y\"}");

    handler(w).handle(task(id));

    assertThat(sources.get(id).candidateScore())
        .isEqualTo(CandidateScore.of(new CandidateScore.Signals(2, 9, 50, false), null));
  }

  @Test
  void finderNotReadyDefers(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 0);
    long id = candidate(null, ISSN);
    assertThatThrownBy(() -> handler(w, new ReloadableNameFinder(null)).handle(task(id)))
        .isInstanceOf(ServiceOutageException.class).extracting(e -> ((ServiceOutageException) e).service())
        .isEqualTo("finder");
    assertThat(count("source_sample")).isZero();
    verify(0, getRequestedFor(urlPathEqualTo("/crossref/works")));
  }

  @Test
  void clbOutageDefers(WireMockRuntimeInfo w) {
    stubFor(get(urlPathMatching(MATCH)).willReturn(aResponse().withStatus(503)));
    stubCrossref(6, 0);
    long id = candidate(null, ISSN);
    assertThatThrownBy(() -> handler(w).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(count("source_sample")).isZero();
    assertThat(sources.get(id).candidateScore()).isNull();
  }

  @Test
  void crossrefOutageDefers(WireMockRuntimeInfo w) {
    stubFor(get(urlPathEqualTo("/crossref/works")).willReturn(aResponse().withStatus(503)));
    long id = candidate(null, ISSN);
    assertThatThrownBy(() -> handler(w).handle(task(id))).isInstanceOf(ServiceOutageException.class);
    assertThat(count("source_sample")).isZero();
  }

  @Test
  void ceasedOrExcludedSourceSkipped(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 0);
    long ceased = candidate(null, ISSN);
    jdbc.update("UPDATE source SET publication_status = 'CEASED' WHERE id = ?", ceased);
    long excluded = candidate("S9", "2118-9773");
    sources.setTier(excluded, "EXCLUDED", false, "ADMIN");

    handler(w).handle(task(ceased));
    handler(w).handle(task(excluded));
    handler(w).handle(task(987654321L));

    assertThat(count("source_sample")).isZero();
    verify(0, getRequestedFor(urlPathMatching("/.*")));
  }

  @Test
  void followedJournalIsSampledForCalibrationWithoutAScore(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 3);
    long id = candidate("S10", ISSN);
    sources.setTier(id, "FOLLOWED", true, "ADMIN");

    handler(w).handle(task(id));

    SourceSample s = samples.latest(id);
    assertThat(s.articles()).isEqualTo(6);
    assertThat(s.actShare()).isCloseTo(0.5f, within(1e-6f));
    assertThat(sources.get(id).candidateScore()).isNull();
  }

  @Test
  void secondDeliveryAfterFreshSampleMakesNoRequestAndNoRow(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 0);
    long id = candidate(null, ISSN);
    handler(w).handle(task(id));
    assertThat(count("source_sample")).isEqualTo(1);
    int requests = findAll(getRequestedFor(urlMatching(".*"))).size();

    handler(w).handle(task(id)); // a duplicate delivery

    assertThat(count("source_sample")).isEqualTo(1);
    assertThat(findAll(getRequestedFor(urlMatching(".*")))).hasSize(requests);
  }

  @Test
  void aSampleOverAYearOldIsReplaced(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 0);
    long id = candidate(null, ISSN);
    handler(w).handle(task(id));
    jdbc.update("UPDATE source_sample SET sampled_at = now() - interval '400 days'");
    handler(w).handle(task(id));
    assertThat(count("source_sample")).isEqualTo(2);
  }

  @Test
  void forceResamplesAFreshSample(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 0);
    long id = candidate(null, ISSN);
    handler(w).handle(task(id));
    handler(w).handle(task(id, ",\"force\":true"));
    assertThat(count("source_sample")).isEqualTo(2);
  }

  @Test
  void pausedOaiRouteIsNotFetched(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(2, 0);
    stubNoOtherRoutes();
    stubFor(get(urlPathEqualTo("/oai")).willReturn(aResponse().withBody(oai(7, LocalDate.now(ZoneOffset.UTC)))));
    long id = candidate(null, ISSN);
    insertRoute(id, "PAUSED", "{\"base\":\"" + w.getHttpBaseUrl() + "/oai\",\"set\":null,\"prefix\":\"oai_dc\"}");
    handler(w).handle(task(id));
    verify(0, getRequestedFor(urlPathMatching("/oai.*")));
  }

  // --- levels -----------------------------------------------------------------------------------------------------

  @Autowired SourceCategoriser categoriser;

  @AfterEach
  void removeLevelWorks() {
    jdbc.update("DELETE FROM work WHERE doi LIKE '10.6/level%'");
  }

  private long followedWithWorks(String openalexId, int works) {
    long id = candidate(openalexId, ISSN);
    sources.setTier(id, "FOLLOWED", true, "ADMIN");
    int year = LocalDate.now(ZoneOffset.UTC).getYear();
    for (int i = 0; i < works; i++) {
      jdbc.update("INSERT INTO work (doi, title, origin, state, year, source_id) VALUES (?, 't', 'LIVE', 'INDEXED', ?, ?)",
          "10.6/level" + id + "-" + i, (short) year, id);
    }
    return id;
  }

  private void categorise() {
    categoriser.handle(new Task(1, "CATEGORISE_SOURCES", "{}", TaskPriority.REPROCESS, TaskState.RUNNING, 0, null,
        null, null, null, null, null));
  }

  private Map<String, Object> level(long id) {
    return jdbc.queryForMap("SELECT level, level_set_by, level_basis, level_works, species_per_work, names_per_work, act_share, "
        + "level_measured_at FROM source WHERE id = ?", id);
  }

  @Test
  void twentyWorksIsIndexNineteenIsSample(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(10, 0);
    long twenty = followedWithWorks("S20", 20);
    long nineteen = followedWithWorks("S19", 19);

    categorise();
    assertThat(level(twenty).get("level_basis")).isEqualTo("INDEX");
    assertThat(level(nineteen).get("level")).isNull(); // too few works for the index
    assertThat(level(nineteen).get("level_basis")).isNull();

    handler(w).handle(task(nineteen));
    Map<String, Object> l = level(nineteen);
    assertThat(l.get("level_basis")).isEqualTo("SAMPLE");
    assertThat(l.get("level_works")).isEqualTo(10);
    assertThat(l.get("level")).isEqualTo("SPECIES"); // two distinct species-level names per article, no acts
    assertThat(((Number) l.get("species_per_work")).doubleValue()).isEqualTo(2.0);
    assertThat(((Number) l.get("act_share")).doubleValue()).isZero();
    assertThat(samples.latest(nineteen).speciesPerArticle()).isEqualTo(2f); // the OTU does not count

    // a followed journal the index measures keeps its index level: its sample is calibration only
    handler(w).handle(task(twenty));
    assertThat(samples.latest(twenty)).isNotNull();
    assertThat(level(twenty).get("level_basis")).isEqualTo("INDEX");
    assertThat(level(twenty).get("level_works")).isEqualTo(20);
  }

  @Test
  void aCandidateSampleSetsItsLevel(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 3);
    long id = candidate("S21", ISSN);

    handler(w).handle(task(id));

    Map<String, Object> l = level(id);
    assertThat(l.get("level")).isEqualTo("TAXONOMIC"); // half of the articles have an act
    assertThat(l.get("level_basis")).isEqualTo("SAMPLE");
    assertThat(l.get("level_works")).isEqualTo(6);
    // the sample's names of any rank per article are the journal's names per work
    assertThat(((Number) l.get("names_per_work")).floatValue()).isEqualTo(jdbc.queryForObject(
        "SELECT names_per_article FROM source_sample WHERE source_id = ? ORDER BY id DESC LIMIT 1", Float.class, id));
    assertThat(((Number) l.get("act_share")).doubleValue()).isEqualTo(0.5);
  }

  @Test
  void pinnedLevelKeepsLevelButGetsFigures(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 0);
    findFn = doc -> new FinderResult(new FinderInfo("stub", "1", "cfg1", null), List.of(), List.of(), List.of(),
        List.of(), Map.of());
    long id = candidate("S22", ISSN);
    jdbc.update("UPDATE source SET level = 'SPECIES', level_set_by = 'ADMIN', species_per_work = 3, "
        + "level_measured_at = now() - interval '2 days' WHERE id = ?", id);
    java.sql.Timestamp before = (java.sql.Timestamp) level(id).get("level_measured_at");

    handler(w).handle(task(id));

    Map<String, Object> l = level(id);
    assertThat(l.get("level")).isEqualTo("SPECIES"); // the sample says NONE; the pin holds
    assertThat(l.get("level_set_by")).isEqualTo("ADMIN");
    assertThat(((Number) l.get("species_per_work")).doubleValue()).isZero();
    assertThat((java.sql.Timestamp) l.get("level_measured_at")).isAfter(before);
    assertThat(l.get("level_basis")).isEqualTo("SAMPLE");
  }

  @Test
  void smallSampleLeavesLevel(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(4, 0);
    stubNoOtherRoutes();
    long id = candidate("S23", ISSN);
    jdbc.update("UPDATE source SET level = 'BROAD', species_per_work = 0.3, act_share = 0.01, level_works = 30, "
        + "level_basis = 'INDEX', level_measured_at = now() - interval '2 days' WHERE id = ?", id);
    Map<String, Object> before = level(id);

    handler(w).handle(task(id));

    assertThat(samples.latest(id).articles()).isEqualTo(4);
    assertThat(level(id)).isEqualTo(before);
  }

  @Test
  void aSampleWithoutSpeciesCountIsTakenAgain(WireMockRuntimeInfo w) throws Exception {
    stubClb();
    stubCrossref(6, 0);
    long id = candidate("S24", ISSN);
    jdbc.update("INSERT INTO source_sample (source_id, articles, with_abstract) VALUES (?, 6, 6)", id); // before levels
    handler(w).handle(task(id));
    assertThat(count("source_sample")).isEqualTo(2);
    assertThat(samples.latest(id).speciesPerArticle()).isEqualTo(2f);
    handler(w).handle(task(id)); // now fresh and complete
    assertThat(count("source_sample")).isEqualTo(2);
  }

  // --- helpers ----------------------------------------------------------------------------------------------------

  private void insertRoute(long sourceId, String status, String config) {
    routes.insert(new SourceRoute(0, sourceId, "OAI", config, status, "DISCOVERED", null, null, null, null, null,
        null));
  }

  private static String oai(int n, LocalDate date) {
    StringBuilder sb = new StringBuilder("<?xml version=\"1.0\"?><OAI-PMH xmlns=\"http://www.openarchives.org/OAI/2.0/\">"
        + "<ListRecords>");
    for (int i = 0; i < n; i++) {
      sb.append("<record><header><identifier>oai:x:").append(i).append("</identifier><datestamp>").append(date)
          .append("</datestamp></header><metadata><oai_dc:dc xmlns:oai_dc=\"http://www.openarchives.org/OAI/2.0/oai_dc/\" "
              + "xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><dc:title>OAI article ").append(i)
          .append("</dc:title><dc:description>").append(ABS).append("</dc:description><dc:date>").append(date)
          .append("</dc:date></oai_dc:dc></metadata></record>");
    }
    return sb.append("</ListRecords></OAI-PMH>").toString();
  }

  @Test
  void sampleSourceEndsDoneForAMergedJournal(WireMockRuntimeInfo w) throws Exception {
    long survivor = candidate("S1", ISSN);
    long gone = org.catalogueoflife.garrulus.indexer.source.MergedSourceFixture.mergedInto(jdbc, survivor);
    handler(w).handle(task(gone));
    assertThat(count("source_sample")).isZero();
  }
}
