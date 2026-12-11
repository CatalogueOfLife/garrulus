package org.catalogueoflife.garrulus.indexer.finder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.gnfinder.GnfinderUnavailableException;
import org.catalogueoflife.garrulus.finder.remote.RemoteNameFinder;
import org.catalogueoflife.garrulus.indexer.service.Service;
import org.catalogueoflife.garrulus.indexer.service.ServiceDown;
import org.catalogueoflife.garrulus.indexer.service.ServiceListener;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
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
    return new ServiceRegister(List.of(
        new Service("GNFINDER", "gnfinder (local)", GNFINDER, Set.of(Service.authority(GNFINDER)),
            URI.create(GNFINDER + "/api/v1/ping"), Duration.ofMinutes(10), false)),
        3, true, Clock.systemUTC(), ServiceListener.NONE);
  }

  static FindNamesHandler handler(NameFinder finder, ServiceRegister register) {
    DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    beans.registerSingleton("finder", finder);
    return new FindNamesHandler(beans.getBeanProvider(NameFinder.class), null, null, null, null, null, null, null,
        Clock.systemUTC(), null, register);
  }

  @Test
  void gnfinderUnavailableCountsAFailureAndDownFailsFast() {
    DownFinder finder = new DownFinder();
    ServiceRegister register = register();
    FindNamesHandler h = handler(finder, register);
    Document doc = new Document("d", null, List.of(), java.util.Map.of());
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
}
