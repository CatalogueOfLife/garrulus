package org.catalogueoflife.garrulus.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.TreeMap;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/** V29 moves the queued history from code 2 (now BACKGROUND) to 3 (BACKFILL) on an existing database. */
class BackgroundPriorityMigrationIT extends AbstractPostgresIT {

  private static String url(String db) {
    return POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
  }

  private static Connection connect(String db) throws SQLException {
    return DriverManager.getConnection(url(db), POSTGRES.getUsername(), POSTGRES.getPassword());
  }

  private static Flyway flyway(String target) {
    return Flyway.configure().dataSource(url("v29"), POSTGRES.getUsername(), POSTGRES.getPassword())
        .locations("classpath:db/migration").target(target).load();
  }

  @Test
  void historyMovesToTheLowestPriority() throws Exception {
    try (Connection c = connect(POSTGRES.getDatabaseName()); Statement st = c.createStatement()) {
      st.execute("CREATE DATABASE v29");
    }
    flyway("28").migrate();
    try (Connection c = connect("v29"); Statement st = c.createStatement()) {
      st.execute("INSERT INTO work (id, origin, title) VALUES (1, 'BACKFILL', 'old'), (2, 'LIVE', 'new')");
      st.execute("INSERT INTO task (type, payload, priority, state, dedup_key) VALUES "
          + "('BACKFILL_FILE', '{\"runId\":1,\"idx\":0}', 2, 'QUEUED', 'file'), "
          + "('HARVEST_OAI', '{\"mode\":\"BACKFILL\",\"routeId\":1}', 2, 'RUNNING', 'oai-backfill'), "
          + "('RESOLVE_CONTENT', '{\"workId\":1}', 2, 'QUEUED', 'snapshot-work'), "
          + "('RESOLVE_CONTENT', '{\"workId\":2}', 2, 'QUEUED', 'onboarded-work'), "
          + "('ONBOARD_SOURCE', '{\"sourceId\":1}', 2, 'QUEUED', 'onboard'), "
          + "('SAMPLE_FOLLOWED', '{\"tier\":\"FOLLOWED\"}', 2, 'QUEUED', 'sample'), "
          + "('HARVEST_OAI', '{\"mode\":\"LIVE\",\"routeId\":2}', 2, 'QUEUED', 'oai-live'), "
          + "('HARVEST_OAI', '{\"mode\":\"BACKFILL\",\"routeId\":3}', 0, 'QUEUED', 'oai-backfill-live-priority'), "
          + "('BACKFILL_FILE', '{\"runId\":1,\"idx\":1}', 2, 'DONE', 'file-done')");
    }

    flyway("29").migrate();

    try (Connection c = connect("v29"); Statement st = c.createStatement()) {
      var rs = st.executeQuery("SELECT dedup_key, priority FROM task");
      var seen = new TreeMap<String, Integer>();
      while (rs.next()) seen.put(rs.getString(1), rs.getInt(2));
      assertThat(seen).containsEntry("file", 3).containsEntry("oai-backfill", 3).containsEntry("snapshot-work", 3)
          .containsEntry("onboarded-work", 2).containsEntry("onboard", 2).containsEntry("sample", 2)
          .containsEntry("oai-live", 2).containsEntry("oai-backfill-live-priority", 0).containsEntry("file-done", 2);
    }
  }
}
