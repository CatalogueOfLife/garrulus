package org.catalogueoflife.garrulus.store.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class HtmlStateMapperIT extends AbstractPostgresIT {

  @Autowired HtmlStateMapper state;
  @Autowired AdminNoticeMapper notices;
  @Autowired JdbcTemplate jdbc;

  private long route(String title) {
    long source = jdbc.queryForObject("INSERT INTO source (title, origin) VALUES (?, 'MANUAL') RETURNING id",
        Long.class, title);
    return jdbc.queryForObject("INSERT INTO source_route (source_id, layer, config, origin) "
        + "VALUES (?, 'HTML', '{\"url\":\"https://example.org/j\"}', 'ADMIN') RETURNING id", Long.class, source);
  }

  private static Instant now() {
    return Instant.now().truncatedTo(ChronoUnit.MILLIS);
  }

  @Test
  void routeStateRoundTrip() {
    long r = route("Route state");
    assertThat(state.route(r)).isNull();
    Instant visit = now();
    Instant newIssue = visit.minus(3, ChronoUnit.DAYS);
    assertThat(state.upsertRoute(new HtmlRoute(r, 42, visit, newIssue, 1))).isEqualTo(1);
    assertThat(state.route(r)).isEqualTo(new HtmlRoute(r, 42, visit, newIssue, 1));

    assertThat(state.upsertRoute(new HtmlRoute(r, null, null, null, 0))).isEqualTo(1);
    assertThat(state.route(r)).isEqualTo(new HtmlRoute(r, null, null, null, 0));
  }

  @Test
  void issueEntriesAndUnparsedRoundTrip() {
    long r = route("Issue state");
    Instant first = now().minus(2, ChronoUnit.DAYS);
    Map<String, String> entries = Map.of("a/1", "h1", "a/2", "h2", "a/\"3\"", "h,3 {x}");
    List<String> unparsed = List.of("u/1", "u/2");
    assertThat(state.upsertIssue(new HtmlIssue(r, "2026-1", "Vol. 1", "https://example.org/j/1", first, null,
        entries, unparsed))).isEqualTo(1);

    HtmlIssue got = state.issue(r, "2026-1");
    assertThat(got.label()).isEqualTo("Vol. 1");
    assertThat(got.url()).isEqualTo("https://example.org/j/1");
    assertThat(got.firstSeen()).isEqualTo(first);
    assertThat(got.lastRead()).isNull();
    assertThat(got.entries()).isEqualTo(entries);
    assertThat(got.unparsed()).containsExactly("u/1", "u/2");

    // an update keeps first_seen and replaces the rest
    Instant read = now();
    state.upsertIssue(new HtmlIssue(r, "2026-1", null, "https://example.org/j/1b", read, read,
        Map.of("a/1", "h1x"), List.of()));
    HtmlIssue again = state.issue(r, "2026-1");
    assertThat(again.firstSeen()).isEqualTo(first);
    assertThat(again.lastRead()).isEqualTo(read);
    assertThat(again.label()).isNull();
    assertThat(again.url()).isEqualTo("https://example.org/j/1b");
    assertThat(again.entries()).isEqualTo(Map.of("a/1", "h1x"));
    assertThat(again.unparsed()).isEmpty();

    state.upsertIssue(new HtmlIssue(r, "2025-4", null, "https://example.org/j/0", first, null, Map.of(), List.of()));
    assertThat(state.issues(r)).extracting(HtmlIssue::issueKey).containsExactly("2025-4", "2026-1");
    assertThat(state.issue(r, "2025-4").entries()).isEmpty();
    assertThat(state.issue(r, "nope")).isNull();
  }

  @Test
  void deletedRouteDropsItsState() {
    long r = route("Cascade");
    state.upsertRoute(new HtmlRoute(r, 1, now(), null, 0));
    state.upsertIssue(new HtmlIssue(r, "k", null, "https://example.org/k", now(), null, Map.of("e", "h"),
        List.of("u")));
    jdbc.update("DELETE FROM source_route WHERE id = ?", r);
    assertThat(state.route(r)).isNull();
    assertThat(state.issues(r)).isEmpty();
  }

  @Test
  void htmlNoticeKindsAccepted() {
    assertThat(notices.insert("HTML_ADAPTER_BROKEN", "html-broken:test:1", "Broken", "body")).isEqualTo(1);
    assertThat(notices.insert("HTML_ADAPTER_QUIET", "html-quiet:test:1", "Quiet", "body")).isEqualTo(1);
  }
}
