package org.catalogueoflife.garrulus.indexer.finder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.gnfinder.GnfinderException;
import org.catalogueoflife.garrulus.finder.gnfinder.GnfinderUnavailableException;
import org.catalogueoflife.garrulus.finder.remote.FinderBusyException;
import org.catalogueoflife.garrulus.finder.remote.RemoteNameFinder;
import org.catalogueoflife.garrulus.indexer.service.Service;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceListener;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.gbif.nameparser.api.Rank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

/** The finder calls of {@link FindNamesHandler} report to the service register (a stub finder, no database). */
class FindNamesHandlerTest {

  static final URI GNFINDER = URI.create("http://localhost:8778");

  /** A finder whose gnfinder is down: every find fails, counted. */
  static final class DownFinder implements NameFinder {
    final AtomicInteger finds = new AtomicInteger();

    @Override
    public FinderInfo info() {
      return new FinderInfo("down", "1", "c", null);
    }

    @Override
    public FinderResult find(Document doc, FinderOptions opts) {
      finds.incrementAndGet();
      throw new GnfinderUnavailableException("gnfinder at " + GNFINDER + " is not available: ConnectException");
    }
  }

  static ServiceRegister register() {
    return register(Duration.ofMinutes(10));
  }

  /** A register holding gnfinder: 3 failures in a row hold it down for {@code hold}. */
  static ServiceRegister register(Duration hold) {
    return new ServiceRegister(List.of(
        new Service("GNFINDER", "gnfinder (local)", GNFINDER, Set.of(Service.authority(GNFINDER)),
            URI.create(GNFINDER + "/api/v1/ping"), hold, false)),
        3, true, Clock.systemUTC(), ServiceListener.NONE);
  }

  static FindNamesHandler handler(NameFinder finder, ServiceRegister register) {
    DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    beans.registerSingleton("finder", finder);
    return new FindNamesHandler(beans.getBeanProvider(NameFinder.class), null, null, null, null, null, null, null,
        Clock.systemUTC(), null, register, new FinderHelpers("", "", "", 0, Duration.ZERO, Clock.systemUTC()));
  }

  @Test
  void gnfinderUnavailableCountsAFailureAndDownFailsFast() {
    DownFinder finder = new DownFinder();
    ServiceRegister register = register();
    FindNamesHandler h = handler(finder, register);
    Document doc = new Document("d", null, List.of(), Map.of());
    for (int i = 0; i < 3; i++) {
      assertThrows(ServiceOutageException.class, () -> h.guarded(() -> finder.find(doc, FinderOptions.defaults())));
    }
    assertThat(finder.finds).hasValue(3);
    assertThat(register.state("GNFINDER").state()).isEqualTo("DOWN");

    ServiceDown down = assertThrows(ServiceDown.class,
        () -> h.guarded(() -> finder.find(doc, FinderOptions.defaults())));
    assertThat(down.serviceId()).isEqualTo("GNFINDER");
    assertThat(finder.finds).hasValue(3); // the finder was not called
  }

  @Test
  void aPassiveTestThatMeetsABadDocumentEndsTheHold() {
    DownFinder finder = new DownFinder();
    ServiceRegister register = register(Duration.ZERO); // the hold ends at once: the next call is the passive test
    FindNamesHandler h = handler(finder, register);
    Document doc = new Document("d", null, List.of(), Map.of());
    for (int i = 0; i < 3; i++) {
      assertThrows(ServiceOutageException.class, () -> h.guarded(() -> finder.find(doc, FinderOptions.defaults())));
    }
    assertThat(register.state("GNFINDER").state()).isEqualTo("DOWN");

    // gnfinder answers, but fails on this one document (a 500): it is up, the error is the document's
    GnfinderException bad = assertThrows(GnfinderException.class,
        () -> h.guarded(() -> { throw new GnfinderException("gnfinder at x returned HTTP 500"); }));
    assertThat(bad).isNotInstanceOf(ServiceOutageException.class);
    assertThat(register.state("GNFINDER").state()).isEqualTo("UP");
  }

  @Test
  void aBusyFinderServiceIsUpAndItsTaskComesBackSoon() {
    ServiceRegister register = register();
    FindNamesHandler h = handler(new DownFinder(), register);
    for (int i = 0; i < 4; i++) {
      ServiceOutageException e = assertThrows(ServiceOutageException.class,
          () -> h.guarded(() -> { throw new FinderBusyException("HTTP 429"); }));
      assertThat(Duration.between(Instant.now(), e.retryAt())).isLessThanOrEqualTo(FinderCalls.BUSY_DELAY);
    }
    assertThat(register.state("GNFINDER").state()).isEqualTo("UP");
  }

  @Test
  void aFinderThatAnswersMarksTheServiceUp() {
    ServiceRegister register = register();
    FindNamesHandler h = handler(new DownFinder(), register);
    assertThat(h.guarded(() -> "named")).isEqualTo("named");
    assertThat(register.state("GNFINDER").state()).isEqualTo("UP");
  }

  @Test
  void aRemoteFinderReportsAsTheFinderService() {
    assertThat(handler(new DownFinder(), register()).serviceId()).isEqualTo("GNFINDER");
    assertThat(handler(new RemoteNameFinder(URI.create("http://localhost:8095")), register()).serviceId())
        .isEqualTo("FINDER");
  }

  static Mention mention(Map<String, String> hints) {
    return new Mention("m1", "b1", 0, 5, "Sousa", "Sousa", NameKind.UNINOMIAL, Rank.GENUS, null, null, 0.9,
        new Evidence(Set.of(Generator.GNFINDER, Generator.ITALIC), 1.5, null), null, null, hints);
  }

  @Test
  void theStoredEvidenceCarriesTheRankWordHint() throws Exception {
    assertThat(FindNamesHandler.evidenceJson(mention(Map.of("rankWord", "true"))))
        .isEqualTo("{\"generators\":[\"GNFINDER\",\"ITALIC\"],\"gnfinderOddsLog10\":1.5,\"rankWord\":true}");
    assertThat(FindNamesHandler.evidenceJson(mention(Map.of("caseFrom", "m0"))))
        .isEqualTo("{\"generators\":[\"GNFINDER\",\"ITALIC\"],\"gnfinderOddsLog10\":1.5}");
  }
}
