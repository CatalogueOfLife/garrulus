package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.ExpectationCheck;
import org.catalogueoflife.garrulus.indexer.layer.html.FakeSiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.junit.jupiter.api.Test;

class KrColeopteraAdapterTest {

  private final KrColeopteraAdapter adapter = new KrColeopteraAdapter();

  private static FakeSiteContext site() {
    return new FakeSiteContext("https://kr.example.test/")
        .serve("/volumes", "html/kr-coleoptera/volumes.html")
        .serve("/volumes/38", "html/kr-coleoptera/volume-38.html");
  }

  private IssueEntries volume38() throws Exception {
    FakeSiteContext ctx = site();
    IssueRef ref = adapter.issues(ctx).stream().filter(r -> r.key().equals("38")).findFirst().orElseThrow();
    return adapter.entries(ctx, ref);
  }

  @Test
  void identity() {
    assertThat(adapter.id()).isEqualTo("kr-coleoptera");
    assertThat(adapter.defaultBase()).isEqualTo(URI.create("https://kr.coleoptera.at"));
    assertThat(adapter.revisit()).isEqualTo(Duration.ofDays(7));
    assertThat(adapter.reread()).isEqualTo(2); // a paper added late to the issue before the newest is found
    assertThat(adapter.expect().cadence()).isEqualTo(Period.ofMonths(12));
    assertThat(adapter.expect().minEntries()).isEqualTo(2);
  }

  @Test
  void krListsVolumesNewestFirst() throws Exception {
    FakeSiteContext ctx = site();
    List<IssueRef> issues = adapter.issues(ctx);
    assertThat(issues).extracting(IssueRef::key).containsExactly("38", "37", "12");
    // on the context's base, not the link's host; the year is 1930 + the volume
    assertThat(issues.get(0).url()).isEqualTo(URI.create("https://kr.example.test/volumes/38"));
    assertThat(issues.get(0).date().year()).isEqualTo(2026);
    assertThat(issues.get(1).date().year()).isEqualTo(2025);
    assertThat(issues.get(0).label()).isEqualTo("Volume 96");
    // the listing grows with the year, so it is read as a page (never a 304)
    assertThat(ctx.fetched()).containsExactly(URI.create("https://kr.example.test/volumes"));
    assertThat(ctx.listed()).isEmpty(); // a growing listing is never read conditionally
  }

  @Test
  void krSplitsHeadingsWithMinusSign() throws Exception {
    List<Entry> entries = volume38().entries();
    assertThat(entries).hasSize(3);
    Entry e = entries.get(0);
    assertThat(e.authors()).containsExactly("M. EXEMPLAR");
    assertThat(e.title()).isEqualTo(
        "On a collection of scaritine beetles from the Synthetic Highlands (Coleoptera: Carabidae: Scaritinae)");
    assertThat(e.pages()).isEqualTo("1-19");
    assertThat(e.volume()).isEqualTo("96");
    assertThat(e.date().year()).isEqualTo(2026);
    assertThat(e.pdfUrl().toString()).isEqualTo(
        "https://kr.example.test/rails/active_storage/blobs/redirect/eyJfc3ludGhldGljIjoxMX0/BD_96_02_Exemplar.pdf?disposition=inline");
    assertThat(e.articleUrl()).isNull();
    assertThat(e.doi()).isNull();

    Entry two = entries.get(1);
    assertThat(two.authors()).containsExactly("A. SAMPLE", "B. MODELL");
    assertThat(two.pages()).isEqualTo("21-34");
    Entry single = entries.get(2);
    assertThat(single.pages()).isEqualTo("35");
    assertThat(single.title()).isEqualTo("A new species of Fictus from the Invented Mountains");
  }

  @Test
  void krSkipsFrontMatter() throws Exception {
    IssueEntries read = volume38();
    assertThat(read.entries()).extracting(Entry::title).noneMatch(t -> t.toLowerCase().contains("front matter"));
    assertThat(read.unparsed()).noneMatch(k -> k.contains("Front"));
  }

  @Test
  void krAbstractOptional() throws Exception {
    List<Entry> entries = volume38().entries();
    assertThat(entries.get(0).abstractHtml()).isEqualTo(
        "Scaritine beetles collected in the Synthetic Highlands are listed. <i>Clivina exempli</i> sp. nov. is described and the genus <i>Clivina</i> is discussed.");
    assertThat(entries.get(1).abstractHtml()).isNull(); // no trix-content
    assertThat(entries.get(2).abstractHtml()).isNull(); // an empty trix-content
  }

  @Test
  void krBrokenHeadingIsUnparsed() throws Exception {
    IssueEntries read = volume38();
    assertThat(read.unparsed()).hasSize(1);
    assertThat(read.unparsed().get(0)).contains("BD_96_99_Odd.pdf");
  }

  @Test
  void krFixtureMeetsItsExpectations() throws Exception {
    // 3 parsed of 4 new candidates: below the rate for 5 or more candidates only, so the issue passes
    assertThat(ExpectationCheck.check(adapter.expect(), volume38(), java.util.Set.of(), java.util.Set.of())).isNull();
  }
}
