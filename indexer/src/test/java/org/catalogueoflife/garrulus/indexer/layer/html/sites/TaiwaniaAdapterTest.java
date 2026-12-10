package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.ExpectationCheck;
import org.catalogueoflife.garrulus.indexer.layer.html.FakeSiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.junit.jupiter.api.Test;

class TaiwaniaAdapterTest {

  private final TaiwaniaAdapter adapter = new TaiwaniaAdapter();

  private static FakeSiteContext site(String allIssues) {
    return new FakeSiteContext("https://taiwania.example.test/")
        .serve("/allissues", allIssues)
        .serve("/issue/71/4", "html/taiwania/issue-71-4.html")
        .serve("/citation/ris/tai.2025.70.585.pdf/2112", "html/taiwania/ris-2112.txt")
        .serve("/citation/ris/tai.2025.70.591.pdf/2113", "html/taiwania/ris-2113.txt");
  }

  private IssueEntries issue714() throws Exception {
    FakeSiteContext ctx = site("html/taiwania/allissues.html");
    IssueRef ref = adapter.issues(ctx).get(0);
    return adapter.entries(ctx, ref);
  }

  @Test
  void identity() {
    assertThat(adapter.id()).isEqualTo("taiwania");
    assertThat(adapter.defaultBase()).isEqualTo(URI.create("https://taiwania.ntu.edu.tw"));
    assertThat(adapter.revisit()).isEqualTo(Duration.ofDays(1));
    assertThat(adapter.reread()).isEqualTo(2); // a paper added late to the issue before the newest is found
    var x = adapter.expect();
    assertThat(x.minEntries()).isEqualTo(3);
    assertThat(x.authorsFill()).isEqualTo(0.9);
    assertThat(x.linkFill()).isEqualTo(1.0);
    assertThat(x.parseRate()).isEqualTo(0.95);
    assertThat(x.cadence()).isEqualTo(Period.ofMonths(4));
    assertThat(x.keyPattern().matcher("10.6165/tai.2025.70.585").matches()).isTrue();
    assertThat(x.keyPattern().matcher("10.6165/other.2025.70.585").matches()).isFalse();
  }

  @Test
  void taiwaniaIssuesFromInlineJson() throws Exception {
    FakeSiteContext ctx = site("html/taiwania/allissues.html");
    List<IssueRef> issues = adapter.issues(ctx);
    // newest first by (volume, issue); the static link to 71/4 is the same issue and is not listed twice
    assertThat(issues).extracting(IssueRef::key).containsExactly("71/4", "71/3", "71/2", "71/1", "70/4", "70/3");
    IssueRef newest = issues.get(0);
    assertThat(newest.url()).isEqualTo(URI.create("https://taiwania.example.test/issue/71/4"));
    assertThat(newest.date().year()).isEqualTo(2026);
    assertThat(issues.get(4).date().year()).isEqualTo(2025);
    assertThat(newest.label()).isEqualTo("Vol. 71 No. 4");
    // the list grows, so it is read as a page (never a 304)
    assertThat(ctx.fetched()).containsExactly(URI.create("https://taiwania.example.test/allissues"));
    assertThat(ctx.listed()).isEmpty(); // a growing listing is never read conditionally
  }

  @Test
  void taiwaniaStaticIssueAddedWhenMissing() throws Exception {
    List<IssueRef> issues = adapter.issues(site("html/taiwania/allissues-static-missing.html"));
    assertThat(issues).extracting(IssueRef::key).containsExactly("71/4", "71/3", "71/2", "70/4");
    assertThat(issues.get(0).url()).isEqualTo(URI.create("https://taiwania.example.test/issue/71/4"));
    assertThat(issues.get(0).date()).isNull();
  }

  @Test
  void taiwaniaBrokenInlineJsonFallsBackToStaticLink() throws Exception {
    List<IssueRef> issues = adapter.issues(site("html/taiwania/allissues-broken.html"));
    assertThat(issues).extracting(IssueRef::key).containsExactly("71/4");
  }

  @Test
  void taiwaniaEntriesFromRis() throws Exception {
    FakeSiteContext ctx = site("html/taiwania/allissues.html");
    IssueRef ref = adapter.issues(ctx).get(0);
    IssueEntries read = adapter.entries(ctx, ref);
    assertThat(read.unparsed()).isEmpty();
    assertThat(read.entries()).hasSize(2);

    Entry e = read.entries().get(0);
    assertThat(e.key()).isEqualTo("10.6165/tai.2025.70.585");
    assertThat(e.doi()).isEqualTo("10.6165/tai.2025.70.585");
    assertThat(e.title()).isEqualTo("Two new species of Fictiella (Araneae: Salticidae) from the Invented Range");
    assertThat(e.authors()).containsExactly("Exemplar, Ming-Hua", "Sample, Li-Wei");
    assertThat(e.abstractHtml()).isEqualTo("Two new species, <i>Fictiella exempli</i> sp. nov. and <i>F. modelli</i> sp. nov., "
        + "are described from the Invented Range. Both are compared with <i>F. typica</i>.");
    assertThat(e.date().year()).isEqualTo(2025);
    assertThat(e.date().month()).isEqualTo(8);
    assertThat(e.date().day()).isEqualTo(6);
    assertThat(e.volume()).isEqualTo("70");
    assertThat(e.issue()).isEqualTo("4");
    assertThat(e.pages()).isEqualTo("585-590");
    assertThat(e.articleUrl()).isEqualTo(URI.create("https://taiwania.example.test/abstract/2112"));
    assertThat(e.pdfUrl()).isEqualTo(URI.create("https://taiwania.example.test/download/tai.2025.70.585.pdf/2112/issue"));

    Entry two = read.entries().get(1);
    assertThat(two.doi()).isEqualTo("10.6165/tai.2025.70.591");
    assertThat(two.authors()).containsExactly("Modell, Hsin-Yi");
    assertThat(two.pdfUrl()).isEqualTo(URI.create("https://taiwania.example.test/download/tai.2025.70.591.pdf/2113/issue"));

    // the issue page, then one RIS per article (the repeated PDF link of article 2113 is read once)
    assertThat(ctx.fetched()).containsExactly(
        URI.create("https://taiwania.example.test/allissues"),
        URI.create("https://taiwania.example.test/issue/71/4"),
        URI.create("https://taiwania.example.test/citation/ris/tai.2025.70.585.pdf/2112"),
        URI.create("https://taiwania.example.test/citation/ris/tai.2025.70.591.pdf/2113"));
  }

  @Test
  void taiwaniaSkipsRisOfKnownArticles() throws Exception {
    FakeSiteContext ctx = site("html/taiwania/allissues.html").holding("10.6165/tai.2025.70.585");
    IssueRef ref = adapter.issues(ctx).get(0);
    IssueEntries read = adapter.entries(ctx, ref);
    // the article whose DOI (its PDF's file name) the route stored is not asked for its RIS again
    assertThat(read.entries()).extracting(Entry::doi).containsExactly("10.6165/tai.2025.70.591");
    assertThat(read.unparsed()).isEmpty();
    assertThat(ctx.fetched()).containsExactly(
        URI.create("https://taiwania.example.test/allissues"),
        URI.create("https://taiwania.example.test/issue/71/4"),
        URI.create("https://taiwania.example.test/citation/ris/tai.2025.70.591.pdf/2113"));
  }

  @Test
  void taiwaniaRisWithoutDoiIsUnparsed() throws Exception {
    FakeSiteContext ctx = new FakeSiteContext("https://taiwania.example.test/")
        .serve("/issue/71/4", "html/taiwania/issue-71-4-nodoi.html")
        .serve("/citation/ris/tai.2025.70.585.pdf/2112", "html/taiwania/ris-2112.txt")
        .serve("/citation/ris/tai.2025.70.599.pdf/2114", "html/taiwania/ris-2114.txt");
    IssueRef ref = new IssueRef("71/4", URI.create("https://taiwania.example.test/issue/71/4"), null, null);
    IssueEntries read = adapter.entries(ctx, ref);
    assertThat(read.entries()).extracting(Entry::doi).containsExactly("10.6165/tai.2025.70.585");
    // the key is the article URL, so repeated failures of one article are recognised
    assertThat(read.unparsed()).containsExactly("https://taiwania.example.test/abstract/2114");
  }

  @Test
  void taiwaniaGrowingIssueBelowTheMinimumPasses() throws Exception {
    // the newest issue gets its articles month by month: two of them pass while it is the newest listed
    assertThat(ExpectationCheck.check(adapter.expect(), issue714(), Set.of(), Set.of(), 0, true)).isNull();
    // once a newer issue is listed, two entries are fewer than the minimum of three, the only thing the check finds wrong
    assertThat(ExpectationCheck.check(adapter.expect(), issue714(), Set.of(), Set.of(), 0, false))
        .isEqualTo("2 entries (expected at least 3)");
  }
}
