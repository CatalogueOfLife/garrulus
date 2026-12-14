package org.catalogueoflife.garrulus.search.test;

import java.time.Duration;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

/**
 * One Elasticsearch 9.3 container for the whole test JVM, started on first use and stopped by Testcontainers' reaper
 * when the JVM ends. Plain {@link GenericContainer}, so no module beyond Testcontainers' core is needed.
 */
public final class EsTestContainer {

  public static final String IMAGE = "docker.elastic.co/elasticsearch/elasticsearch:9.3.0";

  private static GenericContainer<?> container;

  private EsTestContainer() {
  }

  /** The HTTP address of the container, {@code http://host:port}. */
  public static synchronized String url() {
    if (container == null) {
      GenericContainer<?> es = new GenericContainer<>(IMAGE)
          .withEnv("discovery.type", "single-node")
          .withEnv("xpack.security.enabled", "false")
          // a full test disk must not turn the shards read-only
          .withEnv("cluster.routing.allocation.disk.threshold_enabled", "false")
          .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
          .withExposedPorts(9200)
          .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow&timeout=30s").forPort(9200)
              .forStatusCode(200).withStartupTimeout(Duration.ofMinutes(3)));
      es.start();
      container = es;
    }
    return "http://" + container.getHost() + ":" + container.getMappedPort(9200);
  }
}
