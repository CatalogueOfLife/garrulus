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
import org.catalogueoflife.garrulus.store.ident.WebUrls;
import org.junit.jupiter.api.Test;

class BjeAdapterTest {

  private static final String FILES = "https://bje.example.test/cm/sites/default/files/publications/BJE/";

  private final BjeAdapter adapter = new BjeAdapter();

  private static FakeSiteContext site(int firstYear) {
    return new FakeSiteContext("https://bje.example.test/", "{}", firstYear)
        .serve("/", "html/bje/menu.html")
        .serve("/cm/belgian-journal-entomology-2026", "html/bje/year-2026.html")
        .serve("/cm/belgian-journal-entomology-2025", "html/bje/year-2025.html");
  }

  private IssueEntries read(String year) throws Exception {
    FakeSiteContext ctx = site(2000);
    IssueRef ref = adapter.issues(ctx).stream().filter(i -> i.key().equals(year)).findFirst().orElseThrow();
    return adapter.entries(ctx, ref);
  }

  @Test
  void identity() {
    assertThat(adapter.id()).isEqualTo("bje");
    assertThat(adapter.defaultBase()).isEqualTo(URI.create("https://www.srbe-kbve.be"));
    assertThat(adapter.revisit()).isEqualTo(Duration.ofDays(7));
    assertThat(adapter.reread()).isEqualTo(2); // a paper added late to the issue before the newest is found
    var x = adapter.expect();
    assertThat(x.minEntries()).isEqualTo(1);
    assertThat(x.authorsFill()).isEqualTo(1.0);
    assertThat(x.linkFill()).isEqualTo(1.0);
    assertThat(x.parseRate()).isEqualTo(0.9);
    assertThat(x.cadence()).isEqualTo(Period.ofMonths(6));
  }

  @Test
  void bjeYearPagesFromMenu() throws Exception {
    FakeSiteContext ctx = site(2000);
    List<IssueRef> issues = adapter.issues(ctx);
    // newest first; 1998 is before the first year kept, the range page 1999-2008 is no year page, and a link written
    // twice is one issue
    assertThat(issues).extracting(IssueRef::key).containsExactly("2026", "2025", "2024");
    assertThat(issues.get(0).url()).isEqualTo(URI.create("https://bje.example.test/cm/belgian-journal-entomology-2026"));
    assertThat(issues.get(0).date().year()).isEqualTo(2026);
    assertThat(issues.get(0).label()).isEqualTo("2026");
    assertThat(ctx.fetched()).containsExactly(URI.create("https://bje.example.test/"));
    assertThat(ctx.listed()).isEmpty(); // Ruling 12: the menu grows, so it is read as a page, never a 304

    // the first year kept moves the cut
    assertThat(adapter.issues(site(2025))).extracting(IssueRef::key).containsExactly("2026", "2025");
  }

  @Test
  void bjePairsAuthorsAndTitles() throws Exception {
    IssueEntries read = read("2026");
    assertThat(read.unparsed()).isEmpty();
    assertThat(read.entries()).hasSize(3);

    Entry a = read.entries().get(0);
    // italics stay in the entry (TitleText.clean drops them downstream); "(17pp)" and the link text are gone
    assertThat(a.title()).isEqualTo(
        "<i>Revision of the genus Exemplaria</i> in the imaginary valley (Coleoptera: Carabidae)");
    assertThat(a.authors()).containsExactly("Aline Exemple");
    assertThat(a.volume()).isEqualTo("165");
    assertThat(a.date().year()).isEqualTo(2026);
    assertThat(a.pdfUrl()).isEqualTo(URI.create(FILES + "BJE%202026/BJE_165_Exemple.pdf"));
    assertThat(a.key()).isEqualTo(WebUrls.normalise(FILES + "BJE%202026/BJE_165_Exemple.pdf"));
    assertThat(a.doi()).isNull();
    assertThat(a.articleUrl()).isNull();

    // the link wraps the title: its text is the title
    Entry b = read.entries().get(1);
    assertThat(b.title()).isEqualTo("First record of <i>Nomenia ficta</i> from Belgium");
    assertThat(b.authors()).containsExactly("Bruno Modèle", "Clara Specimen");
    assertThat(b.volume()).isEqualTo("164");

    Entry c = read.entries().get(2);
    assertThat(c.title()).isEqualTo("Notes on the Hymenoptera of an invented heath");
    assertThat(c.authors()).containsExactly("Dirk Voorbeeld", "Els Proef");
    assertThat(c.volume()).isEqualTo("163");

    assertThat(ExpectationCheck.check(adapter.expect(), read, Set.of(), Set.of())).isNull();
  }

  @Test
  void bjeEmptyH3sSkipped() throws Exception {
    // empty h3 and p elements sit between the pairs; they neither start a group nor become a title
    IssueEntries read = read("2026");
    assertThat(read.entries()).extracting(Entry::volume).containsExactly("165", "164", "163");
    assertThat(read.entries()).allSatisfy(e -> assertThat(e.title()).isNotBlank());
  }

  @Test
  void bjeLinkedTitleWithoutItsHeaderIsCounted() throws Exception {
    // vol. 160 is read; the special issue and the article under a header that lost its authors are PDFs no header
    // owns: candidates that failed, keyed by their PDF
    IssueEntries read = read("2025");
    assertThat(read.entries()).hasSize(1);
    assertThat(read.entries().get(0).title()).isEqualTo("The invented Diptera of a made-up fen");
    assertThat(read.unparsed()).containsExactlyInAnyOrder(
        WebUrls.normalise(FILES + "BJE%202025/BJE_special.pdf"),
        WebUrls.normalise(FILES + "BJE%202025/BJE_159_lost.pdf"));
  }
}
