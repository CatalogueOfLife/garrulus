package org.catalogueoflife.garrulus.store.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class EuropePmcProbeMapperIT extends AbstractPostgresIT {

  @Autowired EuropePmcProbeMapper probes;
  @Autowired TaskMapper tasks;
  @Autowired JdbcTemplate jdbc;
  TaskQueue queue;

  @BeforeEach
  void reset() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM europepmc_probe");
    queue = new TaskQueue(tasks);
  }

  private long work(String doi, String abstractText) {
    return jdbc.queryForObject("INSERT INTO work (origin, title, doi, abstract) VALUES ('LIVE', 't', ?, ?) RETURNING id",
        Long.class, doi, abstractText);
  }

  @Test
  void roundTripAndFreshness() {
    probes.upsert(new EuropePmcProbeRow("10.1/a", true, "PMC1", "11", true, "<p>x</p>", null));
    EuropePmcProbeRow r = probes.get("10.1/a", Instant.now().minus(Duration.ofDays(1)));
    assertThat(r).isNotNull();
    assertThat(r.found()).isTrue();
    assertThat(r.pmcid()).isEqualTo("PMC1");
    assertThat(r.pmid()).isEqualTo("11");
    assertThat(r.openAccess()).isTrue();
    assertThat(r.abstractHtml()).isEqualTo("<p>x</p>");
    assertThat(r.probedAt()).isNotNull();
    assertThat(probes.get("10.1/a", Instant.now().plus(Duration.ofMinutes(1)))).isNull(); // too old
    probes.upsert(new EuropePmcProbeRow("10.1/a", false, null, null, false, null, null));
    assertThat(probes.get("10.1/a", Instant.now().minus(Duration.ofDays(1))).found()).isFalse();
    assertThat(probes.purgeBefore(Instant.now().plus(Duration.ofMinutes(1)))).isEqualTo(1);
    assertThat(probes.get("10.1/a", Instant.now().minus(Duration.ofDays(1)))).isNull();
  }

  @Test
  void aFeedAbstractIsNoAbstractForTheProbe() {
    String p = "10.9999/" + UUID.randomUUID() + "-";
    long feed = work(p + "1", null);
    jdbc.update("UPDATE work SET abstract_jats = '<jats:p>teaser</jats:p>', abstract_jats_source = 'FEED' WHERE id = ?", feed);
    long oai = work(p + "2", null);
    jdbc.update("UPDATE work SET abstract_jats = '<jats:p>real</jats:p>', abstract_jats_source = 'OAI' WHERE id = ?", oai);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + feed + "}", TaskPriority.LIVE, null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + oai + "}", TaskPriority.LIVE, null);
    var got = probes.upcoming("RESOLVE_CONTENT", Instant.now().plus(Duration.ofMinutes(10)),
        Instant.now().minus(Duration.ofDays(3)), 500, 10);
    assertThat(got).extracting(EuropePmcProbeMapper.Upcoming::workId).containsExactly(feed, oai);
    assertThat(got.get(0).hasAbstract()).isFalse(); // Europe PMC's abstract is kept for it
    assertThat(got.get(1).hasAbstract()).isTrue();
  }

  /** Such works wait in front until their own turn: they must not use up the limit. */
  @Test
  void aDoiThatCannotBeQuotedTakesNoPlace() {
    String p = "10.9999/" + UUID.randomUUID() + "-";
    for (String odd : new String[] {"a\"b", "a b", "a\\b", "a\tb"}) {
      queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + work(p + odd, null) + "}", TaskPriority.LIVE, null);
    }
    long sici = work(p + "(SICI)1096-8644(199812)107:4<417::AID>3.0.CO;2-B", null);
    long plain = work(p + "s", null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + sici + "}", TaskPriority.LIVE, null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + plain + "}", TaskPriority.LIVE, null);
    assertThat(probes.upcoming("RESOLVE_CONTENT", Instant.now().plus(Duration.ofMinutes(10)),
        Instant.now().minus(Duration.ofDays(3)), 500, 2))
        .extracting(EuropePmcProbeMapper.Upcoming::workId).containsExactly(sici, plain);
  }

  @Test
  void upcomingInClaimOrderWithoutFreshAnswers() {
    String p = "10.9999/" + UUID.randomUUID() + "-";
    long w1 = work(p + "1", null);
    long w2 = work(p + "2", "an abstract");
    long w3 = work(p + "3", null);
    long w4 = work(null, null);
    long w5 = work(p + "5", null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + w2 + "}", TaskPriority.BACKFILL, null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + w1 + "}", TaskPriority.LIVE, null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + w3 + "}", TaskPriority.LIVE, null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + w4 + "}", TaskPriority.LIVE, null);
    queue.enqueue("RESOLVE_CONTENT", "{\"workId\":" + w5 + "}", TaskPriority.LIVE, null,
        Instant.now().plus(Duration.ofHours(1))); // not due within the horizon
    queue.enqueue("FIND_NAMES", "{\"workId\":" + w1 + "}", TaskPriority.LIVE, null);
    probes.upsert(new EuropePmcProbeRow((p + "3").toLowerCase(), false, null, null, false, null, null));

    Instant since = Instant.now().minus(Duration.ofDays(3));
    var got = probes.upcoming("RESOLVE_CONTENT", Instant.now().plus(Duration.ofMinutes(10)), since, 500, 10);

    assertThat(got).extracting(EuropePmcProbeMapper.Upcoming::workId).containsExactly(w1, w2);
    assertThat(got.get(0).hasAbstract()).isFalse();
    assertThat(got.get(1).hasAbstract()).isTrue();
    assertThat(got.get(0).doi()).isEqualTo(p + "1");
    assertThat(probes.upcoming("RESOLVE_CONTENT", Instant.now().plus(Duration.ofMinutes(10)), null, 500, 10))
        .extracting(EuropePmcProbeMapper.Upcoming::workId).containsExactly(w1, w3, w2); // answered or not
    assertThat(probes.upcoming("RESOLVE_CONTENT", Instant.now().plus(Duration.ofMinutes(10)), since, 500, 1))
        .hasSize(1);
  }
}
