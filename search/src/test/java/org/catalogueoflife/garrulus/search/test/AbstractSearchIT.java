package org.catalogueoflife.garrulus.search.test;

import java.util.UUID;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One postgres:19 and one Elasticsearch per JVM (singleton containers). Flyway migrates the schema; the index prefix
 * is {@code garrulus-test-<random>} per JVM, so {@link SearchFixtures#reset} can never touch anything else; the
 * indexer's sync is off.
 */
@SpringBootTest(classes = SearchTestApplication.class, properties = {
    "mybatis.configuration.map-underscore-to-camel-case=true",
    // as in the indexer: CREATE INDEX CONCURRENTLY (V37) waits forever for Flyway's transactional lock
    "spring.flyway.postgresql.transactional-lock=false",
    "garrulus.search.sync-enabled=false"})
public abstract class AbstractSearchIT {

  /** The prefix of every index and alias of this JVM's tests. */
  public static final String INDEX_PREFIX = "garrulus-test-" + UUID.randomUUID().toString().substring(0, 8);

  @ServiceConnection
  protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19");

  static {
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void search(DynamicPropertyRegistry registry) {
    registry.add("garrulus.search.es-urls", () -> EsTestContainer.url());
    registry.add("garrulus.search.index", () -> INDEX_PREFIX);
  }
}
