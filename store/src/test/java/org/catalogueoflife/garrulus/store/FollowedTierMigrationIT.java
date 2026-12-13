package org.catalogueoflife.garrulus.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/** V26 rewrites CORE and BROAD to FOLLOWED on an existing database (the migration of the other ITs runs on an empty one). */
class FollowedTierMigrationIT extends AbstractPostgresIT {

  private static String url(String db) {
    return POSTGRES.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
  }

  private static Connection connect(String db) throws SQLException {
    return DriverManager.getConnection(url(db), POSTGRES.getUsername(), POSTGRES.getPassword());
  }

  private static Flyway flyway(String target) {
    return Flyway.configure().dataSource(url("v26"), POSTGRES.getUsername(), POSTGRES.getPassword())
        .locations("classpath:db/migration").target(target).load();
  }

  @Test
  void coreAndBroadBecomeFollowedAndTheTierFilterGoes() throws Exception {
    try (Connection c = connect(POSTGRES.getDatabaseName()); Statement st = c.createStatement()) {
      st.execute("CREATE DATABASE v26");
    }
    flyway("25").migrate();
    try (Connection c = connect("v26"); Statement st = c.createStatement()) {
      st.execute("INSERT INTO source (title, origin, tier) VALUES ('Core', 'MANUAL', 'CORE'), ('Broad', 'MANUAL', 'BROAD'), "
          + "('Cand', 'MANUAL', 'CANDIDATE'), ('Excl', 'MANUAL', 'EXCLUDED')");
      st.execute("INSERT INTO app_user (email) VALUES ('mig@example.org')");
      st.execute("INSERT INTO source_registration (user_id, kind, input, tier_at_identification) "
          + "SELECT id, 'URL', 'a', 'BROAD' FROM app_user");
      st.execute("INSERT INTO source_registration (user_id, kind, input, tier_at_identification) "
          + "SELECT id, 'URL', 'b', 'CANDIDATE' FROM app_user");
      st.execute("INSERT INTO subscription (user_id, type, target, filters) "
          + "SELECT id, 'TAXON', 'T1', '{\"tier\":\"CORE\",\"oa\":\"GOLD\"}'::jsonb FROM app_user");
      st.execute("INSERT INTO task (type, payload, priority, state) VALUES "
          + "('ADD_SOURCE', '{\"issn\":\"1\",\"tier\":\"CORE\"}', 0, 'QUEUED'), "
          + "('ADD_SOURCE', '{\"issn\":\"2\",\"tier\":\"BROAD\"}', 0, 'RUNNING'), "
          + "('ADD_SOURCE', '{\"issn\":\"3\",\"tier\":\"CANDIDATE\"}', 0, 'QUEUED'), "
          + "('ADD_SOURCE', '{\"issn\":\"4\",\"tier\":\"CORE\"}', 0, 'DONE')");
    }

    flyway("26").migrate();

    try (Connection c = connect("v26"); Statement st = c.createStatement()) {
      var tiers = st.executeQuery("SELECT title, tier FROM source ORDER BY title");
      var seen = new java.util.TreeMap<String, String>();
      while (tiers.next()) seen.put(tiers.getString(1), tiers.getString(2));
      assertThat(seen).containsEntry("Core", "FOLLOWED").containsEntry("Broad", "FOLLOWED")
          .containsEntry("Cand", "CANDIDATE").containsEntry("Excl", "EXCLUDED");
      var regs = st.executeQuery("SELECT input, tier_at_identification FROM source_registration ORDER BY input");
      regs.next();
      assertThat(regs.getString(2)).isEqualTo("FOLLOWED");
      regs.next();
      assertThat(regs.getString(2)).isEqualTo("CANDIDATE");
      var filters = st.executeQuery("SELECT filters::text FROM subscription");
      filters.next();
      assertThat(filters.getString(1)).isEqualTo("{\"oa\": \"GOLD\"}");
      var tasks = st.executeQuery("SELECT payload->>'issn', payload->>'tier' FROM task ORDER BY 1");
      var tt = new java.util.TreeMap<String, String>();
      while (tasks.next()) tt.put(tasks.getString(1), tasks.getString(2));
      assertThat(tt).containsEntry("1", "FOLLOWED").containsEntry("2", "FOLLOWED")
          .containsEntry("3", "CANDIDATE").containsEntry("4", "CORE");
      assertThatThrownBy(() -> st.execute("INSERT INTO source (title, origin, tier) VALUES ('Old', 'MANUAL', 'CORE')"))
          .hasMessageContaining("source_tier_check");
    }
  }
}
