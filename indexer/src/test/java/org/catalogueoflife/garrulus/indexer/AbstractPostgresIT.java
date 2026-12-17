package org.catalogueoflife.garrulus.indexer;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Singleton-container pattern: one postgres:19 per JVM, shared by every IT. The dispatcher claims nothing
 * (workers=0), so that a cached context cannot take the tasks of another IT; a test that needs it sets
 * {@code garrulus.indexer.workers} itself.
 *
 * <p>Hermetic by default: every external base URL points at the discard port of 127.0.0.1 (nothing listens there),
 * there is no API key and no Crossref mailto, the scheduled harvests are off, the finder rollout check at start is off,
 * and no local {@code .env} is read. An IT that talks to WireMock overrides the base URL it needs; the loopback names
 * are trusted by PoliteHttp on any port (bare-host entries, tests only: route configs of ITs point at WireMock).
 *
 * <p>The service register keeps its states but refuses nothing (fail fast off): every service shares the discard
 * port, which belongs to OpenAlex, so three failed calls of any client would hold "OpenAlex" down, and a hold is stored
 * in the shared database and restored by every context started later, whatever its base URLs. The register's own ITs
 * build registers with fail fast on.
 */
@SpringBootTest(classes = IndexerApplication.class, properties = {
    "garrulus.indexer.poll-interval=100ms",
    "garrulus.indexer.workers=0",
    // several cached contexts share the test Postgres (100 connections): keep each pool at Spring Boot's 10
    "spring.datasource.hikari.maximum-pool-size=10",
    "garrulus.dotenv=optional:file:/nonexistent/garrulus-tests.env[.properties]",
    "garrulus.harvest.enabled=false",
    // the search sync writes to Elasticsearch, and nothing here has one (SearchSyncIT turns both on)
    "garrulus.search.sync-enabled=false",
    "garrulus.search.es-urls=" + AbstractPostgresIT.UNROUTABLE,
    // the "Test now" poller of the application must not take the requests of ServiceTestPollerIT
    "garrulus.services.test-poll=1h",
    "garrulus.services.fail-fast=false",
    "garrulus.http.trusted-hosts=localhost,127.0.0.1",
    "garrulus.finder.url=",
    "garrulus.finder.dictionary=",
    "garrulus.finder.rollout-on-start=false",
    "garrulus.licences.reinterpret-on-start=false",
    "garrulus.openalex.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.openalex.content.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.openalex.api-key=",
    "garrulus.snapshot.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.clb.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.crossref.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.crossref.mailto=",
    "garrulus.europepmc.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.doaj.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.pmc.base-url=" + AbstractPostgresIT.UNROUTABLE,
    // the PMC route's fallback when the Europe PMC probe fails, which it always does here
    "garrulus.ncbi.idconv.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.zenodo.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.links.plazi.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.links.wikidata.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.links.ipni.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.links.biodiversitypmc.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.content.pdf.grobid-url=",
    "garrulus.content.institutional.elsevier.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.content.institutional.wiley.base-url=" + AbstractPostgresIT.UNROUTABLE,
    "garrulus.pensoft.base-url=" + AbstractPostgresIT.UNROUTABLE + "/{slug}"})
public abstract class AbstractPostgresIT {

  /** The discard port: connections are refused at once. */
  public static final String UNROUTABLE = "http://127.0.0.1:9";

  /** Every cached test context keeps its own pool of 10 connections open: more than the default 100 in all. */
  @ServiceConnection
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19")
      .withCommand("postgres", "-c", "max_connections=300");

  static {
    POSTGRES.start();
  }
}
