package org.catalogueoflife.garrulus.indexer.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.service.Service;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceListener;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.junit.jupiter.api.Test;

class StreamingGetTest {

  static final URI URI_ = URI.create("http://example.org/file.gz");

  /** A connection whose response head fails with the given exception (null: status 200); it records disconnect. */
  static final class FakeConnection extends HttpURLConnection {
    final IOException failure;
    final int status;
    boolean disconnected;

    FakeConnection(IOException failure) throws IOException {
      this(failure, 200);
    }

    FakeConnection(IOException failure, int status) throws IOException {
      super(URI_.toURL());
      this.failure = failure;
      this.status = status;
    }

    @Override
    public int getResponseCode() throws IOException {
      if (failure != null) throw failure;
      return status;
    }

    @Override
    public void disconnect() {
      disconnected = true;
    }

    @Override
    public boolean usingProxy() {
      return false;
    }

    @Override
    public void connect() {}
  }

  @Test
  void headThatTimesOutClosesTheConnectionAndIsRetryable() throws Exception {
    FakeConnection c = new FakeConnection(new SocketTimeoutException("Read timed out"));
    assertThatThrownBy(() -> StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), u -> c))
        .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.retryable()).isTrue())
        .hasRootCauseInstanceOf(SocketTimeoutException.class);
    assertThat(c.disconnected).isTrue();
  }

  @Test
  void unknownHostClosesTheConnectionAndIsNotRetryable() throws Exception {
    FakeConnection c = new FakeConnection(new UnknownHostException("example.org"));
    assertThatThrownBy(() -> StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), u -> c))
        .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.retryable()).isFalse());
    assertThat(c.disconnected).isTrue();
  }

  @Test
  void openConnectionStaysOpenWithItsTimeouts() throws Exception {
    FakeConnection c = new FakeConnection(null);
    StreamingGet.Opened o = StreamingGet.open(URI_, Duration.ofSeconds(2), Duration.ofMinutes(5), u -> c);
    assertThat(o.status()).isEqualTo(200);
    assertThat(o.connection()).isSameAs(c);
    assertThat(c.disconnected).isFalse();
    assertThat(c.getConnectTimeout()).isEqualTo(2000);
    assertThat(c.getReadTimeout()).isEqualTo(300_000);
    assertThat(c.getRequestProperty("User-Agent")).isEqualTo(PoliteHttp.userAgent());
  }

  // --- the service register

  static ServiceRegister register() {
    URI base = URI.create("http://example.org");
    Service s = new Service("SNAP", "Snapshot", base, Set.of(Service.authority(base)), base, Duration.ofMinutes(10),
        false);
    return new ServiceRegister(List.of(s), 3, true, Clock.systemUTC(), ServiceListener.NONE);
  }

  @Test
  void aStreamingServiceAnswering502CountsAFailure() throws Exception {
    ServiceRegister r = register();
    StreamingGet.Opened o = StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r,
        u -> new FakeConnection(null, 404));
    assertThat(o.status()).isEqualTo(404); // an answer: up
    assertThat(r.state("SNAP").state()).isEqualTo("UP");
    for (int i = 0; i < 2; i++) {
      StreamingGet.Opened failed = StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r,
          u -> new FakeConnection(null, 502));
      assertThat(failed.status()).isEqualTo(502); // returned to the caller as before
    }
    assertThat(r.state("SNAP").state()).isEqualTo("UP");
    assertThatThrownBy(() -> StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r,
        u -> new FakeConnection(new java.net.ConnectException("Connection refused"))))
        .isInstanceOfSatisfying(HttpProblem.class, p -> assertThat(p.retryable()).isTrue());
    assertThat(r.state("SNAP").state()).isEqualTo("DOWN");
  }

  @Test
  void a500OrAnotherServerErrorIsAnAnswer() throws Exception {
    // only 502, 503 and 504 (and no answer) are failures: a 500 is the service answering a request it cannot serve
    ServiceRegister r = register();
    for (int status : new int[] {500, 501, 505, 500}) {
      StreamingGet.Opened o = StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r,
          u -> new FakeConnection(null, status));
      assertThat(o.status()).isEqualTo(status);
    }
    assertThat(r.state("SNAP").state()).isEqualTo("UP");
    for (int status : new int[] {502, 504, 503}) {
      StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r, u -> new FakeConnection(null, status));
    }
    assertThat(r.state("SNAP").state()).isEqualTo("DOWN");
  }

  @Test
  void aStreamingServiceDownFailsFast() throws Exception {
    ServiceRegister r = register();
    for (int i = 0; i < 3; i++) {
      StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r, u -> new FakeConnection(null, 503));
    }
    AtomicInteger connected = new AtomicInteger();
    assertThatThrownBy(() -> StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r, u -> {
      connected.incrementAndGet();
      return new FakeConnection(null);
    })).isInstanceOfSatisfying(ServiceDown.class, d -> assertThat(d.serviceId()).isEqualTo("SNAP"));
    assertThat(connected).hasValue(0);
  }

  @Test
  void anUnknownHostThatIsNoOutageMarksNothing() throws Exception {
    ServiceRegister r = register();
    for (int i = 0; i < 4; i++) {
      assertThatThrownBy(() -> StreamingGet.open(URI_, Duration.ofSeconds(1), Duration.ofSeconds(1), r,
          u -> new FakeConnection(new UnknownHostException("example.org")))).isInstanceOf(HttpProblem.class);
    }
    assertThat(r.state("SNAP").state()).isEqualTo("UNKNOWN"); // not an API host: a configuration error
  }
}
