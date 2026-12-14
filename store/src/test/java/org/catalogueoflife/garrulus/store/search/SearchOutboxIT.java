package org.catalogueoflife.garrulus.store.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.store.AbstractPostgresIT;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The triggers that fill search_outbox: every change to what a listed work's search document shows queues the work. */
class SearchOutboxIT extends AbstractPostgresIT {

  private static final AtomicInteger SEQ = new AtomicInteger();

  @Autowired JdbcTemplate jdbc;

  /** Each test looks only at the rows after this: the ITs share one database. */
  private long start() {
    return jdbc.queryForObject("SELECT coalesce(max(seq), 0) FROM search_outbox", Long.class);
  }

  private List<Long> after(long seq) {
    return jdbc.queryForList("SELECT work_id FROM search_outbox WHERE seq > ? ORDER BY seq", Long.class, seq);
  }

  private long work(String state) {
    return jdbc.queryForObject(
        "INSERT INTO work (doi, title, state, origin) VALUES (?, 't', ?, 'LIVE') RETURNING id", Long.class,
        "10.9/o" + SEQ.incrementAndGet(), state);
  }

  /** A listed work; the outbox row of its insert is there, tests take their start after it. */
  private long listed() {
    return work("INDEXED");
  }

  private long nameString() {
    return jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, 'SCIENTIFIC') RETURNING id",
        Long.class, "Name " + SEQ.incrementAndGet());
  }

  private void workName(long work, long ns) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
        + "VALUES (?, ?, 1, 1, false, false, false, false, 's', 'NONE', 0.5, false)", work, ns);
  }

  private void mention(long work, long ns, int n) {
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, snippet) VALUES (?, ?, 'b', 'ABSTRACT', ?, ?, 'v', 1, 's')", work, ns, n, n + 1);
  }

  private void identifier(long work, int n) {
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value) VALUES (?, 'ZENODO', ?)", work,
        "v" + SEQ.incrementAndGet() + "-" + n);
  }

  @Test
  void insertingAListedWorkQueuesIt() {
    long s = start();
    assertThat(after(s)).isEmpty();
    long id = listed();
    assertThat(after(s)).containsExactly(id);
    long s2 = start();
    long notified = work("NOTIFIED");
    assertThat(after(s2)).containsExactly(notified);
  }

  @Test
  void insertingAnUnlistedWorkQueuesNothing() {
    long s = start();
    work("DISCOVERED");
    work("MATCHED");
    assertThat(after(s)).isEmpty();
  }

  @Test
  void listingAWorkQueuesIt() {
    long id = work("MATCHED");
    long s = start();
    jdbc.update("UPDATE work SET state = 'INDEXED' WHERE id = ?", id);
    assertThat(after(s)).containsExactly(id);
  }

  @Test
  void unlistingAWorkQueuesIt() {
    long id = listed();
    long s = start();
    jdbc.update("UPDATE work SET state = 'MATCHED' WHERE id = ?", id);
    assertThat(after(s)).containsExactly(id);
  }

  @Test
  void listedToNotifiedQueuesNothing() {
    long id = listed();
    long s = start();
    jdbc.update("UPDATE work SET state = 'NOTIFIED' WHERE id = ?", id);
    assertThat(after(s)).isEmpty();
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
      "source_id | (SELECT min(id) FROM source)",
      "title | 'other'",
      "title_en | 'English'",
      "abstract | 'an abstract'",
      "abstract_jats | '<jats:p>abstract</jats:p>'",
      "publication_date | '2020-01-02'::date",
      "year | 2020::smallint",
      "first_seen_at | now() - interval '1 day'",
      "first_indexed_at | now()",
      "codes | '{ZOOLOGICAL}'::text[]",
      "taxgroups | '{Insecta}'::text[]",
      "has_acts | true",
      "has_names | true",
      "language | 'de'"})
  void docColumnChangeQueuesIt(String column, String value) {
    jdbc.update("INSERT INTO source (title, origin) SELECT 'J', 'MANUAL' WHERE NOT EXISTS (SELECT 1 FROM source)");
    long id = listed();
    long s = start();
    jdbc.update("UPDATE work SET " + column + " = " + value + " WHERE id = ?", id);
    assertThat(after(s)).as(column).containsExactly(id);
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
      "modified | now() + interval '1 hour'",
      "text_level | 'FULLTEXT'",
      "volume | '12'"})
  void otherColumnChangeQueuesNothing(String column, String value) {
    long id = listed();
    long s = start();
    jdbc.update("UPDATE work SET " + column + " = " + value + " WHERE id = ?", id);
    assertThat(after(s)).as(column).isEmpty();
  }

  @Test
  void changingAnUnlistedWorkQueuesNothing() {
    long id = work("MATCHED");
    long s = start();
    jdbc.update("UPDATE work SET title = 'changed', has_names = true WHERE id = ?", id);
    assertThat(after(s)).isEmpty();
  }

  @Test
  void deletingAListedWorkQueuesIt() {
    long id = listed();
    long unlisted = work("MATCHED");
    long s = start();
    jdbc.update("DELETE FROM work WHERE id IN (?, ?)", id, unlisted);
    assertThat(after(s)).containsExactly(id);
  }

  /**
   * One INSERT of 50 rows over 2 listed works and 1 unlisted one, one UPDATE and one DELETE of all of them: each
   * statement queues each listed work exactly once (a statement trigger, not a row one).
   */
  @ParameterizedTest
  @ValueSource(strings = {"work_name", "mention", "work_identifier"})
  void statementQueuesEachListedWorkOnce(String table) {
    long a = listed(), b = listed(), c = work("MATCHED");
    Long[] works = new Long[50], names = new Long[50];
    for (int i = 0; i < 50; i++) {
      works[i] = i % 3 == 0 ? a : i % 3 == 1 ? b : c;
      names[i] = nameString();
    }
    String insert = switch (table) {
      case "work_name" -> "INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, "
          + "in_abstract, in_heading, only_reference, best_snippet, placement_method, salience, main_subject) "
          + "SELECT w, ns, 1, 1, false, false, false, false, 's', 'NONE', 0.5, false "
          + "FROM unnest(?::bigint[], ?::bigint[]) AS t(w, ns)";
      case "mention" -> "INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, "
          + "verbatim, confidence, snippet) SELECT w, ns, 'b', 'ABSTRACT', 1, 2, 'v', 1, 's' "
          + "FROM unnest(?::bigint[], ?::bigint[]) AS t(w, ns)";
      default -> "INSERT INTO work_identifier (work_id, scheme, value) SELECT w, 'ZENODO', ns::text "
          + "FROM unnest(?::bigint[], ?::bigint[]) AS t(w, ns)";
    };
    String update = switch (table) {
      case "work_name" -> "UPDATE work_name SET mention_count = 2 WHERE work_id IN (?, ?, ?)";
      case "mention" -> "UPDATE mention SET snippet = 'x' WHERE work_id IN (?, ?, ?)";
      default -> "UPDATE work_identifier SET first_layer = 'X' WHERE work_id IN (?, ?, ?)";
    };
    long s = start();
    assertThat(jdbc.update(insert, works, names)).isEqualTo(50);
    assertThat(after(s)).as("insert").containsExactlyInAnyOrder(a, b);
    s = start();
    assertThat(jdbc.update(update, a, b, c)).isEqualTo(50);
    assertThat(after(s)).as("update").containsExactlyInAnyOrder(a, b);
    s = start();
    assertThat(jdbc.update("DELETE FROM " + table + " WHERE work_id IN (?, ?, ?)", a, b, c)).isEqualTo(50);
    assertThat(after(s)).as("delete").containsExactlyInAnyOrder(a, b);
  }

  @Test
  void movingARowToAnotherWorkQueuesBoth() {
    long a = listed(), b = listed();
    identifier(a, 1);
    long s = start();
    jdbc.update("UPDATE work_identifier SET work_id = ? WHERE work_id = ?", b, a);
    assertThat(after(s)).containsExactlyInAnyOrder(a, b);
  }

  @Test
  void aStatementQueuesNothingForUnlistedWorks() {
    long c = work("MATCHED");
    long s = start();
    workName(c, nameString());
    mention(c, nameString(), 1);
    identifier(c, 1);
    assertThat(after(s)).isEmpty();
  }
}
