package org.catalogueoflife.garrulus.indexer.layer.html.sites;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.ExpectationCheck;
import org.catalogueoflife.garrulus.indexer.layer.html.FakeSiteContext;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueEntries;
import org.catalogueoflife.garrulus.indexer.layer.html.IssueRef;
import org.junit.jupiter.api.Test;

class AmmBiolAdapterTest {

  private final AmmBiolAdapter adapter = new AmmBiolAdapter();

  private static FakeSiteContext site() {
    return new FakeSiteContext("https://amm.example.test/")
        .serve("/contents-on-line/archive/", "html/amm-biol/archive.html")
        .serve("/detail/?tx_odcatalog_show[product]=375&tx_odcatalog_show[controller]=Product&cHash=0a1b2c3d4e5f",
            "html/amm-biol/issue-375.html");
  }

  private IssueEntries issue375() throws Exception {
    FakeSiteContext ctx = site();
    IssueRef ref = adapter.issues(ctx).get(0);
    return adapter.entries(ctx, ref);
  }

  @Test
  void identity() {
    assertThat(adapter.id()).isEqualTo("amm-biol");
    assertThat(adapter.defaultBase()).isEqualTo(URI.create("https://www.ammbiol.com"));
    assertThat(adapter.revisit()).isEqualTo(Duration.ofDays(14));
    assertThat(adapter.reread()).isEqualTo(2); // a paper added late to the issue before the newest is found
    assertThat(adapter.expect().minEntries()).isEqualTo(3);
    assertThat(adapter.expect().parseRate()).isEqualTo(0.9);
    assertThat(adapter.expect().cadence()).isEqualTo(Period.ofMonths(12));
  }

  @Test
  void ammKeysByProductId() throws Exception {
    FakeSiteContext ctx = site();
    List<IssueRef> issues = adapter.issues(ctx);
    // listing order is kept (newest first on the site); an encoded query and a slug link are keyed too
    assertThat(issues).extracting(IssueRef::key).containsExactly("375", "377", "370", "acta-musei-moraviae-109-1-2024");
    assertThat(issues.get(0).label()).isEqualTo("Scientiae biologicae 110/1-2 2025");
    assertThat(issues.get(0).date().year()).isEqualTo(2025);
    assertThat(issues.get(2).date().year()).isEqualTo(2024);
    // on the context's base
    assertThat(issues.get(0).url().toString()).startsWith("https://amm.example.test/detail/?tx_odcatalog_show");
    assertThat(issues.get(3).url()).isEqualTo(URI.create("https://amm.example.test/acta-musei-moraviae-109-1-2024/"));
    assertThat(ctx.fetched()).containsExactly(URI.create("https://amm.example.test/contents-on-line/archive/"));
    assertThat(ctx.listed()).isEmpty(); // a growing listing is never read conditionally
  }

  @Test
  void ammReadsAbstractsAndPdfs() throws Exception {
    IssueEntries read = issue375();
    List<Entry> entries = read.entries();
    assertThat(entries).hasSize(3);
    Entry e = entries.get(0);
    assertThat(e.authors()).containsExactly("Jan Vzorový", "Petr Zkušební");
    assertThat(e.pdfUrl()).isEqualTo(URI.create(
        "https://amm.example.test/fileadmin/user_upload/01Vzorovy_AMMSciBiol110_1-2.pdf"));
    assertThat(e.abstractHtml()).isEqualTo(
        "The genus <i>Exemplaria</i> is revised and three species are recognised, including <i>E. vzorova</i> sp. nov. A key is given.");
    assertThat(entries.get(1).abstractHtml()).isEqualTo(
        "Breeding birds were counted over three seasons. Forty species are listed &amp; their density is compared.");
    assertThat(entries.get(2).abstractHtml()).isNull(); // the short copy is never used
    assertThat(entries.get(2).authors()).containsExactly("Karel Ukázka");
    assertThat(e.articleUrl()).isNull();
    assertThat(e.doi()).isNull();
    // an entry with no title is a candidate that failed
    assertThat(read.unparsed()).hasSize(1);
    assertThat(read.unparsed().get(0)).contains("04Nameless_AMMSciBiol110_1-2.pdf");
  }

  @Test
  void ammDateFromPublishedOn() throws Exception {
    for (Entry e : issue375().entries()) {
      assertThat(e.date().full()).isEqualTo(LocalDate.of(2025, 12, 31));
      assertThat(e.volume()).isEqualTo("110");
      assertThat(e.issue()).isEqualTo("1-2");
    }
  }

  @Test
  void ammBilingualTitleVerbatim() throws Exception {
    assertThat(issue375().entries().get(0).title()).isEqualTo(
        "A synthetic revision of the genus Exemplaria [Syntetická revize rodu Exemplaria] (Insecta: Coleoptera)");
  }

  @Test
  void ammFixtureMeetsItsExpectationsExceptTheNamelessEntry() throws Exception {
    // the nameless entry is a new unparsed candidate, but with fewer than 5 candidates one parsed entry is enough
    assertThat(ExpectationCheck.check(adapter.expect(), issue375(), java.util.Set.of(), java.util.Set.of())).isNull();
  }

  private IssueEntries read(String resource) throws Exception {
    URI url = URI.create("https://amm.example.test/detail/?tx_odcatalog_show[product]=900");
    FakeSiteContext ctx = new FakeSiteContext("https://amm.example.test/").serve(url.toString(), resource);
    return adapter.entries(ctx, new IssueRef("900", url, null, null));
  }

  @Test
  void ammToleratesOneStrayItem() throws Exception {
    // 9 parsed and 1 title-less li: 10 new candidates, rate 0.9, which the expectation allows
    IssueEntries one = read("html/amm-biol/issue-stray-one.html");
    assertThat(one.entries()).hasSize(9);
    assertThat(one.unparsed()).hasSize(1); // still reported: a real partial-breakage signal
    assertThat(ExpectationCheck.check(adapter.expect(), one, java.util.Set.of(), java.util.Set.of())).isNull();

    // 8 parsed and 2 title-less: rate 0.8 is below 0.9, the route is held to it
    IssueEntries two = read("html/amm-biol/issue-stray-two.html");
    assertThat(two.entries()).hasSize(8);
    assertThat(two.unparsed()).hasSize(2);
    assertThat(ExpectationCheck.check(adapter.expect(), two, java.util.Set.of(), java.util.Set.of()))
        .contains("parsed 8 of 10 new candidates");
  }
}
