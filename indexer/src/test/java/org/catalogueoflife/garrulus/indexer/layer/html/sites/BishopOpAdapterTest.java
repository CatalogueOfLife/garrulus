package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.ExpectationCheck;
import org.catalogueoflife.garrulus.indexer.layer.html.FakeSiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.junit.jupiter.api.Test;

class BishopOpAdapterTest {

  private static final String PDFS = "https://bishop.example.test/PUBS-ONLINE/pdf/";

  private final BishopOpAdapter adapter = new BishopOpAdapter();

  private static FakeSiteContext site(int firstYear) {
    return new FakeSiteContext("https://bishop.example.test/", "{}", firstYear)
        .serve("/PUBS-ONLINE/bmop.html", "html/bishop-op/bmop.html");
  }

  private IssueEntries read(int firstYear) throws Exception {
    FakeSiteContext ctx = site(firstYear);
    List<IssueRef> issues = adapter.issues(ctx);
    return adapter.entries(ctx, issues.get(0));
  }

  private static Entry byPdf(IssueEntries read, String file) {
    return read.entries().stream().filter(e -> e.pdfUrl().toString().equals(PDFS + file)).findFirst().orElseThrow();
  }

  @Test
  void identity() {
    assertThat(adapter.id()).isEqualTo("bishop-op");
    assertThat(adapter.defaultBase()).isEqualTo(URI.create("http://hbs.bishopmuseum.org"));
    assertThat(adapter.revisit()).isEqualTo(Duration.ofDays(7));
    assertThat(adapter.reread()).isEqualTo(1);
    var x = adapter.expect();
    assertThat(x.minEntries()).isEqualTo(1);
    assertThat(x.authorsFill()).isEqualTo(0.9);
    assertThat(x.linkFill()).isEqualTo(1.0);
    assertThat(x.parseRate()).isEqualTo(0.9);
    assertThat(x.cadence()).isEqualTo(Period.ofMonths(12));
  }

  @Test
  void bishopIsOnePseudoIssueReadWithTheListing() throws Exception {
    FakeSiteContext ctx = site(2000);
    List<IssueRef> issues = adapter.issues(ctx);
    assertThat(issues).hasSize(1);
    assertThat(issues.get(0).key()).isEqualTo("all");
    assertThat(issues.get(0).url()).isEqualTo(URI.create("https://bishop.example.test/PUBS-ONLINE/bmop.html"));
    assertThat(ctx.fetched()).containsExactly(issues.get(0).url());
    // Ruling 12: the single page is the listing, so its ETag can answer 304
    assertThat(ctx.listed()).containsExactly(issues.get(0).url());
  }

  @Test
  void bishopStripsBomAndParsesRecentSegments() throws Exception {
    // the fixture starts with a UTF-8 byte order mark, as the site's page does
    try (var in = getClass().getClassLoader().getResourceAsStream("html/bishop-op/bmop.html")) {
      byte[] head = in.readNBytes(3);
      assertThat(head).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
    }
    IssueEntries read = read(2000);
    Entry e = byPdf(read, "op175.pdf");
    assertThat(e.title()).isEqualTo(
        "Revision of the genus <i>Exemplaria</i> (Diptera: Dolichopodidae) of the imaginary islands");
    assertThat(e.authors()).containsExactly("Mary Example", "Tom Sample");
    assertThat(e.volume()).isEqualTo("175");
    assertThat(e.pages()).isEqualTo("1-29");
    assertThat(e.date().full()).isEqualTo(LocalDate.of(2026, 2, 12));
    assertThat(e.articleUrl()).isNull();
    assertThat(e.doi()).isNull();
    assertThat(e.abstractHtml()).isNull();
    assertThat(e.key()).isEqualTo(WebUrls.normalise(PDFS + "op175.pdf"));
    // every entry has a PDF, so every entry can be stored
    assertThat(read.entries()).allSatisfy(x -> assertThat(x.key()).isNotNull());
  }

  @Test
  void bishopMultiPaperVolumeNumber() throws Exception {
    IssueEntries read = read(2000);
    Entry a = byPdf(read, "op176p1-8.pdf");
    assertThat(a.volume()).isEqualTo("176");
    assertThat(a.title()).isEqualTo("A new species of <i>Nomenia</i> from the cloud forest");
    assertThat(a.authors()).containsExactly("Aroha Specimen");
    assertThat(a.pages()).isEqualTo("1-8");
    assertThat(a.date().full()).isEqualTo(LocalDate.of(2026, 4, 3));
    Entry b = byPdf(read, "op176p9-14.pdf");
    assertThat(b.volume()).isEqualTo("176");
    assertThat(b.pages()).isEqualTo("9-14");
    assertThat(b.date().full()).isEqualTo(LocalDate.of(2026, 6, 21));
    assertThat(byPdf(read, "op176p31-40.pdf").authors()).containsExactly("Li Wei", "Ana Muestra");
    assertThat(read.entries()).hasSize(5);
  }

  @Test
  void bishopOldSegmentsIgnored() throws Exception {
    // volumes 3 and 41 have no "published online": neither entries nor unparsed
    IssueEntries all = read(2000);
    assertThat(all.entries()).extracting(e -> e.volume()).doesNotContain("3", "41");
    assertThat(all.unparsed()).noneMatch(k -> k.contains("op03") || k.contains("op41"));
    // and the 2019 online date is older than the first year kept
    IssueEntries recent = read(2020);
    assertThat(recent.entries()).extracting(e -> e.volume()).containsOnly("175", "176");
    assertThat(recent.entries()).hasSize(4);
    assertThat(all.entries()).hasSize(5);
    assertThat(recent.unparsed()).hasSize(1);
  }

  @Test
  void bishopUnparsableRecentSegmentCounted() throws Exception {
    IssueEntries read = read(2000);
    // a recent segment the regex cannot read is a candidate that failed, keyed as Entry.key() keys a PDF entry
    assertThat(read.unparsed()).containsExactly(WebUrls.normalise(PDFS + "op176p15-30.pdf"));
    // a segment without "published online" is not a candidate at all
    assertThat(read.unparsed()).noneMatch(k -> k.contains("op176p41-50"));
    // 5 parsed of 6 candidates is below the 90% the adapter promises
    assertThat(ExpectationCheck.check(adapter.expect(), read, Set.of(), Set.of())).contains("parsed 5 of 6");
    // a failure the last visit already counted is not held against this one
    assertThat(ExpectationCheck.check(adapter.expect(), read, Set.of(), Set.copyOf(read.unparsed()))).isNull();
  }

  @Test
  void bishopEntryKeepsTheYearOfAnOnlineDateItCannotRead() throws Exception {
    FakeSiteContext ctx = new FakeSiteContext("https://bishop.example.test/")
        .serve("/PUBS-ONLINE/bmop.html", "html/bishop-op/bmop-dates.html");
    IssueEntries read = adapter.entries(ctx, adapter.issues(ctx).get(0));
    assertThat(read.unparsed()).isEmpty();
    // "Published Online" in capitals, and a date without its day: the entry keeps the year, which identifies it
    // again (with its title and first author) when the site moves its PDFs
    assertThat(read.entries()).extracting(e -> e.date().year()).containsExactly(2026, 2026);
    // a space in the PDF's file name is encoded
    assertThat(read.entries().get(0).pdfUrl()).isEqualTo(URI.create(PDFS + "op177%20p1-8.pdf"));
  }
}
