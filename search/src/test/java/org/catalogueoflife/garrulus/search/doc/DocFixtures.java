package org.catalogueoflife.garrulus.search.doc;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.JdbcTemplate;

/** Rows of the work tables for the document tests. */
final class DocFixtures {

  private static final AtomicInteger SEQ = new AtomicInteger();

  private DocFixtures() {
  }

  static long work(JdbcTemplate jdbc, String state, String title, String titleEn, String abstractJats,
      String abstractText) {
    return jdbc.queryForObject("INSERT INTO work (doi, title, title_en, abstract_jats, abstract, state, origin, "
        + "publication_date, year, first_seen_at, codes, taxgroups) VALUES (?, ?, ?, ?, ?, ?, 'LIVE', "
        + "'2031-03-04', 2031, '2026-12-01 10:00:00+00', '{ICZN}', '{Insecta}') RETURNING id", Long.class,
        "10.9/d" + SEQ.incrementAndGet(), title, titleEn, abstractJats, abstractText, state);
  }

  static long nameString(JdbcTemplate jdbc, String kind) {
    return jdbc.queryForObject("INSERT INTO name_string (name, kind) VALUES (?, ?) RETURNING id", Long.class,
        "Name " + SEQ.incrementAndGet(), kind);
  }

  static void workName(JdbcTemplate jdbc, long work, long name, int bodyCount, boolean inTitle, boolean inAbstract,
      boolean inHeading, boolean onlyReference, boolean main, String actTypes) {
    jdbc.update("INSERT INTO work_name (work_id, name_string_id, mention_count, body_count, in_title, in_abstract, "
        + "in_heading, only_reference, act_types, best_snippet, placement_method, taxon_path, taxgroup, salience, "
        + "main_subject) VALUES (?, ?, 1, ?, ?, ?, ?, ?, ?::text[], 's', 'NONE', '{t1,t2}', 'Insecta', 0.5, ?)",
        work, name, bodyCount, inTitle, inAbstract, inHeading, onlyReference, actTypes, main);
  }

  static void mention(JdbcTemplate jdbc, long work, long name, String actType) {
    mention(jdbc, work, name, actType, "TITLE");
  }

  static void mention(JdbcTemplate jdbc, long work, long name, String actType, String blockType) {
    jdbc.update("INSERT INTO mention (work_id, name_string_id, block_id, block_type, start_cp, end_cp, verbatim, "
        + "confidence, snippet, act_type) VALUES (?, ?, 'b', ?, 0, 1, 'v', 1, 's', ?)", work, name, blockType, actType);
  }

  static void identifier(JdbcTemplate jdbc, long work, String scheme, String value) {
    jdbc.update("INSERT INTO work_identifier (work_id, scheme, value) VALUES (?, ?, ?)", work, scheme, value);
  }
}
