package org.catalogueoflife.garrulus.indexer.layer.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedCheck.Belongs;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FeedCheckTest {

  private static final long ID = 7;
  private static final String TITLE_A = "A new species of Examplia from the invented valley";
  private static final String ABSTRACT = "<p>" + "This invented abstract describes a new species and keeps going for long enough "
      + "to pass the minimum number of letters that a stored abstract needs, which is one hundred letters.</p>";

  private WorkMapper works;
  private WorkIdentifierMapper identifiers;
  private FeedCheck check;
  private final Source journal = journal(ID, "Bulletin of Examples", "1234-5679", "2345-6787");

  @BeforeEach
  void setUp() {
    works = mock(WorkMapper.class);
    identifiers = mock(WorkIdentifierMapper.class);
    check = new FeedCheck(works, identifiers);
    when(works.recentTitles(ID, 200)).thenReturn(List.of(TITLE_A));
  }

  private static Source journal(long id, String title, String... issns) {
    return new Source(id, null, issns[0], List.of(issns), title, null, null, null, null, "FOLLOWED", "MANUAL", null, true,
        List.of(), null, null, List.of(), null, List.of(), null, null, null, null, null, null, null, null, null, null);
  }

  private static FeedItem item(String title, String doi, List<String> issns, String journalName, String date,
      String abstractHtml) {
    return new FeedItem(title, URI.create("https://example.org/a/" + Math.abs(title.hashCode())), null, List.of(), date,
        doi, issns, journalName, null, null, null, null, List.of(), List.of(), abstractHtml, List.of());
  }

  private static FeedItem plain(String title) {
    return item(title, null, List.of(), null, null, null);
  }

  private static Feed feed(String title, List<FeedItem> items) {
    return new Feed(Feed.Kind.RSS2, title, items);
  }

  private void works(int n) {
    when(works.countWorksUpTo(ID, 5)).thenReturn(n);
  }

  @Test
  void fiveWorksUseItemMatch() {
    works(5);
    List<FeedItem> items = new ArrayList<>();
    items.add(plain(TITLE_A));
    for (int i = 0; i < 5; i++) items.add(plain("Unrelated item number " + i));
    // 6 items, one match: a third (2) is needed; evidence (the journal's own ISSN) is not consulted with 5 works
    List<FeedItem> withIssn = new ArrayList<>();
    for (FeedItem it : items) {
      withIssn.add(item(it.title(), null, List.of("1234-5679"), "Bulletin of Examples", null, null));
    }
    assertThat(check.belongs(feed("Bulletin of Examples", withIssn), journal)).isEqualTo(Belongs.NO);

    items.add(plain("Unrelated item number 5"));
    items.add(plain("Another unrelated item"));
    // 8 items, one match: ceil(8/3) = 3 needed
    assertThat(check.belongs(feed("x", items), journal)).isEqualTo(Belongs.NO);

    // 2 items, one match: ceil(2/3) = 1
    assertThat(check.belongs(feed("x", List.of(plain(TITLE_A), plain("Other"))), journal)).isEqualTo(Belongs.YES);

    // 30 items: one match among the first 20 is enough, one at item 21 is not
    List<FeedItem> many = new ArrayList<>();
    for (int i = 0; i < 30; i++) many.add(plain("Unrelated item number " + i));
    List<FeedItem> late = new ArrayList<>(many);
    late.set(25, plain(TITLE_A));
    assertThat(check.belongs(feed("x", late), journal)).isEqualTo(Belongs.NO);
    many.set(10, plain(TITLE_A));
    assertThat(check.belongs(feed("x", many), journal)).isEqualTo(Belongs.YES);
  }

  /** A feed of the current issue, which Crossref and OpenAlex have not reached: no item is a work yet. */
  @Test
  void aFeedAheadOfTheWorksPassesOnItsOwnTitleOrIssn() {
    works(5);
    when(works.newestPublicationDate(ID)).thenReturn(java.time.LocalDate.of(2026, 6, 30));
    List<FeedItem> fresh = new ArrayList<>();
    for (int i = 0; i < 6; i++) fresh.add(item("Unrelated item number " + i, null, List.of(), null, "2026-12-0" + (i + 1), null));
    fresh.add(item("An older item", null, List.of(), null, "2024-06-30", null)); // a stray old one does not tip it
    assertThat(check.belongs(feed("Bulletin of Examples", fresh), journal)).isEqualTo(Belongs.YES);
    List<FeedItem> withIssn = fresh.stream().map(it -> item(it.title(), null, List.of("2345-6787"), null, it.date(), null)).toList();
    assertThat(check.belongs(feed("Latest issue", withIssn), journal)).isEqualTo(Belongs.YES);
    // nothing of the journal's own: no
    assertThat(check.belongs(feed("Latest issue", fresh), journal)).isEqualTo(Belongs.NO);
    // another journal's ISSN on the items: no, whatever the dates
    List<FeedItem> foreign = fresh.stream().map(it -> item(it.title(), null, List.of("9999-9994"), null, it.date(), null)).toList();
    assertThat(check.belongs(feed("Latest issue", foreign), journal)).isEqualTo(Belongs.NO);
  }

  @Test
  void aFeedNotAheadOfTheWorksIsJudgedByItsItemsAlone() {
    works(5);
    List<FeedItem> items = new ArrayList<>();
    for (int i = 0; i < 6; i++) items.add(item("Unrelated item number " + i, null, List.of(), null, "2026-12-0" + (i + 1), null));
    // the journal holds works newer than the items: their absence counts
    when(works.newestPublicationDate(ID)).thenReturn(java.time.LocalDate.of(2026, 12, 20));
    assertThat(check.belongs(feed("Bulletin of Examples", items), journal)).isEqualTo(Belongs.NO);
    // half of the dated items newer is not most of them
    when(works.newestPublicationDate(ID)).thenReturn(java.time.LocalDate.of(2026, 12, 3));
    assertThat(check.belongs(feed("Bulletin of Examples", items), journal)).isEqualTo(Belongs.NO);
    // no dated work at all: nothing to be ahead of
    when(works.newestPublicationDate(ID)).thenReturn(null);
    assertThat(check.belongs(feed("Bulletin of Examples", items), journal)).isEqualTo(Belongs.NO);
  }

  @Test
  void itemsAreMatchedByDoiToo() {
    works(5);
    when(identifiers.findWorkIdsInSource(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.eq(ID)))
        .thenReturn(List.of(99L));
    assertThat(check.belongs(feed("x", List.of(item("Not in the works", "10.9999/x.1", List.of(), null, null, null))),
        journal)).isEqualTo(Belongs.YES);
  }

  @Test
  void fewWorksFallBackToEvidence() {
    works(3);
    // the item rule says no (no title matches), the items carry the journal's other ISSN: yes
    Feed byIssn = feed("News", List.of(item("Unrelated one", null, List.of("2345-6787"), null, null, null),
        plain("Unrelated two"), plain("Unrelated three")));
    assertThat(check.belongs(byIssn, journal)).isEqualTo(Belongs.YES);
    // the item rule yes wins whatever the evidence says
    Feed byTitle = feed("News", List.of(item(TITLE_A, null, List.of("9999-9994"), "Other Journal", null, null)));
    assertThat(check.belongs(byTitle, journal)).isEqualTo(Belongs.YES);
    // an item's journal name with the journal's title key, case and punctuation apart
    Feed byName = feed("x", List.of(item("Unrelated", null, List.of(), "BULLETIN of examples.", null, null)));
    assertThat(check.belongs(byName, journal)).isEqualTo(Belongs.YES);
    // no evidence either way: the item rule's no stays unconfirmed
    assertThat(check.belongs(feed("Society news", List.of(plain("Unrelated"))), journal)).isEqualTo(Belongs.NO_EVIDENCE);
  }

  @Test
  void noWorksIssnEvidenceIsYes() {
    works(0);
    Feed byIssn = feed("Whatever", List.of(item("An item", null, List.of("1234-5679"), null, null, null)));
    assertThat(check.belongs(byIssn, journal)).isEqualTo(Belongs.YES);
    // the feed's channel title with the journal's title key
    assertThat(check.belongs(feed("The Bulletin of Examples", List.of(plain("An item"))), journal))
        .isEqualTo(Belongs.YES);
    assertThat(check.belongs(feed("Bulletin of Examples", List.of(plain("An item"))), journal)).isEqualTo(Belongs.YES);
    // an item's journal name
    assertThat(check.belongs(feed(null, List.of(item("An item", null, List.of(), "Bulletin of Examples", null, null))),
        journal)).isEqualTo(Belongs.YES);
  }

  @Test
  void citationsInTheNameFieldAreNoForeignJournal() {
    works(0);
    // dc:source citing the journal: its name followed by volume and pages
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "Bulletin of Examples 14: e1234", null,
        null))), journal)).isEqualTo(Belongs.YES);
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "Bulletin of Examples; Vol. 3 No. 1", null,
        null))), journal)).isEqualTo(Belongs.YES);
    // a citation of another journal says nothing; a bare name of another journal is against the feed
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "Other Journal; Vol. 3 No. 1", null,
        null))), journal)).isEqualTo(Belongs.NO_EVIDENCE);
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "Other Journal", null, null))), journal))
        .isEqualTo(Belongs.NO);
    // a name that merely begins with the journal's words is another journal's
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "Bulletin of Examples and Others", null,
        null))), journal)).isEqualTo(Belongs.NO);
    Source acta = journal(9, "Acta Zoologica", "3333-3335");
    when(works.countWorksUpTo(9, 5)).thenReturn(0);
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "Acta Zoologica Bulgarica", null, null))),
        acta)).isEqualTo(Belongs.NO);
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "Acta Zoologica (Stockholm) 12: 3", null,
        null))), acta)).isEqualTo(Belongs.YES);
    // accents and case fold: the title is found at the start of the citation
    assertThat(check.belongs(feed("x", List.of(item("An item", null, List.of(), "ACTA zoológica, 4", null, null))), acta))
        .isEqualTo(Belongs.YES);
  }

  @Test
  void foreignIssnsAreNo() {
    works(0);
    Feed foreign = feed("Publisher feed", List.of(item("An item", null, List.of("1111-1119"), null, null, null),
        item("Another", null, List.of("2222-2227"), null, null, null)));
    assertThat(check.belongs(foreign, journal)).isEqualTo(Belongs.NO);
    // a foreign journal name alone counts the same
    Feed foreignName = feed("x", List.of(item("An item", null, List.of(), "Some Other Journal", null, null)));
    assertThat(check.belongs(foreignName, journal)).isEqualTo(Belongs.NO);
    // and with 2 works too
    works(2);
    assertThat(check.belongs(foreign, journal)).isEqualTo(Belongs.NO);
  }

  @Test
  void nothingToGoOnIsNoEvidence() {
    works(0);
    assertThat(check.belongs(feed("Society news", List.of(plain("An item"), plain("Another"))), journal))
        .isEqualTo(Belongs.NO_EVIDENCE);
    assertThat(check.belongs(feed(null, List.of(plain("An item"))), journal)).isEqualTo(Belongs.NO_EVIDENCE);
    assertThat(check.belongs(feed("Society news", List.of()), journal)).isEqualTo(Belongs.NO_EVIDENCE);
  }

  @Test
  void publisherFeedIsMultiJournal() {
    works(0);
    Source other = journal(8, "Journal of Others", "1111-1119");
    when(works.countWorksUpTo(8, 5)).thenReturn(0);
    List<FeedItem> items = new ArrayList<>();
    items.add(item("a1", null, List.of(), "Journal of Others", null, null));
    items.add(item("a2", null, List.of(), "Journal of Others", null, null));
    items.add(item("b1", null, List.of(), "Bulletin of Examples", null, null));
    items.add(item("b2", null, List.of(), "bulletin of examples", null, null));
    FeedCheck.Result r = check.summarise(URI.create("https://example.org/feed"), feed("Publisher", items),
        List.of(journal, other));
    assertThat(r.multiJournal()).isTrue();
    assertThat(r.belongs()).containsEntry(ID, Belongs.YES).containsEntry(8L, Belongs.YES);

    // two ISSNs of one journal on the same items are one journal
    List<FeedItem> one = List.of(item("a1", null, List.of("1234-5679", "2345-6787"), null, null, null),
        item("a2", null, List.of("1234-5679", "2345-6787"), null, null, null),
        item("a3", null, List.of("1234-5679"), null, null, null));
    assertThat(check.summarise(URI.create("https://example.org/feed"), feed("x", one), List.of(journal)).multiJournal())
        .isFalse();
    // one name on 2 items and another on a single item: not enough
    List<FeedItem> few = List.of(item("a1", null, List.of(), "Journal of Others", null, null),
        item("a2", null, List.of(), "Journal of Others", null, null),
        item("b1", null, List.of(), "Bulletin of Examples", null, null));
    assertThat(check.summarise(URI.create("https://example.org/feed"), feed("x", few), List.of()).multiJournal())
        .isFalse();
    // two ISSNs, each on 2 items
    List<FeedItem> issns = List.of(item("a1", null, List.of("1111-1119"), null, null, null),
        item("a2", null, List.of("1111-1119"), null, null, null),
        item("b1", null, List.of("2222-2227"), null, null, null),
        item("b2", null, List.of("2222-2227"), null, null, null));
    assertThat(check.summarise(URI.create("https://example.org/feed"), feed("x", issns), List.of()).multiJournal())
        .isTrue();
  }

  @Test
  void sharesAndNewestComputed() {
    works(0);
    List<FeedItem> items = List.of(
        item("One", "10.9999/a.1", List.of(), null, "2026-11-02T10:00:00Z", ABSTRACT),
        item("Two", "10.9999/a.2", List.of(), null, "Tue, 8 Dec 2026 18:51:34 +0000", "<p>A teaser that is cut off…</p>"),
        item("Three", null, List.of(), null, "2026-12-01", null),
        item("Four", null, List.of(), null, "garbage", ABSTRACT));
    URI url = URI.create("https://example.org/feed");
    FeedCheck.Result r = check.summarise(url, new Feed(Feed.Kind.RSS1, "x", items), List.of(journal));
    assertThat(r.url()).isEqualTo(url);
    assertThat(r.kind()).isEqualTo(Feed.Kind.RSS1);
    assertThat(r.items()).isEqualTo(4);
    assertThat(r.doiShare()).isEqualTo(0.5);
    assertThat(r.abstractShare()).isEqualTo(0.5);
    assertThat(r.newest()).isEqualTo(LocalDate.of(2026, 12, 8));
    assertThat(r.multiJournal()).isFalse();
    assertThat(r.belongs()).containsOnlyKeys(ID);

    FeedCheck.Result empty = check.summarise(url, feed("x", List.of()), List.of());
    assertThat(empty.items()).isZero();
    assertThat(empty.doiShare()).isZero();
    assertThat(empty.newest()).isNull();
    assertThat(empty.belongs()).isEmpty();
  }

  @Test
  void citedTitleKeysListsThePrefixesBeforeAContinuation() {
    assertThat(FeedCheck.citedTitleKeys("Zootaxa 5612 (1): 1–20")).contains("zootaxa");
    assertThat(FeedCheck.citedTitleKeys("Bulletin of Examples, 14: e1234")).contains("bulletin of examples");
    assertThat(FeedCheck.citedTitleKeys("Acta Zoologica Bulgarica")).isEmpty();
    assertThat(FeedCheck.citedTitleKeys(null)).isEmpty();
    assertThat(FeedCheck.citedTitleKeys("Zootaxa 5612".repeat(100))).isEmpty();
    assertThat(FeedCheck.citesJournal("Acta Zoologica Bulgarica", "acta zoologica")).isFalse();
    assertThat(FeedCheck.citesJournal("Zootaxa 5612 (1): 1–20", "zootaxa")).isTrue();
  }

  @Test
  void citedTitleCutsAtTheVolume() {
    assertThat(FeedCheck.citedTitle("Some Journal 5612 (1): 1–20")).isEqualTo("Some Journal");
    assertThat(FeedCheck.citedTitle("Some Journal, 5612")).isEqualTo("Some Journal");
    assertThat(FeedCheck.citedTitle("  Some Journal (2020) 5  ")).isEqualTo("Some Journal");
    assertThat(FeedCheck.citedTitle("J. Nat. Hist. 5: 3")).isEqualTo("J. Nat. Hist");
    assertThat(FeedCheck.citedTitle("Proc. R. Soc. Lond.")).isEqualTo("Proc. R. Soc. Lond.");
    assertThat(FeedCheck.citedTitle("Plain Journal")).isEqualTo("Plain Journal");
  }
}
