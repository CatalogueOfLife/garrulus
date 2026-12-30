package org.catalogueoflife.garrulus.store.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class PdfLinkMapperIT extends AbstractPostgresIT {

  @Autowired PdfLinkMapper links;
  @Autowired JdbcTemplate jdbc;

  private long work(String textLevel, String licence, String bestOaUrl) {
    return jdbc.queryForObject("INSERT INTO work (origin, title, text_level, license, best_oa_url)"
        + " VALUES ('LIVE', 'pdf link test', ?, ?, ?) RETURNING id", Long.class, textLevel, licence, bestOaUrl);
  }

  @Test
  void addAllKeepsOneRowPerUrlAndFillsLicence() {
    long w = work("NO_TEXT", null, null);
    assertThat(links.addAll(w, List.of(new PdfCandidate("https://a.example/x.pdf", "OAI", null, false),
        new PdfCandidate("https://a.example/y.pdf", "FEED", "cc-by", false)))).isEqualTo(2);
    // the same URL again from another origin: one row, the first origin stays, a missing licence is filled,
    // repository is ORed
    assertThat(links.addAll(w, List.of(new PdfCandidate("https://a.example/x.pdf", "ZENODO", "cc-by-nc", true),
        new PdfCandidate("https://a.example/y.pdf", "OAI", "cc0", false)))).isEqualTo(1);
    // nothing new: nothing changed
    assertThat(links.addAll(w, List.of(new PdfCandidate("https://a.example/x.pdf", "OAI", null, false)))).isZero();
    var rows = links.forWork(w);
    assertThat(rows).hasSize(2);
    WorkPdfLink x = rows.stream().filter(r -> r.url().endsWith("x.pdf")).findFirst().orElseThrow();
    assertThat(x.origin()).isEqualTo("OAI");
    assertThat(x.licence()).isEqualTo("cc-by-nc");
    assertThat(x.repository()).isTrue();
    assertThat(x.lastTry()).isNull();
    assertThat(x.outcome()).isNull();
    WorkPdfLink y = rows.stream().filter(r -> r.url().endsWith("y.pdf")).findFirst().orElseThrow();
    assertThat(y.licence()).isEqualTo("cc-by"); // a licence already there is kept
    assertThat(y.repository()).isFalse();
    assertThat(links.hasCandidates(w)).isTrue();
    assertThat(links.hasCandidates(w + 100000)).isFalse();
  }

  @Test
  void hostOutcomesCountTriedOkDownForbiddenAndSkipped() {
    long w = work("NO_TEXT", null, null);
    String a = "https://Tok:pw@Host-Outcome-A.example:8443/";
    String b = "https://host-outcome-b.example/";
    links.addAll(w, List.of(new PdfCandidate(a + "1.pdf", "OAI", null, false), new PdfCandidate(a + "2.pdf", "OAI", null, false),
        new PdfCandidate(a + "3.pdf", "OAI", null, false), new PdfCandidate(a + "4.pdf", "OAI", null, false),
        new PdfCandidate(b + "1.pdf", "FEED", null, false), new PdfCandidate(b + "2.pdf", "FEED", null, false)));
    links.setOutcome(w, a + "1.pdf", "OK");
    links.setOutcome(w, a + "2.pdf", "ROBOTS");
    links.setOutcome(w, a + "3.pdf", "NOT_PDF");
    // a4 never tried; b1 old (outside the window); b2 tried now
    links.setOutcome(w, b + "1.pdf", "OK");
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - interval '40 days' WHERE url = ?", b + "1.pdf");
    links.setOutcome(w, b + "2.pdf", "HOST_SKIPPED");
    links.addAll(w, List.of(new PdfCandidate(b + "3.pdf", "FEED", null, false),
        new PdfCandidate(b + "4.pdf", "FEED", null, false), new PdfCandidate(a + "5.pdf", "OAI", null, false),
        new PdfCandidate(a + "6.pdf", "OAI", null, false), new PdfCandidate(a + "7.pdf", "OAI", null, false)));
    links.setOutcome(w, b + "3.pdf", "TDM_RESERVED");
    links.setOutcome(w, b + "4.pdf", "CAPPED");
    links.setOutcome(w, a + "5.pdf", "SEARCH_OPT_OUT");
    links.setOutcome(w, a + "6.pdf", "DOWN");
    links.setOutcome(w, a + "7.pdf", "BUSY");
    var rows = links.hostOutcomes(java.time.Instant.now().minus(java.time.Duration.ofDays(30)), 1000).stream()
        .filter(r -> r.host().startsWith("host-outcome-")).toList();
    // tried: neither forbidden, skipped, capped nor busy; forbidden: robots.txt, search=no, a TDM reservation; skipped:
    // hosts skipped after refusals; most candidates first, whatever became of them
    assertThat(rows).containsExactly(new PdfLinkMapper.HostOutcome("host-outcome-a.example", 3, 1, 1, 2, 0),
        new PdfLinkMapper.HostOutcome("host-outcome-b.example", 0, 0, 0, 1, 1));
    assertThat(links.hostOutcomes(java.time.Instant.now().minus(java.time.Duration.ofDays(30)), 1)).hasSize(1);
  }

  @Test
  void outcomeSetsLastTry() {
    long w = work("NO_TEXT", null, null);
    links.addAll(w, List.of(new PdfCandidate("https://b.example/x.pdf", "OAI", null, false)));
    assertThat(links.setOutcome(w, "https://b.example/x.pdf", "NOT_PDF")).isEqualTo(1);
    WorkPdfLink l = links.forWork(w).get(0);
    assertThat(l.outcome()).isEqualTo("NOT_PDF");
    assertThat(l.lastTry()).isNotNull();
    assertThat(links.setOutcome(w, "https://b.example/none.pdf", "NOT_PDF")).isZero();
  }

  @Test
  void untriedWorksArePagedByIdWithoutThoseThatHaveOrMayGetAnotherText() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    long two = work("ABSTRACT_ONLY", null, null); // two candidates, one row
    long unresolved = work(null, null, null);
    long full = work("FULLTEXT", null, null);
    long tried = work("NO_TEXT", null, null);
    long fetching = work("NO_TEXT", null, null);
    long reading = work("NO_TEXT", null, null);
    long done = work("NO_TEXT", null, null);
    long backfill = backfill("TITLE_ONLY");
    for (long w : new long[] {two, unresolved, full, tried, fetching, reading, done, backfill})
      links.addAll(w, List.of(new PdfCandidate("https://c.example/" + w + ".pdf", "OAI", null, false)));
    links.addAll(two, List.of(new PdfCandidate("https://c.example/second.pdf", "OAI", null, false)));
    links.setOutcome(tried, "https://c.example/" + tried + ".pdf", "GONE");
    jdbc.update("INSERT INTO task (type, payload, priority, dedup_key, state) VALUES "
        + "('PDF_FETCH', '{}', 3, ?, 'QUEUED'), ('PDF_READ', '{}', 3, ?, 'RUNNING'), ('PDF_FETCH', '{}', 3, ?, 'DONE')", "f:" + fetching, "r:" + reading,
        "f:" + done);

    List<PdfLinkMapper.PendingWork> all = links.untriedWorks(0, "f:", "r:", 100);

    assertThat(all).containsExactly(new PdfLinkMapper.PendingWork(two, false, false),
        new PdfLinkMapper.PendingWork(fetching, false, true), new PdfLinkMapper.PendingWork(reading, false, true),
        new PdfLinkMapper.PendingWork(done, false, false), new PdfLinkMapper.PendingWork(backfill, true, false));
    assertThat(links.untriedWorks(0, "f:", "r:", 2)).isEqualTo(all.subList(0, 2));
    assertThat(links.untriedWorks(fetching, "f:", "r:", 2)).isEqualTo(all.subList(2, 4));
    assertThat(links.untriedWorks(backfill, "f:", "r:", 2)).isEmpty();
    jdbc.update("DELETE FROM task");
  }

  @Test
  void worksToRetryAreThoseUnansweredForADayTheLongestFirst() {
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    long down = work("NO_TEXT", null, null);
    long capped = work("NO_TEXT", null, null);
    long stored = work("ABSTRACT_ONLY", null, null);
    long recent = work("NO_TEXT", null, null);
    long untried = work("NO_TEXT", null, null);
    long full = work("FULLTEXT", null, null);
    long old = backfill("NO_TEXT");
    for (long w : new long[] {down, capped, stored, recent, untried, full, old})
      links.addAll(w, List.of(new PdfCandidate("https://c.example/" + w + ".pdf", "OAI", null, false)));
    retried(down, "DOWN", 2);
    retried(capped, "CAPPED", 4);
    retried(stored, "STORED", 3);
    retried(recent, "DOWN", 0);
    retried(full, "DOWN", 5);
    retried(old, "BUSY", 2);
    Instant retryBefore = Instant.now().minus(Duration.ofDays(1));

    assertThat(links.retryWorks(false, retryBefore, false, "f:", "r:", 100)).extracting(PdfLinkMapper.PendingWork::id)
        .containsExactly(capped, stored, down);
    assertThat(links.retryWorks(false, retryBefore, false, "f:", "r:", 1)).extracting(PdfLinkMapper.PendingWork::id)
        .containsExactly(capped);
    assertThat(links.retryWorks(true, retryBefore, false, "f:", "r:", 100))
        .containsExactly(new PdfLinkMapper.PendingWork(old, true, false));
  }

  private long backfill(String level) {
    return jdbc.queryForObject("INSERT INTO work (origin, title, text_level) VALUES ('BACKFILL', 'b', ?) RETURNING id",
        Long.class, level);
  }

  private void retried(long work, String outcome, int days) {
    links.setOutcome(work, "https://c.example/" + work + ".pdf", outcome);
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - make_interval(days => ?) WHERE work_id = ?", days, work);
  }

  /** V47: every branch of the candidates PDF_PENDING looks for has an index, else it reads the whole table. */
  @Test
  void theDueCandidatesAreFoundByIndex() {
    String due = "SELECT work_id FROM work_pdf_link l WHERE l.last_try IS NULL "
        + "OR (l.outcome IN ('DOWN', 'CAPPED', 'BUSY', 'STORED') AND l.last_try < now()) "
        + "OR (l.outcome = 'EXCLUDED_HOST' AND l.url ~* 'zobodat')";
    List<String> plan = jdbc.execute((java.sql.Connection c) -> {
      try (var s = c.createStatement()) {
        s.execute("SET enable_seqscan = off");
        List<String> out = new java.util.ArrayList<>();
        try (var rs = s.executeQuery("EXPLAIN " + due)) {
          while (rs.next()) out.add(rs.getString(1));
        } finally {
          s.execute("RESET enable_seqscan");
        }
        return out;
      }
    });
    assertThat(String.join("\n", plan)).doesNotContain("Seq Scan").contains("work_pdf_link_untried_idx",
        "work_pdf_link_due_idx");
  }

  @Test
  void busyIsRetryDueAndAnExcludedZobodatCandidateOnlyWhenTheSwitchIsOn() {
    jdbc.update("DELETE FROM work_pdf");
    jdbc.update("DELETE FROM work_pdf_link");
    long busyOld = work("NO_TEXT", null, null);
    long busyNew = work("NO_TEXT", null, null);
    long zobodat = work("NO_TEXT", null, null);
    long otherExcluded = work("NO_TEXT", null, null);
    links.addAll(busyOld, List.of(new PdfCandidate("https://c.example/busy-old.pdf", "OAI", null, false)));
    links.addAll(busyNew, List.of(new PdfCandidate("https://c.example/busy-new.pdf", "OAI", null, false)));
    links.addAll(zobodat, List.of(new PdfCandidate("https://www.zobodat.at/pdf/x.pdf", "OPENALEX", null, false)));
    links.addAll(otherExcluded, List.of(new PdfCandidate("https://notzobodat.at/pdf/y.pdf", "OPENALEX", null, false)));
    links.setOutcome(busyOld, "https://c.example/busy-old.pdf", "BUSY");
    links.setOutcome(busyNew, "https://c.example/busy-new.pdf", "BUSY");
    links.setOutcome(zobodat, "https://www.zobodat.at/pdf/x.pdf", "EXCLUDED_HOST");
    links.setOutcome(otherExcluded, "https://notzobodat.at/pdf/y.pdf", "EXCLUDED_HOST");
    jdbc.update("UPDATE work_pdf_link SET last_try = now() - interval '2 days' WHERE work_id = ?", busyOld);
    Instant retryBefore = Instant.now().minus(Duration.ofDays(1));

    assertThat(links.retryWorks(false, retryBefore, false, "f:", "r:", 100)).extracting(PdfLinkMapper.PendingWork::id)
        .containsExactly(busyOld);
    // the ZOBODAT switch is on: its excluded candidates are due at once, those of other hosts never
    assertThat(links.retryWorks(false, retryBefore, true, "f:", "r:", 100)).extracting(PdfLinkMapper.PendingWork::id)
        .containsExactly(busyOld, zobodat);
  }

  @Test
  void moveAllDropsUrlsTheSurvivorHas() {
    long from = work("NO_TEXT", null, null);
    long to = work("NO_TEXT", null, null);
    links.addAll(from, List.of(new PdfCandidate("https://d.example/same.pdf", "OAI", null, false),
        new PdfCandidate("https://d.example/only.pdf", "OAI", null, false)));
    links.addAll(to, List.of(new PdfCandidate("https://d.example/same.pdf", "FEED", null, false)));
    assertThat(links.moveAll(from, to)).isEqualTo(1);
    assertThat(links.forWork(to)).extracting(WorkPdfLink::url)
        .containsExactlyInAnyOrder("https://d.example/same.pdf", "https://d.example/only.pdf");
    assertThat(links.forWork(from)).extracting(WorkPdfLink::url).containsExactly("https://d.example/same.pdf");
  }

  @Test
  void seedMigrationTurnsPdfBestOaUrlIntoACandidate() throws Exception {
    long upper = work("NO_TEXT", "cc-by", "https://s.example/files/article.PDF");
    long query = work("NO_TEXT", null, "https://s.example/files/a.pdf?download=1#p2");
    long download = work("NO_TEXT", "cc-by-nc", "https://s.example/article/download/pdf/12");
    long pdfDir = work("NO_TEXT", null, "https://s.example/pdf/12/full");
    long landing = work("NO_TEXT", "cc-by", "https://s.example/article/12");
    long pdfInQuery = work("NO_TEXT", "cc-by", "https://s.example/article?file=x.pdf");
    long noUrl = work("NO_TEXT", "cc-by", null);
    String sql = new String(getClass().getResourceAsStream("/db/migration/V20__pdf_route.sql").readAllBytes(),
        StandardCharsets.UTF_8);
    // the seed is the last statement, after its marker; it can run again (the migration ran it before these rows existed)
    String seed = sql.substring(sql.indexOf("INSERT INTO work_pdf_link"));
    jdbc.execute(seed);
    assertThat(links.forWork(upper)).singleElement().satisfies(l -> {
      assertThat(l.url()).isEqualTo("https://s.example/files/article.PDF");
      assertThat(l.origin()).isEqualTo("OPENALEX");
      assertThat(l.licence()).isEqualTo("cc-by");
      assertThat(l.repository()).isFalse();
    });
    assertThat(links.forWork(query)).hasSize(1);
    assertThat(links.forWork(download)).singleElement().extracting(WorkPdfLink::licence).isEqualTo("cc-by-nc");
    assertThat(links.forWork(pdfDir)).hasSize(1);
    for (long w : new long[] {landing, pdfInQuery, noUrl}) assertThat(links.forWork(w)).isEmpty();
    // a second run adds nothing
    jdbc.execute(seed);
    assertThat(links.forWork(upper)).hasSize(1);
  }

  @Test
  void contentRouteAllowsPdf() {
    long w = work("FULLTEXT", null, null);
    jdbc.update("INSERT INTO content (work_id, route, kind, retained) VALUES (?, 'PDF', 'TEI', false)", w);
    assertThatThrownBy(() -> jdbc.update(
        "INSERT INTO content (work_id, route, kind, retained) VALUES (?, 'NOPE', 'TEI', false)", w))
        .isInstanceOf(DataIntegrityViolationException.class);
    jdbc.update("INSERT INTO admin_notice (kind, dedup_key, subject, body) VALUES ('PDF_STORE_FULL', ?, 's', 'b')",
        "pdf-full-" + w);
    assertThatThrownBy(() -> jdbc.update(
        "INSERT INTO admin_notice (kind, dedup_key, subject, body) VALUES ('NOPE', 'k" + w + "', 's', 'b')"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }
}
