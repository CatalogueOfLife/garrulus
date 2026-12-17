package org.catalogueoflife.garrulus.indexer.licence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LicenceReinterpretHandlerIT extends AbstractPostgresIT {

  private static final String URL = "https://reint.elpub.ru/jour/about/editorialPolicies#openAccessPolicy";
  private static final String KEY = "reint.elpub.ru/jour/about/editorialpolicies";
  private static final String NEW_URL = "https://reint2.elpub.ru/jour/about/editorialPolicies#openAccessPolicy";
  private static final String NEW_KEY = "reint2.elpub.ru/jour/about/editorialpolicies";

  @Autowired LicenceReinterpretHandler handler;
  @Autowired LicencePages pages;
  @Autowired JdbcTemplate jdbc;
  @Autowired TaskQueue queue;
  @Autowired org.catalogueoflife.garrulus.store.licence.LicenceValueMapper values;
  @Autowired org.catalogueoflife.garrulus.store.licence.WorkLicenceMapper workLicences;

  private long a;
  private long b;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work_licence");
    jdbc.update("DELETE FROM work");
    jdbc.update("DELETE FROM licence_value");
    jdbc.update("DELETE FROM licence_page WHERE page_key IN (?, ?)", KEY, NEW_KEY);
    page(KEY, "boai");
    pages.reload();
    a = work("10.5555/reint1");
    b = work("10.5555/reint2");
    int v = value(URL, "boai", KEY, true);
    int cc = value("cc-by", "cc-by", null, true);
    for (long w : new long[] {a, b}) {
      jdbc.update("INSERT INTO work_licence (work_id, layer, ord, value_id) VALUES (?, 'CROSSREF', 0, ?)", w, v);
      jdbc.update("INSERT INTO work_licence (work_id, layer, ord, value_id) VALUES (?, 'OPENALEX', 0, ?)", w, cc);
    }
  }

  @AfterEach
  void tearDown() {
    jdbc.update("DELETE FROM licence_page WHERE page_key IN (?, ?)", KEY, NEW_KEY);
    pages.reload();
    LicencePolicy.setPages(Map.of());
  }

  private void page(String key, String code) {
    jdbc.update("INSERT INTO licence_page (page_key, code, read_url, policy_text) VALUES (?, ?, ?, 'policy')", key,
        code, "https://" + key);
  }

  private long work(String doi) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, origin, state, license, access_layer) "
        + "VALUES (?, 'T', 'LIVE', 'INDEXED', 'cc-by', 'OPENALEX') RETURNING id", Long.class, doi);
  }

  private int value(String value, String code, String pageKey, boolean interpreted) {
    return jdbc.queryForObject("INSERT INTO licence_value (value, code, page_key, interpreted_at) VALUES (?, ?, ?, ?) "
        + "RETURNING id", Integer.class, value, code, pageKey, interpreted ? java.sql.Timestamp.from(Instant.now()) : null);
  }

  private void run(String payload) throws Exception {
    handler.handle(new Task(1, LicenceReinterpretHandler.TYPE, payload, TaskPriority.REPROCESS, null, 1,
        Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MICROS), null, null, null, "k", null));
  }

  private List<String> applies() {
    return jdbc.queryForList("SELECT payload::text FROM task WHERE type = 'LICENCE_APPLY' AND state = 'QUEUED'",
        String.class);
  }

  private String code(String value) {
    return jdbc.queryForObject("SELECT code FROM licence_value WHERE value = ?", String.class, value);
  }

  @Test
  void valuesThatReadTheSameApplyNothing() throws Exception {
    int fresh = value("https://creativecommons.org/licenses/by-sa/4.0/", null, null, false);
    run("{}");
    assertThat(applies()).isEmpty();
    // a value never read before gets its code; the harvest that stored it read it already
    assertThat(jdbc.queryForObject("SELECT code FROM licence_value WHERE id = ?", String.class, fresh))
        .isEqualTo("cc-by-sa");
  }

  @Test
  void aSuspendedPageWithholdsItsWorks() throws Exception {
    jdbc.update("UPDATE licence_page SET state = 'SUSPENDED' WHERE page_key = ?", KEY);
    run("{\"page\":\"" + KEY + "\"}");
    assertThat(code(URL)).isNull();
    assertThat(applies()).singleElement().satisfies(p -> assertThat(p)
        .contains("\"withhold\": true").contains(String.valueOf(a)).contains(String.valueOf(b))
        .contains("\"from\": \"boai\""));
  }

  @Test
  void removingASuspendedPageReleasesItsWithheldWorks() throws Exception {
    // suspended earlier: the value already reads null
    jdbc.update("UPDATE licence_value SET code = NULL WHERE value = ?", URL);
    jdbc.update("DELETE FROM licence_page WHERE page_key = ?", KEY);
    run("{\"page\":\"" + KEY + "\"}");
    assertThat(applies()).singleElement().satisfies(p -> assertThat(p).contains("\"withhold\": false")
        .contains(String.valueOf(a)).contains(String.valueOf(b)));
    // the start's run over all values does not release again
    jdbc.update("DELETE FROM task");
    run("{}");
    assertThat(applies()).isEmpty();
  }

  @Test
  void aFailedEnqueueLeavesTheCodeToBeReadAgain() throws Exception {
    jdbc.update("UPDATE licence_page SET code = 'cc-by' WHERE page_key = ?", KEY);
    TaskQueue failing = org.mockito.Mockito.spy(queue);
    org.mockito.Mockito.doThrow(new IllegalStateException("db gone")).when(failing).enqueue(
        org.mockito.ArgumentMatchers.eq(LicenceApplyHandler.TYPE), org.mockito.ArgumentMatchers.anyString(),
        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
    var broken = new LicenceReinterpretHandler(pages, values, workLicences, failing, java.time.Clock.systemUTC());
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> broken.handle(new Task(1, LicenceReinterpretHandler.TYPE,
        "{\"page\":\"" + KEY + "\"}", TaskPriority.REPROCESS, null, 1, Instant.now(), null, null, null, "k", null)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(code(URL)).isEqualTo("boai");
    run("{\"page\":\"" + KEY + "\"}");
    assertThat(applies()).hasSize(1);
  }

  @Test
  void aRecodedPageAppliesWithoutWithholding() throws Exception {
    jdbc.update("UPDATE licence_page SET code = 'cc-by' WHERE page_key = ?", KEY);
    run("{\"page\":\"" + KEY + "\"}");
    assertThat(code(URL)).isEqualTo("cc-by");
    assertThat(applies()).singleElement().satisfies(p -> assertThat(p).contains("\"withhold\": false"));
  }

  @Test
  void aNewPageClaimsItsValues() throws Exception {
    int v = value(NEW_URL, null, null, true);
    jdbc.update("INSERT INTO work_licence (work_id, layer, ord, value_id) VALUES (?, 'OAI', 0, ?)", a, v);
    page(NEW_KEY, "boai");
    run("{\"page\":\"" + NEW_KEY + "\"}");
    assertThat(jdbc.queryForObject("SELECT page_key FROM licence_value WHERE id = ?", String.class, v))
        .isEqualTo(NEW_KEY);
    assertThat(code(NEW_URL)).isEqualTo("boai");
    assertThat(applies()).singleElement().satisfies(p -> assertThat(p).contains(String.valueOf(a)));
  }
}
