package org.catalogueoflife.garrulus.web;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.database.postgresql.PostgreSQLConfigurationExtension;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Migrates a test database as the indexer does; {@code web} itself only validates. */
final class TestMigrations {

  private TestMigrations() {}

  static void migrate(PostgreSQLContainer db, String... locations) {
    FluentConfiguration config = Flyway.configure()
        .dataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword())
        .locations(locations);
    // spring.flyway.postgresql.transactional-lock=false of the indexer: CREATE INDEX CONCURRENTLY (V37) waits forever
    // for Flyway's transactional lock
    config.getPluginRegister().getExact(PostgreSQLConfigurationExtension.class).setTransactionalLock(false);
    config.load().migrate();
  }
}
