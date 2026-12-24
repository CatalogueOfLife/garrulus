package org.catalogueoflife.garrulus.indexer.layer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.catalogueoflife.garrulus.store.harvest.HarvestRunMapper;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;

class LayerSchedulerTest {

  TaskQueue queue = mock(TaskQueue.class);
  TaskMapper tasks = mock(TaskMapper.class);
  HarvestRunMapper runs = mock(HarvestRunMapper.class);
  SourceRouteMapper routes = mock(SourceRouteMapper.class);
  SourceMapper sources = mock(SourceMapper.class);
  MockEnvironment env = new MockEnvironment();
  LayerScheduler scheduler;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-11-15T04:30:00Z"), ZoneOffset.UTC);
    scheduler = new LayerScheduler(routes, sources, runs, tasks, queue, clock, env);
    env.setProperty("garrulus.harvest.enabled", "true");
    Source s = mock(Source.class);
    when(s.id()).thenReturn(1L);
    when(sources.listHarvestable()).thenReturn(List.of(s));
  }

  static SourceRoute route(long id, long sourceId, String layer, Instant lastOk) {
    return new SourceRoute(id, sourceId, layer, "{}", "ACTIVE", "SEED", null, lastOk, null, null, null, null);
  }

  void active(String layer, SourceRoute... rs) {
    when(routes.listByStatus(eq(layer), eq("ACTIVE"), org.mockito.ArgumentMatchers.anyInt()))
        .thenReturn(List.of(rs));
  }

  @Test
  void enqueuesOnePerActiveRoute() {
    active("OAI", route(10, 1, "OAI", Instant.parse("2026-11-10T12:00:00Z")), route(11, 1, "OAI", null),
        route(12, 2, "OAI", null)); // source 2 is not harvestable
    scheduler.oai();
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
    verify(queue, org.mockito.Mockito.times(2)).enqueue(eq("HARVEST_OAI"), payload.capture(),
        eq(TaskPriority.LIVE), key.capture());
    assertThat(key.getAllValues()).containsExactly("harvest:oai:r10:LIVE:2026-11-07:start",
        "harvest:oai:r11:LIVE:2026-07-18:start");
    assertThat(payload.getAllValues().getFirst()).contains("\"routeId\":10").contains("\"mode\":\"LIVE\"")
        .contains("\"from\":\"2026-11-07\"").contains("\"sourceIds\":[1]");
  }

  @Test
  void schedulerPollsActivePublisherFeed() {
    SourceRoute publisher = new SourceRoute(40, null, "FEED", "{\"url\":\"https://p.example.org/rss\",\"scope\":\"multi\"}",
        "ACTIVE", "ADMIN", null, Instant.parse("2026-11-10T12:00:00Z"), null, null, null, null);
    SourceRoute neverRan = new SourceRoute(41, null, "FEED", "{}", "ACTIVE", "ADMIN", null, null, null, null, null,
        null);
    active("FEED", publisher, neverRan, route(42, 1, "FEED", null));
    scheduler.feed();
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
    verify(queue, org.mockito.Mockito.times(3)).enqueue(eq("HARVEST_FEED"), payload.capture(), eq(TaskPriority.LIVE),
        key.capture());
    assertThat(key.getAllValues()).containsExactly("harvest:feed:r40:LIVE:2026-11-07:start",
        "harvest:feed:r41:LIVE:2026-07-18:start", "harvest:feed:r42:LIVE:2026-07-18:start");
    assertThat(payload.getAllValues().getFirst()).contains("\"routeId\":40").contains("\"sourceIds\":[]");
    assertThat(payload.getAllValues().get(2)).contains("\"sourceIds\":[1]");
  }

  @Test
  void aSourceLessRouteOfAnotherLayerIsNeverPolled() {
    active("OAI", new SourceRoute(50, null, "OAI", "{}", "ACTIVE", "ADMIN", null, null, null, null, null, null));
    scheduler.oai();
    verifyNoInteractions(queue);
  }

  @Test
  void magtechAndEuropePmcUseTheirOwnTypeAndWindow() {
    active("MAGTECH", route(20, 1, "MAGTECH", null));
    active("EUROPEPMC", route(30, 1, "EUROPEPMC", Instant.parse("2026-11-14T00:00:00Z")));
    scheduler.magtech();
    scheduler.europePmc();
    verify(queue).enqueue(eq("HARVEST_MAGTECH"), anyString(), eq(TaskPriority.LIVE),
        eq("harvest:magtech:r20:LIVE:2026-07-18:start"));
    verify(queue).enqueue(eq("HARVEST_EUROPEPMC"), anyString(), eq(TaskPriority.LIVE),
        eq("harvest:europepmc:r30:LIVE:2026-11-01:start"));
  }

  /** Three weeks without a Europe PMC run: a window of 14 days would leave a week out for good. */
  @Test
  void theEuropePmcWindowReachesBackToTheLastGoodRun() {
    active("EUROPEPMC", route(30, 1, "EUROPEPMC", Instant.parse("2026-10-25T05:00:00Z")),
        route(31, 1, "EUROPEPMC", null));
    scheduler.europePmc();
    verify(queue).enqueue(eq("HARVEST_EUROPEPMC"), anyString(), eq(TaskPriority.LIVE),
        eq("harvest:europepmc:r30:LIVE:2026-10-22:start"));
    verify(queue).enqueue(eq("HARVEST_EUROPEPMC"), anyString(), eq(TaskPriority.LIVE),
        eq("harvest:europepmc:r31:LIVE:2026-11-01:start"));
  }

  @Test
  void schedulerEnqueuesFeedJobsForActiveRoutes() {
    active("FEED", route(40, 1, "FEED", Instant.parse("2026-11-14T22:00:00Z")), route(41, 2, "FEED", null));
    scheduler.feed(); // route 41 belongs to a source that is not harvestable
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(queue).enqueue(eq("HARVEST_FEED"), payload.capture(), eq(TaskPriority.LIVE),
        eq("harvest:feed:r40:LIVE:2026-11-11:start"));
    assertThat(payload.getValue()).contains("\"routeId\":40").contains("\"mode\":\"LIVE\"");
    env.setProperty("garrulus.layers.feed.enabled", "false");
    org.mockito.Mockito.clearInvocations(queue);
    scheduler.feed();
    verifyNoInteractions(queue);
  }

  @Test
  void zenodoCronEnqueuesActiveRoutes() {
    active("ZENODO", route(50, 1, "ZENODO", Instant.parse("2026-11-14T22:00:00Z")), route(51, 2, "ZENODO", null));
    scheduler.zenodo(); // route 51 belongs to a source that is not harvestable
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(queue).enqueue(eq("HARVEST_ZENODO"), payload.capture(), eq(TaskPriority.LIVE),
        eq("harvest:zenodo:r50:LIVE:2026-11-11:start"));
    assertThat(payload.getValue()).contains("\"routeId\":50").contains("\"mode\":\"LIVE\"")
        .contains("\"from\":\"2026-11-11\"");
    env.setProperty("garrulus.layers.zenodo.enabled", "false");
    org.mockito.Mockito.clearInvocations(queue);
    scheduler.zenodo();
    verifyNoInteractions(queue);
  }

  @Test
  void dataciteCronEnqueuesActiveRoutes() {
    active("DATACITE", route(60, 1, "DATACITE", Instant.parse("2026-11-14T22:00:00Z")), route(61, 2, "DATACITE", null));
    scheduler.datacite(); // route 61 belongs to a source that is not harvestable
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(queue).enqueue(eq("HARVEST_DATACITE"), payload.capture(), eq(TaskPriority.LIVE),
        eq("harvest:datacite:r60:LIVE:2026-11-11:start"));
    assertThat(payload.getValue()).contains("\"routeId\":60").contains("\"mode\":\"LIVE\"")
        .contains("\"from\":\"2026-11-11\"");
    env.setProperty("garrulus.layers.datacite.enabled", "false");
    org.mockito.Mockito.clearInvocations(queue);
    scheduler.datacite();
    verifyNoInteractions(queue);
  }

  @Test
  void jstageCronEnqueuesActiveRoutes() {
    active("JSTAGE", route(70, 1, "JSTAGE", Instant.parse("2026-11-14T22:00:00Z")), route(71, 2, "JSTAGE", null));
    scheduler.jstage(); // route 71 belongs to a source that is not harvestable
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(queue).enqueue(eq("HARVEST_JSTAGE"), payload.capture(), eq(TaskPriority.LIVE),
        eq("harvest:jstage:r70:LIVE:2026-11-11:start"));
    assertThat(payload.getValue()).contains("\"routeId\":70").contains("\"mode\":\"LIVE\"")
        .contains("\"from\":\"2026-11-11\"");
    env.setProperty("garrulus.layers.jstage.enabled", "false");
    org.mockito.Mockito.clearInvocations(queue);
    scheduler.jstage();
    verifyNoInteractions(queue);
  }

  @Test
  void schedulerEnqueuesHtmlJobsForActiveRoutes() {
    active("HTML", route(80, 1, "HTML", Instant.parse("2026-11-14T22:00:00Z")), route(81, 2, "HTML", null));
    scheduler.html(); // route 81 belongs to a source that is not harvestable
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    verify(queue).enqueue(eq("HARVEST_HTML"), payload.capture(), eq(TaskPriority.LIVE),
        eq("harvest:html:r80:LIVE:2026-11-11:start"));
    assertThat(payload.getValue()).contains("\"routeId\":80").contains("\"mode\":\"LIVE\"")
        .contains("\"sourceIds\":[1]");
    env.setProperty("garrulus.layers.html.enabled", "false");
    org.mockito.Mockito.clearInvocations(queue);
    scheduler.html();
    verifyNoInteractions(queue);
    env.setProperty("garrulus.layers.html.enabled", "true");
    env.setProperty("garrulus.harvest.enabled", "false");
    scheduler.html();
    verifyNoInteractions(queue);
  }

  @Test
  void skipsARouteWithALiveJob() {
    active("OAI", route(10, 1, "OAI", null));
    when(tasks.countLiveJob("HARVEST_OAI", "r10", "LIVE")).thenReturn(1L);
    scheduler.oai();
    verify(queue, never()).enqueue(anyString(), anyString(), any(), anyString());
  }

  @Test
  void skipsWhenHarvestDisabled() {
    env.setProperty("garrulus.harvest.enabled", "false");
    active("OAI", route(10, 1, "OAI", null));
    scheduler.oai();
    scheduler.magtech();
    scheduler.europePmc();
    scheduler.blr();
    scheduler.zenodo();
    scheduler.datacite();
    scheduler.probeEuropePmc();
    verifyNoInteractions(queue);
  }

  @Test
  void skipsDisabledLayer() {
    env.setProperty("garrulus.layers.oai.enabled", "false");
    env.setProperty("garrulus.layers.europepmc.enabled", "false");
    active("OAI", route(10, 1, "OAI", null));
    active("MAGTECH", route(20, 1, "MAGTECH", null));
    scheduler.oai();
    scheduler.europePmc();
    scheduler.probeEuropePmc();
    verifyNoInteractions(queue);
    scheduler.magtech(); // the other layers keep running
    verify(queue).enqueue(eq("HARVEST_MAGTECH"), anyString(), eq(TaskPriority.LIVE), anyString());
  }

  @Test
  void blrStartsAtTheEndOfTheLastDoneRun() {
    when(runs.latestDoneWindowTo("BLR")).thenReturn(LocalDate.of(2026, 11, 13));
    scheduler.blr();
    verify(queue).enqueue(eq("HARVEST_BLR"), org.mockito.ArgumentMatchers.contains("\"scope\":\"all\""),
        eq(TaskPriority.LIVE), eq("harvest:blr:all:LIVE:2026-11-13:start"));
  }

  @Test
  void blrWithoutARunStartsTwoDaysBack() {
    scheduler.blr();
    verify(queue).enqueue(eq("HARVEST_BLR"), anyString(), eq(TaskPriority.LIVE),
        eq("harvest:blr:all:LIVE:2026-11-13:start"));
  }

  @Test
  void monthlyProbe() {
    scheduler.probeEuropePmc();
    verify(queue).enqueue("PROBE_EUROPEPMC", "{}", TaskPriority.LIVE, "probe-europepmc:all:2026-11");
  }

  @Test
  void coverageCheckIsDailyAndNotBehindTheHarvestSwitch() {
    env.setProperty("garrulus.harvest.enabled", "false");
    scheduler.coverage();
    verify(queue).enqueue("COVERAGE_CHECK", "{\"day\":\"2026-11-14\"}", TaskPriority.LIVE,
        "coverage-check:2026-11-14");
  }
}
