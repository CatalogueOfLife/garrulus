package org.catalogueoflife.garrulus.indexer.service;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.task.SchedulerConfig;
import org.catalogueoflife.garrulus.store.service.ServiceStatusMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The "Test now" of the admin Status page: {@code web} sets {@code service_status.test_requested_at}, this poller (on
 * its own scheduler thread, every {@code garrulus.services.test-poll}, 5s) sends the service's test request once and
 * tells the {@link ServiceRegister} the outcome ({@link ServiceRegister#tested}: a pass makes the service UP and ends
 * a hold, a failure holds it DOWN anew), then stores the result and clears the request. Tests run one after the other.
 *
 * <p>It has an HTTP client of its own (no redirects, 10 s to connect, 30 s for the answer) because {@link PoliteHttp}
 * refuses non-public hosts and a local service (gnfinder, GROBID) is one; the host's spacing is still kept
 * ({@link PoliteHttp#space}). A pass is any answer below 500 other than 429 (a 429 says Garrulus asked too much, as
 * everywhere else). A failing database read or write is a WARN, never thrown.
 */
@Component
public class ServiceTestPoller {

  private static final Logger LOG = LoggerFactory.getLogger(ServiceTestPoller.class);

  static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
  static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

  private final ServiceStatusMapper mapper;
  private final ServiceRegister register;
  private final PoliteHttp http;
  private final Clock clock;
  private final HttpClient client;

  @Autowired
  public ServiceTestPoller(ServiceStatusMapper mapper, ServiceRegister register, PoliteHttp http, Clock clock) {
    this(mapper, register, http, clock,
        HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(CONNECT_TIMEOUT).build());
  }

  ServiceTestPoller(ServiceStatusMapper mapper, ServiceRegister register, PoliteHttp http, Clock clock,
      HttpClient client) {
    this.mapper = mapper;
    this.register = register;
    this.http = http;
    this.clock = clock;
    this.client = client;
  }

  @Scheduled(fixedDelayString = "${garrulus.services.test-poll:5s}", scheduler = SchedulerConfig.SERVICES)
  public synchronized void poll() {
    List<String> ids;
    try {
      ids = mapper.testsRequested();
    } catch (RuntimeException e) {
      LOG.warn("Cannot read the requested service tests: {}", e.toString());
      return;
    }
    for (String id : ids) {
      if (Thread.currentThread().isInterrupted()) return;
      try {
        test(id);
      } catch (RuntimeException e) {
        LOG.warn("Test of service {} failed: {}", id, e.toString());
      }
    }
  }

  private void test(String id) {
    Service service = register.byId(id);
    if (service == null) {
      mapper.testDone(id, clock.instant(), "not in the register");
      return;
    }
    URI url = service.testUrl();
    boolean up;
    String result;
    try {
      if (url.getHost() != null) http.space(url.getHost());
      HttpRequest request = HttpRequest.newBuilder(url).timeout(REQUEST_TIMEOUT)
          .header("User-Agent", PoliteHttp.userAgent()).GET().build();
      long start = System.nanoTime();
      HttpResponse<Void> resp = client.send(request, HttpResponse.BodyHandlers.discarding());
      long ms = (System.nanoTime() - start) / 1_000_000L;
      int s = resp.statusCode();
      up = s < 500 && s != 429;
      result = up ? "up: HTTP " + s + " in " + ms + " ms" : "down: HTTP " + s;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt(); // shutting down: the request stays, the next start tests it
      return;
    } catch (IOException | RuntimeException e) {
      up = false;
      result = "down: " + reason(e);
    }
    result = ServiceRegister.cap(ServiceRegister.clean(result));
    register.tested(id, up, result);
    mapper.testDone(id, clock.instant(), result);
    LOG.info("Test of service {}: {}", id, result);
  }

  /** A short reason for a request that got no answer; messages of the JDK client may carry the URL (redacted later). */
  static String reason(Exception e) {
    if (e instanceof HttpConnectTimeoutException) return "connect timeout";
    if (e instanceof HttpTimeoutException) return "timeout";
    if (e instanceof ConnectException) {
      String m = e.getMessage();
      return m == null || m.isBlank() || m.toLowerCase(java.util.Locale.ROOT).contains("refused") ? "connection refused"
          : m;
    }
    if (e instanceof UnknownHostException) return "unknown host " + e.getMessage();
    String m = e.getMessage();
    return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
  }
}
