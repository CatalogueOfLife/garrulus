package org.catalogueoflife.garrulus.indexer.layer.html;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.time.Period;
import java.util.List;
import org.junit.jupiter.api.Test;

class SiteAdaptersTest {

  private static SiteAdapter adapter(String id) {
    return new SiteAdapter() {
      public String id() { return id; }
      public URI defaultBase() { return URI.create("https://example.org/"); }
      public Duration revisit() { return Duration.ofDays(7); }
      public int reread() { return 1; }
      public Expectations expect() { return new Expectations(1, 0, 0, 0.9, null, Period.ofMonths(1)); }
      public List<IssueRef> issues(SiteContext ctx) { return List.of(); }
      public IssueEntries entries(SiteContext ctx, IssueRef issue) { return new IssueEntries(List.of(), List.of()); }
    };
  }

  @Test
  void findsByIdAndListsIds() {
    SiteAdapters a = new SiteAdapters(List.of(adapter("one"), adapter("two")));
    assertThat(a.get("one").id()).isEqualTo("one");
    assertThat(a.get("none")).isNull();
    assertThat(a.ids()).containsExactlyInAnyOrder("one", "two");
  }

  @Test
  void emptyListIsFine() {
    assertThat(new SiteAdapters(List.of()).ids()).isEmpty();
  }

  @Test
  void duplicateIdFailsTheStart() {
    assertThatThrownBy(() -> new SiteAdapters(List.of(adapter("one"), adapter("one"))))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("one");
  }
}
