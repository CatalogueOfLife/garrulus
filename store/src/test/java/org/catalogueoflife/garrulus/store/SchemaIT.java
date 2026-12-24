package org.catalogueoflife.garrulus.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class SchemaIT extends AbstractPostgresIT {

  @Autowired JdbcTemplate jdbc;

  @Test
  void v9MarksTitleOnlyWorks() throws Exception {
    // V9 can run again: on rows written as before, a work without an abstract becomes TITLE_ONLY, the others stay
    String insert = "INSERT INTO work (origin, title, abstract, abstract_jats, text_level, names_text_level)"
        + " VALUES ('LIVE', 'A title', ?, ?, ?, ?) RETURNING id";
    long title = jdbc.queryForObject(insert, Long.class, null, " ", "ABSTRACT_ONLY", "ABSTRACT_ONLY");
    long plain = jdbc.queryForObject(insert, Long.class, "An abstract.", null, "ABSTRACT_ONLY", "ABSTRACT_ONLY");
    long jats = jdbc.queryForObject(insert, Long.class, null, "<jats:p>An abstract.</jats:p>", "ABSTRACT_ONLY", null);
    long full = jdbc.queryForObject(insert, Long.class, null, null, "FULLTEXT", "ABSTRACT_ONLY");
    String sql = new String(getClass().getResourceAsStream("/db/migration/V9__title_only_text_level.sql").readAllBytes(),
        java.nio.charset.StandardCharsets.UTF_8);
    jdbc.execute(sql);
    String levels = "SELECT text_level || '/' || COALESCE(names_text_level, '-') FROM work WHERE id = ?";
    assertThat(jdbc.queryForObject(levels, String.class, title)).isEqualTo("TITLE_ONLY/TITLE_ONLY");
    assertThat(jdbc.queryForObject(levels, String.class, plain)).isEqualTo("ABSTRACT_ONLY/ABSTRACT_ONLY");
    assertThat(jdbc.queryForObject(levels, String.class, jats)).isEqualTo("ABSTRACT_ONLY/-");
    // a full text arrived after a title-only index: the live index is still the title's
    assertThat(jdbc.queryForObject(levels, String.class, full)).isEqualTo("FULLTEXT/TITLE_ONLY");
    assertThatThrownBy(() -> jdbc.update("UPDATE work SET text_level = 'TITLE' WHERE id = ?", title))
        .isInstanceOf(DataIntegrityViolationException.class);
    jdbc.update("DELETE FROM work WHERE id IN (?, ?, ?, ?)", title, plain, jats, full);
  }

  @Test
  void v2CountsBodyTextOnly() throws Exception {
    // V2 is an idempotent UPDATE: run it again on rows written with the old count (every mention outside references)
    long full = jdbc.queryForObject("INSERT INTO work (origin, text_level) VALUES ('LIVE', 'FULLTEXT') RETURNING id", Long.class);
    long abs = jdbc.queryForObject("INSERT INTO work (origin, text_level) VALUES ('LIVE', 'ABSTRACT_ONLY') RETURNING id", Long.class);
    long a = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('V2 alpha', 'SCIENTIFIC') RETURNING id", Long.class);
    long b = jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES ('V2 beta', 'SCIENTIFIC') RETURNING id", Long.class);
    String mention = "INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, confidence, snippet)"
        + " VALUES (?, ?, 'b', ?, 0, 1, 'x', 0.9, 's')";
    for (String t : new String[] {"TITLE", "ABSTRACT", "HEADING", "REFERENCE"}) jdbc.update(mention, full, a, t);
    for (String t : new String[] {"PARAGRAPH", "CAPTION", "ABSTRACT"}) jdbc.update(mention, full, b, t);
    jdbc.update(mention, abs, a, "PARAGRAPH"); // an abstract-only work's abstract may come as paragraphs
    String row = "INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract,"
        + " in_heading, only_reference, best_snippet, placement_method, salience, main_subject)"
        + " VALUES (?, ?, 1, ?, false, false, false, false, 's', 'NONE', 0.1, false)";
    jdbc.update(row, full, a, 3);
    jdbc.update(row, full, b, 3);
    jdbc.update(row, abs, a, 1);
    String sql = new String(getClass().getResourceAsStream("/db/migration/V2__body_count_body_text_only.sql").readAllBytes(),
        java.nio.charset.StandardCharsets.UTF_8);
    jdbc.execute(sql);
    String count = "SELECT body_count FROM work_name WHERE work_id = ? AND name_string_id = ?";
    assertThat(jdbc.queryForObject(count, Integer.class, full, a)).isZero();
    assertThat(jdbc.queryForObject(count, Integer.class, full, b)).isEqualTo(2);
    assertThat(jdbc.queryForObject(count, Integer.class, abs, a)).isZero();
    jdbc.update("DELETE FROM work WHERE id IN (?, ?)", full, abs);
    jdbc.update("DELETE FROM name_string WHERE id IN (?, ?)", a, b);
  }

  @Test
  void v3DropsALicenceTakenFromAPlaziOrZenodoCopy() throws Exception {
    String insert = "INSERT INTO work (origin, doi, license, best_oa_url) VALUES ('LIVE', ?, ?, ?) RETURNING id";
    long plazi = jdbc.queryForObject(insert, Long.class, "10.11646/zootaxa.v3", "public-domain",
        "http://treatment.plazi.org/id/03A2");
    long zenodoWork = jdbc.queryForObject(insert, Long.class, "10.5281/zenodo.123", "cc0", "https://zenodo.org/records/123");
    long own = jdbc.queryForObject(insert, Long.class, "10.3897/zookeys.v3", "cc-by", "https://zookeys.pensoft.net/x.pdf");
    jdbc.update("INSERT INTO content (work_id, route, kind, license, retained) VALUES (?, 'OPENALEX_TEI', 'TEI', "
        + "'public-domain', true)", plazi);
    String sql = new String(getClass().getResourceAsStream("/db/migration/V3__licence_not_from_another_version.sql")
        .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    jdbc.execute(sql);
    String licence = "SELECT license FROM work WHERE id = ?";
    assertThat(jdbc.queryForObject(licence, String.class, plazi)).isNull();
    assertThat(jdbc.queryForObject("SELECT retained FROM content WHERE work_id = ?", Boolean.class, plazi)).isFalse();
    assertThat(jdbc.queryForObject(licence, String.class, zenodoWork)).isEqualTo("cc0"); // its own record on Zenodo
    assertThat(jdbc.queryForObject(licence, String.class, own)).isEqualTo("cc-by");
    jdbc.update("DELETE FROM work WHERE id IN (?, ?, ?)", plazi, zenodoWork, own);
  }

  @Test
  void v7DeletesPlaceholderWorks() throws Exception {
    String insert = "INSERT INTO work (origin, doi, title, state) VALUES ('LIVE', ?, ?, 'INDEXED') RETURNING id";
    long numbered = jdbc.queryForObject(insert, Long.class, "10.22175/mmb.26137", "Title Pending 26137");
    long bare = jdbc.queryForObject(insert, Long.class, "10.4148/kaesrr.21922", "Title Pending");
    long real = jdbc.queryForObject(insert, Long.class, "10.3897/zookeys.v7", "Title pending approval: a new Carabus");
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value, first_layer) VALUES (?, 'DOI', '10.22175/mmb.26137', "
        + "'CROSSREF')", numbered);
    jdbc.update("INSERT INTO work_sighting (work_id, layer) VALUES (?, 'CROSSREF')", numbered);
    String sql = new String(getClass().getResourceAsStream("/db/migration/V7__placeholder_works.sql").readAllBytes(),
        java.nio.charset.StandardCharsets.UTF_8);
    jdbc.execute(sql);
    String exists = "SELECT count(*) FROM work WHERE id = ?";
    assertThat(jdbc.queryForObject(exists, Long.class, numbered)).isZero();
    assertThat(jdbc.queryForObject(exists, Long.class, bare)).isZero();
    assertThat(jdbc.queryForObject(exists, Long.class, real)).isOne();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM work_identifier WHERE value = '10.22175/mmb.26137'", Long.class))
        .isZero();
    jdbc.update("DELETE FROM work WHERE id = ?", real);
  }

  @Test
  void workMayHaveNeitherOpenAlexIdNorDoi() {
    // identity lives in work_identifier, so a work known by other identifiers only is valid
    long id = jdbc.queryForObject("INSERT INTO work (origin) VALUES ('LIVE') RETURNING id", Long.class);
    jdbc.update("DELETE FROM work WHERE id = ?", id);
  }

  @Test
  void abstractSourceAcceptsNewLayers() {
    assertThatThrownBy(() -> jdbc.update("INSERT INTO work (origin, abstract_source) VALUES ('LIVE', 'NOPE')"))
        .isInstanceOf(DataIntegrityViolationException.class);
    for (String s : new String[] {"EUROPEPMC", "OAI", "MAGTECH"}) {
      long id = jdbc.queryForObject(
          "INSERT INTO work (origin, abstract_source) VALUES ('LIVE', ?) RETURNING id", Long.class, s);
      jdbc.update("DELETE FROM work WHERE id = ?", id);
    }
  }

  @Test
  void workWithDoiOnlyIsAccepted() {
    jdbc.update("INSERT INTO work (doi, origin) VALUES ('10.1/schema-it', 'LIVE')");
    assertThat(jdbc.queryForObject("SELECT state FROM work WHERE doi='10.1/schema-it'", String.class))
        .isEqualTo("DISCOVERED");
  }

  @Test
  void v40BuildsItsIndexes() {
    assertThat(jdbc.queryForList("SELECT i.indexrelid::regclass::text FROM pg_index i WHERE i.indisvalid "
        + "AND i.indexrelid::regclass::text IN ('work_sighting_source_idx', 'harvest_run_adapter_window_idx', "
        + "'harvest_run_started_idx', 'task_error_idx', 'work_state_text_level_idx', 'work_state_idx')", String.class))
        .containsExactlyInAnyOrder("work_sighting_source_idx", "harvest_run_adapter_window_idx",
            "harvest_run_started_idx", "task_error_idx", "work_state_text_level_idx");
  }

  @Test
  void m4TablesExist() {
    for (String t : new String[] {"app_user", "subscription", "hit", "digest", "email_token", "spring_session",
        "spring_session_attributes", "one_time_tokens"}) {
      assertThat(jdbc.queryForObject("SELECT to_regclass('public." + t + "') IS NOT NULL", Boolean.class)).as(t)
          .isTrue();
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = 'work' "
        + "AND column_name = 'first_indexed_at'", Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT character_maximum_length FROM information_schema.columns "
        + "WHERE table_name = 'one_time_tokens' AND column_name = 'username'", Integer.class)).isEqualTo(320);
  }

  @Test
  void v37IndexesMentionContexts() throws Exception {
    // the foreign keys' ON DELETE SET NULL looks the mentions up by context_id: without these indexes every deleted
    // classification context scanned the whole mention table
    String valid = "SELECT count(*) FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid"
        + " WHERE c.relname = ? AND i.indisvalid AND pg_get_indexdef(i.indexrelid) LIKE ?";
    assertThat(jdbc.queryForObject(valid, Integer.class, "mention_context_idx", "%ON public.mention USING btree (context_id)%"))
        .isEqualTo(1);
    assertThat(jdbc.queryForObject(valid, Integer.class, "mention_pending_context_idx",
        "%ON public.mention_pending USING btree (context_id)%")).isEqualTo(1);
    // V37 runs again without error (the indexes may have been built by hand before the deploy)
    String sql = new String(getClass().getResourceAsStream("/db/migration/V37__mention_context_index.sql").readAllBytes(),
        java.nio.charset.StandardCharsets.UTF_8);
    for (String statement : sql.replaceAll("(?m)^--.*$", "").split(";")) {
      if (!statement.isBlank()) jdbc.execute(statement);
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname LIKE 'mention%context_idx'",
        Integer.class)).isEqualTo(2);
  }

  @Test
  void digestSettingsAreChecked() {
    assertThatThrownBy(() -> jdbc.update("INSERT INTO app_user (digest_frequency) VALUES ('HOURLY')"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("INSERT INTO app_user (digest_hour) VALUES (24)"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("INSERT INTO app_user (digest_weekday) VALUES (8)"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void v43AndV44IndexNamePrefixesAndNewestHits() {
    String valid = "SELECT count(*) FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid"
        + " WHERE c.relname = ? AND i.indisvalid AND pg_get_indexdef(i.indexrelid) LIKE ?";
    assertThat(jdbc.queryForObject(valid, Integer.class, "name_string_lower_idx",
        "%ON public.name_string USING btree (lower(name) COLLATE \"C\")")).isEqualTo(1);
    assertThat(jdbc.queryForObject(valid, Integer.class, "hit_subscription_created_idx",
        "%ON public.hit USING btree (subscription_id, created DESC, id DESC)")).isEqualTo(1);
  }
}
