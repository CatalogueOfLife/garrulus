package org.catalogueoflife.garrulus.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.catalogueoflife.garrulus.search.query.JournalFacts;
import org.catalogueoflife.garrulus.search.test.EsTestContainer;
import org.catalogueoflife.garrulus.search.test.SearchFixtures;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Singleton-container pattern: one postgres:19 and one Elasticsearch per JVM, shared by every IT. The web app never
 * migrates, so the schema is applied here, the way the indexer does it in production. The index prefix is
 * {@code garrulus-test-<random>} per JVM; the works the ITs insert reach the index through {@link #indexAll()} and
 * {@link #reindex()}, there is no sync here.
 */
@SpringBootTest(
    classes = WebApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    // no scheduled digests, admin or registration mails in tests: the ITs call the jobs directly
    properties = {"garrulus.admin.token=test-token", "garrulus.digest.cron=-",
        "garrulus.admin.mail-cron=-", "garrulus.registrations.mail-cron=-",
        "garrulus.registrations.admin-note-cron=-",
        // the page previews (PagePreviewController) read this index.html; the module directory is the working one
        "garrulus.web.spa-index=src/test/resources/spa-index.html",
        // the ITs share one database and change it between requests: no cached front page totals
        "garrulus.web.front-counts-ttl=0"})
@Import(AbstractPostgresIT.UncachedJournalFacts.class)
public abstract class AbstractPostgresIT {

  /** The prefix of every index and alias of this JVM's tests. */
  public static final String INDEX_PREFIX = "garrulus-test-" + UUID.randomUUID().toString().substring(0, 8);

  /**
   * The journals' levels, subfields and the like are read once a minute in production; the ITs change them between
   * requests, so theirs are read at every search (a clock that is a minute later at every look).
   */
  @TestConfiguration
  static class UncachedJournalFacts {
    @Bean
    @Primary
    JournalFacts uncachedJournalFacts(SearchDocMapper mapper) {
      AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
      Clock ticking = new Clock() {
        @Override
        public ZoneId getZone() {
          return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
          return this;
        }

        @Override
        public Instant instant() {
          return now.updateAndGet(t -> t.plus(Duration.ofMinutes(2)));
        }
      };
      return new JournalFacts(mapper, ticking);
    }
  }

  @DynamicPropertySource
  static void search(DynamicPropertyRegistry registry) {
    registry.add("garrulus.search.es-urls", () -> EsTestContainer.url());
    registry.add("garrulus.search.index", () -> INDEX_PREFIX);
  }

  @Autowired
  private ApplicationContext searchContext;

  /** Writes every listed work of the database to the index (created when it is not there) and refreshes it. */
  protected void indexAll() {
    SearchFixtures.indexAll(searchContext);
  }

  /** Empties the index of the test prefix and writes the listed works again: for a test that removed or changed works. */
  protected void reindex() {
    SearchFixtures.reset(searchContext);
    SearchFixtures.indexAll(searchContext);
  }

  /** Every cached test context keeps its own pool of 10 connections open: more than the default 100 in all. */
  @ServiceConnection
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19")
      .withCommand("postgres", "-c", "max_connections=300");

  static {
    POSTGRES.start();
    Flyway.configure()
        .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
  }
}
