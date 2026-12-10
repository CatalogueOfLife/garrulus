package org.catalogueoflife.garrulus.indexer.layer.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class ExpectationCheckTest {

  private static Entry entry(int n, String title, boolean authors, boolean link) {
    return new Entry(title, authors ? List.of("Jane Doe") : List.of(), null, null, null, null, null, null,
        link ? URI.create("https://example.org/a/" + n) : null, null, null);
  }

  private static List<Entry> entries(int count, boolean authors, boolean link) {
    List<Entry> l = new ArrayList<>();
    for (int i = 0; i < count; i++) l.add(entry(i, "Title " + i, authors, link));
    return l;
  }

  private static Expectations x(int min, double authors, double links, double parse, @Nullable Pattern key) {
    return new Expectations(min, authors, links, parse, key, Period.ofMonths(1));
  }

  private static IssueEntries read(List<Entry> e, String... unparsed) {
    return new IssueEntries(e, List.of(unparsed));
  }

  @Test
  void passesWhenAllIsWell() {
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(entries(10, true, true)), Set.of(), Set.of())).isNull();
  }

  @Test
  void tooFewEntries() {
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(entries(3, true, true)), Set.of(), Set.of()))
        .isEqualTo("3 entries (expected at least 5)");
  }

  @Test
  void growingIssueIsNotHeldToTheMinimum() {
    Expectations x = x(5, 0.9, 0.9, 0.95, null);
    assertThat(ExpectationCheck.check(x, read(entries(1, true, true)), Set.of(), Set.of(), 0, true)).isNull();
    assertThat(ExpectationCheck.check(x, read(List.of()), Set.of(), Set.of(), 0, true)).isNull();
    // every other rule still applies
    assertThat(ExpectationCheck.check(x, read(entries(2, false, true)), Set.of(), Set.of(), 0, true))
        .isEqualTo("authors on 0% of 2 entries (expected 90%)");
  }

  @Test
  void keptEntriesCountTowardTheMinimum() {
    Expectations x = x(5, 0.9, 0.9, 0.95, null);
    // two read again, three the adapter skipped as known
    assertThat(ExpectationCheck.check(x, read(entries(2, true, true)), Set.of(), Set.of(), 3, false)).isNull();
    assertThat(ExpectationCheck.check(x, read(entries(2, true, true)), Set.of(), Set.of(), 2, false))
        .isEqualTo("4 entries (expected at least 5)");
    // nothing read again: no fill to judge
    assertThat(ExpectationCheck.check(x, read(List.of()), Set.of(), Set.of(), 5, false)).isNull();
  }

  @Test
  void missingTitleFails() {
    List<Entry> e = entries(8, true, true);
    e.set(2, entry(2, " ", true, true));
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(e), Set.of(), Set.of()))
        .isEqualTo("title missing on 1 of 8 entries");
  }

  @Test
  void authorsFillBelowThreshold() {
    List<Entry> e = entries(25, false, true);
    for (int i = 0; i < 3; i++) e.set(i, entry(i, "Title " + i, true, true));
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(e), Set.of(), Set.of()))
        .isEqualTo("authors on 12% of 25 entries (expected 90%)");
  }

  @Test
  void linksFillBelowThreshold() {
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(entries(10, true, false)), Set.of(), Set.of()))
        .isEqualTo("links on 0% of 10 entries (expected 90%)");
  }

  @Test
  void zeroFillNotChecked() {
    // the entries are known only by their DOI: no authors and no links, which the adapter says it does not have
    List<Entry> e = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      e.add(new Entry("Title " + i, List.of(), null, null, null, null, null, "10.1234/x" + i, null, null, null));
    }
    assertThat(ExpectationCheck.check(x(5, 0, 0, 0.95, null), read(e), Set.of(), Set.of())).isNull();
  }

  @Test
  void parseRateCountsOnlyNewCandidates() {
    // 6 parsed entries are new, 20 candidates failed earlier and are known: passes
    String[] known = new String[20];
    for (int i = 0; i < 20; i++) known[i] = "bad" + i;
    IssueEntries r = read(entries(6, true, true), known);
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), r, Set.of(), Set.of(known))).isNull();
    // the same 20 unknown: 6 of 26 parsed, fails
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), r, Set.of(), Set.of()))
        .startsWith("parsed 6 of 26 new candidates");
  }

  @Test
  void knownParsedEntriesAreNotNew() {
    // known entries parsed fine; one new candidate failed: fewer than 5 new, a new parsed entry is missing -> fails
    List<Entry> e = entries(10, true, true);
    Set<String> keys = new java.util.HashSet<>();
    for (Entry en : e) keys.add(en.key());
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(e, "new1"), keys, Set.of()))
        .isNotNull();
    // and nothing new at all passes
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(e), keys, Set.of())).isNull();
  }

  @Test
  void keylessEntriesCountAsFailedCandidates() {
    List<Entry> e = entries(3, true, true);
    for (int i = 0; i < 6; i++) {
      e.add(new Entry("No key " + i, List.of("Jane Doe"), null, null, null, null, null, null, null, null, null));
    }
    // 3 new parsed of 9 new candidates
    assertThat(ExpectationCheck.check(x(5, 0.9, 0, 0.95, null), read(e), Set.of(), Set.of()))
        .isEqualTo("parsed 3 of 9 new candidates (expected 95%)");
  }

  @Test
  void fewNewCandidatesAllFailing() {
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(entries(8, true, true), "a", "b"),
        Set.copyOf(entries(8, true, true).stream().map(Entry::key).toList()), Set.of()))
        .isEqualTo("none of 2 new candidates parsed");
  }

  @Test
  void fewNewCandidatesSomeFailingStillPasses() {
    List<Entry> e = entries(8, true, true);
    Set<String> known = new java.util.HashSet<>();
    for (Entry en : e) known.add(en.key());
    known.remove(e.get(0).key());
    known.remove(e.get(1).key());
    // 2 new parsed and 1 new unparsed: fewer than 5 new candidates, one new parsed entry is enough
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, null), read(e, "a"), known, Set.of())).isNull();
  }

  @Test
  void keyPatternMismatch() {
    Pattern p = Pattern.compile("https://example\\.org/a/\\d");
    List<Entry> e = entries(6, true, true);
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, p), read(e), Set.of(), Set.of())).isNull();
    e.set(4, new Entry("Odd", List.of("Jane Doe"), null, null, null, null, null, null,
        URI.create("https://example.org/other/x"), null, null));
    assertThat(ExpectationCheck.check(x(5, 0.9, 0.9, 0.95, p), read(e), Set.of(), Set.of()))
        .isEqualTo("key https://example.org/other/x does not match " + p.pattern());
  }

  @Test
  void listingShrinks() {
    assertThat(ExpectationCheck.listing(0, null)).isEqualTo("no issues listed");
    assertThat(ExpectationCheck.listing(10, null)).isNull();
    assertThat(ExpectationCheck.listing(10, 10)).isNull();
    assertThat(ExpectationCheck.listing(12, 10)).isNull();
    assertThat(ExpectationCheck.listing(8, 10)).isEqualTo("8 issues listed, was 10");
  }
}
