package org.catalogueoflife.garrulus.web.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.task.TaskMapper;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Nobody waits for the counts of the admin status but who asks for fresh ones. */
@Timeout(30)
class StatusCountsTest {

  private final TaskMapper tasks = mock(TaskMapper.class);
  private final WorkMapper works = mock(WorkMapper.class);
  private final WorkPdfMapper pdfs = mock(WorkPdfMapper.class);
  private final PdfLinkMapper pdfLinks = mock(PdfLinkMapper.class);
  private final MovedClock clock = new MovedClock();
  /** Each count waits for a permit; how many have begun is also the number it finds. */
  private final Semaphore go = new Semaphore(0);
  private final AtomicInteger begun = new AtomicInteger();
  private volatile boolean fails;
  private final StatusCounts counts = new StatusCounts(tasks, works, pdfs, pdfLinks, clock);

  @BeforeEach
  void queries() {
    when(tasks.countByTypeAndState()).thenAnswer(x -> {
      long n = begun.incrementAndGet();
      if (!go.tryAcquire(20, TimeUnit.SECONDS)) throw new IllegalStateException("never let go");
      if (fails) throw new IllegalStateException("no database");
      return List.of(Map.of("type", "LINK_WORK", "state", "DONE", "n", n));
    });
    when(works.countByStateAndTextLevel()).thenReturn(List.of());
    when(tasks.queuedFlow()).thenReturn(List.of());
    when(tasks.doneFlow(any(), any())).thenReturn(List.of());
    when(pdfs.sizes()).thenReturn(List.of());
    when(pdfLinks.hostOutcomes(any(), anyInt())).thenReturn(List.of());
  }

  private static long counted(StatusCounts.Counts c) {
    return c.tasks().get("LINK_WORK").get("DONE");
  }

  /** Lets the running count end and waits until it has. */
  private void finish() throws InterruptedException {
    go.release();
    while (counts.current().counting()) Thread.sleep(5);
  }

  private void untilBegun(int n) throws InterruptedException {
    while (begun.get() < n) Thread.sleep(5);
  }

  @Test
  void answersAtOnceAndCountsInTheBackground() throws Exception {
    assertThat(counts.current()).isEqualTo(new StatusCounts.Current(null, true));
    assertThat(counts.current().counting()).isTrue(); // joins the one that runs
    finish();
    StatusCounts.Current first = counts.current();
    assertThat(first.counting()).isFalse();
    assertThat(counted(first.counts())).isEqualTo(1);

    // a minute after it ended the last one is still what everybody gets, while a new one runs
    clock.move(StatusCounts.COUNTS_FOR);
    StatusCounts.Current second = counts.current();
    assertThat(second.counts()).isSameAs(first.counts());
    assertThat(second.counting()).isTrue();
    finish();
    assertThat(counted(counts.current().counts())).isEqualTo(2);
    assertThat(begun).hasValue(2);
  }

  /** The age counts from the end: a count of two minutes would otherwise be due again the moment it is done. */
  @Test
  void aLongCountIsNotDueAgainWhenItEnds() throws Exception {
    Instant start = clock.instant();
    counts.current();
    untilBegun(1);
    clock.move(Duration.ofMinutes(2));
    finish();
    clock.move(StatusCounts.COUNTS_FOR.minusSeconds(1));
    StatusCounts.Current c = counts.current();
    assertThat(c.counting()).isFalse();
    assertThat(c.counts().asOf()).isEqualTo(start);
    assertThat(begun).hasValue(1);
  }

  @Test
  void freshWaitsForCountsBegunAfterItAsked() throws Exception {
    counts.current();
    untilBegun(1);
    clock.move(Duration.ofSeconds(1));
    CompletableFuture<StatusCounts.Counts> fresh = CompletableFuture.supplyAsync(counts::fresh);
    Thread.sleep(100);
    go.release(); // the one before it: not good enough
    untilBegun(2);
    assertThat(fresh).isNotDone();
    go.release();
    assertThat(counted(fresh.get(10, TimeUnit.SECONDS))).isEqualTo(2);
  }

  @Test
  void aFailureKeepsTheLastCountsAndIsNotRepeatedAtOnce() throws Exception {
    counts.current();
    finish();
    clock.move(StatusCounts.COUNTS_FOR);
    fails = true;
    assertThat(counts.current().counting()).isTrue();
    finish();
    StatusCounts.Current c = counts.current();
    assertThat(c.counting()).isFalse();
    assertThat(counted(c.counts())).isEqualTo(1);
    assertThat(begun).hasValue(2);
    // who asks for fresh ones is told
    go.release();
    assertThatThrownBy(counts::fresh).isInstanceOf(IllegalStateException.class).hasMessage("no database");
    fails = false;
    go.release();
    assertThat(counted(counts.fresh())).isEqualTo(4);
  }

  private static final class MovedClock extends Clock {
    private volatile Instant now = Instant.parse("2026-12-27T12:00:00Z");

    void move(Duration d) {
      now = now.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
