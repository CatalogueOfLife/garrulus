package org.catalogueoflife.garrulus.indexer.registry.sample;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.content.pdf.GrobidSamplePdfText;
import org.catalogueoflife.garrulus.indexer.content.pdf.SamplePdfText;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.layer.html.AdapterSwitchedOff;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.Expectations;
import org.catalogueoflife.garrulus.indexer.layer.html.HtmlLayer;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapter;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapters;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Sampling of HTML routes and the text of their PDFs, without a database, a network or Mockito: a fake site adapter
 * (the real one is tested against the fixtures), a fake PDF reader and a hand-made route mapper.
 */
class SampleFetcherTest {

  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T10:00:00Z"), ZoneOffset.UTC);

  /** A site of issues (newest first, as the listing) with their entries. */
  static final class FakeSite implements SiteAdapter {
    final List<IssueRef> issues = new ArrayList<>();
    final Map<String, List<Entry>> entries = new java.util.HashMap<>();
    final List<String> read = new ArrayList<>();
    boolean off;
    int listings;

    FakeSite issue(String key, Integer year, Entry... es) {
      issues.add(new IssueRef(key, URI.create("http://site.invalid/" + key), key,
          year == null ? null : new PartialDate(year, null, null)));
      entries.put(key, List.of(es));
      return this;
    }

    @Override
    public String id() {
      return "fake";
    }

    @Override
    public URI defaultBase() {
      return URI.create("http://site.invalid/");
    }

    @Override
    public Duration revisit() {
      return Duration.ofDays(1);
    }

    @Override
    public int reread() {
      return 1;
    }

    @Override
    public Expectations expect() {
      return new Expectations(1, 0, 0, 0, null, null);
    }

    @Override
    public List<IssueRef> issues(SiteContext ctx) {
      if (off) throw new AdapterSwitchedOff("switched off");
      listings++;
      return List.copyOf(issues);
    }

    @Override
    public IssueEntries entries(SiteContext ctx, IssueRef issue) {
      if (off) throw new AdapterSwitchedOff("switched off");
      read.add(issue.key());
      return new IssueEntries(entries.get(issue.key()), List.of());
    }
  }

  /** Answers per PDF URL; records the asks. */
  static final class FakePdfs implements SamplePdfText {
    final Map<String, Result> answers = new java.util.HashMap<>();
    final List<String> asked = new ArrayList<>();

    @Override
    public Result text(URI pdf) {
      asked.add(pdf.toString());
      return answers.getOrDefault(pdf.toString(), Result.NONE);
    }
  }

  static final String LONG = "A revision of the genus in some detail, with new records and a key to the species, "
      + "and notes on the biology of the beetles and the plants they feed on in the region. ";

  FakeSite site;
  FakePdfs pdfs;
  List<SourceRoute> routeList;
  Source journal;

  @BeforeEach
  void setUp() {
    site = new FakeSite();
    pdfs = new FakePdfs();
    routeList = new ArrayList<>(List.of(route(1, "HTML", "VERIFIED")));
    journal = new Source(7L, null, null, List.of(), "Series of a site", null, null, null, null, "CANDIDATE", "ZOBODAT",
        null, true, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
  }

  static SourceRoute route(long id, String layer, String status) {
    return new SourceRoute(id, 7L, layer, "{\"adapter\":\"fake\"}", status, "SEED", null, null, null, null, null,
        Instant.parse("2026-01-01T00:00:00Z"));
  }

  private SampleFetcher fetcher() {
    return fetcher(pdfs);
  }

  private SampleFetcher fetcher(SamplePdfText pdfText) {
    SourceRouteMapper routes = (SourceRouteMapper) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[] {SourceRouteMapper.class}, (proxy, method, args) -> {
          if (method.getName().equals("forSource")) return List.copyOf(routeList);
          throw new UnsupportedOperationException(method.getName());
        });
    HtmlLayer html = new HtmlLayer(null, routes, null, null, null, new SiteAdapters(List.of(site)), CLOCK, 50, 2000);
    return new SampleFetcher(null, null, null, null, routes, new HarvestOutage(Duration.ofMinutes(30), CLOCK), CLOCK,
        "http://epmc.invalid", html, pdfText);
  }

  static Entry entry(String title, int year, String abs, String pdf) {
    return new Entry(title, List.of("A. Author"), "1", null, "1-9", new PartialDate(year, null, null), abs, null,
        URI.create("http://site.invalid/a/" + title.hashCode()), pdf == null ? null : URI.create(pdf), null);
  }

  // ---- the HTML route

  @Test
  void htmlRouteSampleFromAdapter() {
    site.issue("v2", 2025, entry("With abstract one", 2025, "<p>" + LONG + "Aus bus sp. nov. is described here.</p>", null),
        entry("With abstract two", 2025, "<p>" + LONG + "Aus cus is revised.</p>", null),
        entry("Pdf one", 2025, null, "http://site.invalid/one.pdf"),
        entry("Pdf two", 2024, null, "http://site.invalid/two.pdf"),
        entry("Pdf three", 2024, null, "http://site.invalid/three.pdf"),
        entry("Pdf six", 2023, null, "http://site.invalid/six.pdf"));
    pdfs.answers.put("http://site.invalid/one.pdf", SamplePdfText.Result.of("Text of one with Aus bus."));
    pdfs.answers.put("http://site.invalid/two.pdf", SamplePdfText.Result.of("Text of two."));

    SampleFetcher.Sample s = fetcher().fetch(journal);

    assertThat(s.route()).isEqualTo("HTML");
    assertThat(s.articles()).hasSize(SampleFetcher.ENOUGH);
    SampleArticle first = s.articles().get(0);
    assertThat(first.title()).isEqualTo("With abstract one");
    assertThat(first.abstractJats()).contains("Aus bus sp. nov. is described here.");
    assertThat(first.abstractText()).isNull();
    SampleArticle pdfOne = s.articles().stream().filter(a -> a.title().equals("Pdf one")).findFirst().orElseThrow();
    assertThat(pdfOne.abstractText()).isEqualTo("Text of one with Aus bus.");
    assertThat(pdfOne.hasAbstract()).isTrue();
    // a PDF without text still counts, with its title only
    SampleArticle pdfThree = s.articles().stream().filter(a -> a.title().equals("Pdf three")).findFirst().orElseThrow();
    assertThat(pdfThree.hasAbstract()).isFalse();
    // an entry that has an abstract is never asked for its PDF; the sixth (oldest) is not sampled at all
    assertThat(pdfs.asked).containsExactly("http://site.invalid/one.pdf", "http://site.invalid/two.pdf",
        "http://site.invalid/three.pdf");
  }

  @Test
  void theNewestFiveWinWhateverTheirOrderOnThePage() {
    site.issue("v9", 2026, entry("Old a", 2020, null, null), entry("New a", 2026, null, null),
        entry("Old b", 2019, null, null), entry("New b", 2026, null, null), entry("Mid", 2024, null, null),
        entry("New c", 2025, null, null), entry("New d", 2025, null, null));
    SampleFetcher.Sample s = fetcher().fetch(journal);
    assertThat(s.articles()).extracting(SampleArticle::title)
        .containsExactly("New a", "New b", "New c", "New d", "Mid");
  }

  @Test
  void oldIssuesStillSampledFrom2000() {
    // no two-year window: the newest issue is from 2005 and still counts, an article of 1999 does not
    site.issue("v5", 2005, entry("Five a", 2005, null, null), entry("Five b", 2005, null, null),
        entry("Five c", 2004, null, null));
    site.issue("v4", 2003, entry("Four a", 2003, null, null), entry("Four b", 2002, null, null),
        entry("Four c", 1999, null, null));
    site.issue("v1", 1999, entry("Ancient", 1999, null, null));
    SampleFetcher.Sample s = fetcher().fetch(journal);
    assertThat(s.route()).isEqualTo("HTML");
    assertThat(s.articles()).extracting(SampleArticle::title)
        .containsExactly("Five a", "Five b", "Five c", "Four a", "Four b");
    assertThat(site.read).doesNotContain("v1"); // dated before the first year: not read
  }

  @Test
  void anEntryWithoutADateHasItsIssuesYear() {
    site.issue("v5", 2005, new Entry("Undated", List.of(), null, null, null, null, null, null,
        URI.create("http://site.invalid/u"), null, null));
    assertThat(fetcher().fetch(journal).articles()).extracting(SampleArticle::title).containsExactly("Undated");
  }

  @Test
  void newerIssuesAreReadUntilFiveArticles() {
    site.issue("v3", 2026, entry("Three a", 2026, null, null), entry("Three b", 2026, null, null));
    site.issue("v2", 2025, entry("Two a", 2025, null, null), entry("Two b", 2025, null, null),
        entry("Two c", 2025, null, null), entry("Two d", 2025, null, null), entry("Two e", 2025, null, null),
        entry("Two f", 2025, null, null)); // eight with the issue above: five and the spare ones
    site.issue("v1", 2024, entry("One a", 2024, null, null));
    SampleFetcher.Sample s = fetcher().fetch(journal);
    assertThat(s.articles()).hasSize(5);
    assertThat(site.read).containsExactly("v3", "v2"); // enough: the third issue is not read
  }

  @Test
  void onlyVerifiedOrActiveRoutesAreSampled() {
    site.issue("v2", 2025, entry("A", 2025, null, null));
    for (String status : List.of("PENDING", "BROKEN", "PAUSED")) {
      routeList.set(0, route(1, "HTML", status));
      assertThat(fetcher().fetch(journal).articles()).as(status).isEmpty();
    }
    assertThat(site.listings).isZero(); // never a request for a route that is not verified
    routeList.set(0, route(1, "HTML", "ACTIVE"));
    assertThat(fetcher().fetch(journal).route()).isEqualTo("HTML");
  }

  @Test
  void pendingRouteNotSampled() {
    site.issue("v2", 2025, entry("A", 2025, "<p>" + LONG + "</p>", null));
    routeList.set(0, route(1, "HTML", "PENDING"));
    SampleFetcher.Sample s = fetcher().fetch(journal);
    assertThat(s.route()).isNull();
    assertThat(s.articles()).isEmpty();
    assertThat(s.measured()).isFalse(); // its verification is still to come: no row, a later night samples it
    assertThat(site.listings).isZero();
    assertThat(pdfs.asked).isEmpty();
  }

  @Test
  void aPendingRouteThatWaitsForThePromotionIsNoGap() {
    // found by registration or discovery: it waits for an admin, and the journal is measured by its other routes
    for (String origin : List.of("REGISTERED", "DISCOVERED")) {
      routeList.set(0, new SourceRoute(1, 7L, "HTML", "{\"adapter\":\"fake\"}", "PENDING", origin, null, null, null,
          null, null, Instant.parse("2026-01-01T00:00:00Z")));
      assertThat(fetcher().fetch(journal).measured()).as(origin).isTrue();
    }
  }

  @Test
  void aBrokenOrPausedRouteIsNoGap() {
    for (String status : List.of("BROKEN", "PAUSED")) {
      routeList.set(0, route(1, "HTML", status));
      assertThat(fetcher().fetch(journal).measured()).as(status).isTrue();
    }
  }

  @Test
  void noPdfTextToBeHadMeansNotMeasured() {
    site.issue("v2", 2025, entry("A", 2025, null, "http://site.invalid/a.pdf"),
        entry("B", 2025, null, "http://site.invalid/b.pdf"), entry("C", 2025, null, "http://site.invalid/c.pdf"),
        entry("D", 2025, null, "http://site.invalid/d.pdf"), entry("E", 2025, null, "http://site.invalid/e.pdf"));
    SampleFetcher f = fetcher(uri -> SamplePdfText.Result.UNAVAILABLE);
    SampleFetcher.Sample s = f.fetch(journal);
    assertThat(s.measured()).isFalse(); // five bare titles would be scored on another scale
    assertThat(s.articles()).isEmpty();
  }

  @Test
  void articlesWithAbstractsNeedNoPdfText() {
    site.issue("v2", 2025, entry("A", 2025, "<p>" + LONG + "</p>", "http://site.invalid/a.pdf"),
        entry("B", 2025, "<p>" + LONG + "</p>", null), entry("C", 2025, "<p>" + LONG + "</p>", null),
        entry("D", 2025, "<p>" + LONG + "</p>", null), entry("E", 2025, "<p>" + LONG + "</p>", null));
    SampleFetcher.Sample s = fetcher(uri -> SamplePdfText.Result.UNAVAILABLE).fetch(journal);
    assertThat(s.measured()).isTrue();
    assertThat(s.articles()).hasSize(5);
  }

  @Test
  void aSwitchedOffAdapterGivesNoSampleAndNoError() {
    site.off = true;
    site.issue("v2", 2025, entry("A", 2025, null, "http://site.invalid/a.pdf"));
    SampleFetcher.Sample s = fetcher().fetch(journal);
    assertThat(s.route()).isNull();
    assertThat(s.articles()).isEmpty();
    assertThat(s.measured()).isFalse(); // no row: the journal is sampled once the switch is on
    assertThat(pdfs.asked).isEmpty();
  }

  @Test
  void anUnknownAdapterGivesNoSample() {
    routeList.set(0, new SourceRoute(1, 7L, "HTML", "{\"adapter\":\"nope\"}", "VERIFIED", "SEED", null, null, null,
        null, null, Instant.parse("2026-01-01T00:00:00Z")));
    assertThat(fetcher().fetch(journal).articles()).isEmpty();
  }

  @Test
  void aBusyPdfLeavesItsArticleOut() {
    site.issue("v2", 2025, entry("A", 2025, null, "http://site.invalid/a.pdf"),
        entry("B", 2025, null, "http://site.invalid/b.pdf"), entry("C", 2025, null, null),
        entry("D", 2025, null, null), entry("E", 2025, null, null), entry("F", 2025, null, null));
    pdfs.answers.put("http://site.invalid/a.pdf", SamplePdfText.Result.LATER);
    SampleFetcher.Sample s = fetcher().fetch(journal);
    // five were wanted; the busy one is left out and the next newest takes its place
    assertThat(s.articles()).extracting(SampleArticle::title).doesNotContain("A");
    assertThat(s.articles()).hasSize(5);
  }

  @Test
  void tooManyBusyPdfsDeferTheTaskInsteadOfStoringAPoorSample() {
    site.issue("v2", 2025, entry("A", 2025, null, "http://site.invalid/a.pdf"),
        entry("B", 2025, null, "http://site.invalid/b.pdf"));
    pdfs.answers.put("http://site.invalid/a.pdf", SamplePdfText.Result.LATER);
    pdfs.answers.put("http://site.invalid/b.pdf", SamplePdfText.Result.LATER);
    assertThatThrownBy(() -> fetcher().fetch(journal)).isInstanceOf(ServiceOutageException.class)
        .isInstanceOf(SampleFetcher.PdfHostBusy.class);
  }

  /** After the handler's last deferral for a busy PDF host, the articles read are the sample. */
  @Test
  void settlingTakesTheArticlesRead() {
    site.issue("v2", 2025, entry("A", 2025, null, "http://site.invalid/a.pdf"),
        entry("B", 2025, null, "http://site.invalid/b.pdf"), entry("C", 2025, null, null));
    pdfs.answers.put("http://site.invalid/a.pdf", SamplePdfText.Result.LATER);
    pdfs.answers.put("http://site.invalid/b.pdf", SamplePdfText.Result.LATER);
    assertThatThrownBy(() -> fetcher().fetch(journal, false)).isInstanceOf(SampleFetcher.PdfHostBusy.class);
    SampleFetcher.Sample s = fetcher().fetch(journal, true);
    assertThat(s.measured()).isTrue();
    assertThat(s.route()).isEqualTo("HTML");
    assertThat(s.articles()).extracting(SampleArticle::title).containsExactly("C");
  }

  /** Not one article read even then: the journal cannot be measured yet (no empty row that would stand for a year). */
  @Test
  void settlingWithNothingReadIsNotMeasured() {
    site.issue("v2", 2025, entry("A", 2025, null, "http://site.invalid/a.pdf"),
        entry("B", 2025, null, "http://site.invalid/b.pdf"));
    pdfs.answers.put("http://site.invalid/a.pdf", SamplePdfText.Result.LATER);
    pdfs.answers.put("http://site.invalid/b.pdf", SamplePdfText.Result.LATER);
    assertThat(fetcher().fetch(journal, true).measured()).isFalse();
  }

  @Test
  void aHtmlRouteOfAnotherLayerIsNotRead() {
    site.issue("v2", 2025, entry("A", 2025, null, null));
    routeList.set(0, route(1, "OAI", "VERIFIED"));
    assertThat(fetcher().fetch(journal).articles()).isEmpty();
    assertThat(site.listings).isZero();
  }

  // ---- the text of a PDF

  private static byte[] tei(String abs, String body) {
    String a = abs == null ? "" : "<profileDesc><abstract><div><p>" + abs + "</p></div></abstract></profileDesc>";
    return ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><TEI xmlns=\"http://www.tei-c.org/ns/1.0\"><teiHeader><fileDesc>"
        + "<titleStmt><title level=\"a\" type=\"main\">T</title></titleStmt></fileDesc>" + a + "</teiHeader>"
        + "<text xml:lang=\"en\"><body><div><head>Intro</head>" + body + "</div></body></text></TEI>")
        .getBytes(StandardCharsets.UTF_8);
  }

  private static String paras(int n, String word) {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < n; i++) sb.append("<p>").append((word + " ").repeat(40).strip()).append("</p>");
    return sb.toString();
  }

  @Test
  void grobidAbstractPreferred() {
    String text = GrobidSamplePdfText.fromTei(tei("Aus bus sp. nov. is described from a single locality.",
        paras(5, "body")), w -> false);
    assertThat(text).isEqualTo("Aus bus sp. nov. is described from a single locality.");
  }

  @Test
  void withoutAnAbstractTheBodyIsTheText() {
    String text = GrobidSamplePdfText.fromTei(tei(null, "<p>First paragraph of the body.</p><p>Second one.</p>"),
        w -> false);
    assertThat(text).isEqualTo("First paragraph of the body. Second one.");
    assertThat(GrobidSamplePdfText.fromTei(tei(null, ""), w -> false)).isNull(); // no text at all
  }

  @Test
  void pdfTextCutAt3000() {
    String text = GrobidSamplePdfText.fromTei(tei(null, paras(30, "wordy")), w -> false);
    assertThat(text).hasSizeLessThanOrEqualTo(3000).hasSizeGreaterThan(2900);
    assertThat(text).startsWith("wordy wordy").endsWith("wordy"); // at a word boundary, no half word
    assertThat(text).doesNotEndWith(" ");
  }

  @Test
  void cutKeepsShortTextAndCutsAtTheLastBlank() {
    assertThat(GrobidSamplePdfText.cut("short text")).isEqualTo("short text");
    String exact = "a".repeat(3000);
    assertThat(GrobidSamplePdfText.cut(exact)).isEqualTo(exact);
    String words = ("abcdefghi ").repeat(400); // 4000 chars
    String cut = GrobidSamplePdfText.cut(words);
    assertThat(cut.length()).isLessThanOrEqualTo(3000);
    assertThat(cut).endsWith("abcdefghi");
    // no blank at all: cut hard at 3000
    assertThat(GrobidSamplePdfText.cut("x".repeat(5000))).hasSize(3000);
    // a word that starts before the limit and ends after it is dropped
    String edge = "y".repeat(2995) + " " + "zzzzzzzzzz" + " rest";
    assertThat(GrobidSamplePdfText.cut(edge)).isEqualTo("y".repeat(2995));
  }
}
