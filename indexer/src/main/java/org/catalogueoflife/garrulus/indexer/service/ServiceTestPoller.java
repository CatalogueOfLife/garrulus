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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
 * ({@link PoliteHttp#space}). A pass is any answer but 502, 503, 504 ({@link Permit#failureStatus}; a plain 500
 * passes) and 429; those three and no answer are a failure. A 429 says Garrulus asked too much, nothing about the
 * service: the register is not told, the state stays as it is and the request is cleared with the result
 * {@code throttled: HTTP 429}. A failing database read or write is a WARN, never thrown.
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
  private final Duration deadline;

  @Autowired
  public ServiceTestPoller(ServiceStatusMapper mapper, ServiceRegister register, PoliteHttp http, Clock clock) {
    this(mapper, register, http, clock,
        HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(CONNECT_TIMEOUT).build(),
        REQUEST_TIMEOUT);
  }

  /** {@code deadline}: how long the whole exchange, body included, may take. */
  ServiceTestPoller(ServiceStatusMapper mapper, ServiceRegister register, PoliteHttp http, Clock clock,
      HttpClient client, Duration deadline) {
    this.deadline = deadline;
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
        clearAfterError(id, e);
      }
    }
  }

  /** An unexpected failure of a test must not repeat every poll for ever: the request is cleared with the error. */
  private void clearAfterError(String id, RuntimeException e) {
    try {
      String m = e.getMessage();
      mapper.testDone(id, clock.instant(),
          ServiceRegister.cap(ServiceRegister.clean("error: " + (m == null || m.isBlank() ? e.getClass().getSimpleName() : m))));
    } catch (RuntimeException again) {
      LOG.warn("Cannot clear the test request of service {}: {}", id, again.toString());
    }
  }

  private void test(String id) {
    Service service = register.byId(id);
    if (service == null) {
      mapper.testDone(id, clock.instant(), "not in the register");
      return;
    }
    URI url = service.testUrl();
    if (url.getHost() != null) http.space(url.getHost()); // our own spacing: a failure here says nothing of the service
    boolean up;
    boolean throttled = false;
    String result;
    try {
      HttpRequest request = HttpRequest.newBuilder(url).timeout(deadline.plusSeconds(5)) // a backstop: the future's deadline decides
          .header("User-Agent", PoliteHttp.userAgent()).GET().build();
      long start = System.nanoTime();
      HttpResponse<Void> resp = exchange(request);
      long ms = (System.nanoTime() - start) / 1_000_000L;
      int s = resp.statusCode();
      throttled = s == 429;
      up = !throttled && !Permit.failureStatus(s);
      result = throttled ? "throttled: HTTP 429" : up ? "up: HTTP " + s + " in " + ms + " ms" : "down: HTTP " + s;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt(); // shutting down: the request stays, the next start tests it
      return;
    } catch (TimeoutException e) {
      up = false;
      result = "down: no answer within " + deadline.toSeconds() + " s";
    } catch (IOException | RuntimeException e) {
      up = false;
      result = "down: " + reason(e);
    }
    result = ServiceRegister.cap(ServiceRegister.clean(result));
    if (!throttled) register.tested(id, up, result); // a 429 leaves the state as it is
    mapper.testDone(id, clock.instant(), result);
    LOG.info("Test of service {}: {}", id, result);
  }

  /**
   * The whole exchange, body included, within the deadline: the client's own request timeout covers the headers only,
   * so a service that sends them and stalls its body would hold the poller thread.
   */
  private HttpResponse<Void> exchange(HttpRequest request) throws IOException, InterruptedException, TimeoutException {
    CompletableFuture<HttpResponse<Void>> f = client.sendAsync(request, HttpResponse.BodyHandlers.discarding());
    try {
      return f.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException | InterruptedException e) {
      f.cancel(true);
      throw e;
    } catch (ExecutionException e) {
      Throwable c = e.getCause();
      if (c instanceof IOException io) throw io;
      if (c instanceof RuntimeException re) throw re;
      throw new IOException(c);
    }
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
