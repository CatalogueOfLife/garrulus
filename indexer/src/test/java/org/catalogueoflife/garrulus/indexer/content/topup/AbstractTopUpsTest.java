package org.catalogueoflife.garrulus.indexer.content.topup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.lang.LanguageService;
import org.catalogueoflife.garrulus.indexer.lang.ParallelTexts;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
import org.catalogueoflife.garrulus.store.lang.WorkTextMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/** A feed's abstract (often a teaser) is not an abstract the top-ups must leave alone. */
class AbstractTopUpsTest {

  private final WorkMapper works = mock(WorkMapper.class);
  private final TextLookupMapper lookups = mock(TextLookupMapper.class);
  private final AtomicInteger asked = new AtomicInteger();

  private static Work work(@Nullable String text, @Nullable String jats, @Nullable String jatsSource) {
    return new Work(7L, null, "10.1234/x", 1L, "T", null, null, null, null, null, null, "article", null, null, null,
        null, text, text == null ? null : "OPENALEX", null, null, null, null, null, null, null, null, jats, null, null,
        null, "FEED", jatsSource, null);
  }

  private AbstractTopUps chain() {
    return chain(false);
  }

  /** {@code cut}: the task's time limit cuts the request off. */
  private AbstractTopUps chain(boolean cut) {
    AbstractTopUp service = new AbstractTopUp() {
      public String service() {
        return "EUROPEPMC";
      }

      public boolean enabled() {
        return true;
      }

      public boolean applies(Work w, @Nullable Source s) {
        return true;
      }

      public Optional<TopUpResult> fetch(Work w, @Nullable Source s) {
        asked.incrementAndGet();
        if (cut) {
          Thread.currentThread().interrupt();
          throw new HttpProblem(URI.create("https://a.example/x"), 0, false, "Interrupted", null);
        }
        return Optional.of(new TopUpResult("The real abstract from Europe PMC.", null, "en", "EUROPEPMC", List.of(), null));
      }
    };
    PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
    when(tm.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    ParallelTexts parallel = mock(ParallelTexts.class);
    when(parallel.of(any(), any(), any(), any(), any())).thenReturn(List.of());
    return new AbstractTopUps(List.of(service), works, lookups, mock(WorkTextMapper.class), parallel,
        mock(LanguageService.class), new TransactionTemplate(tm),
        Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC));
  }

  @Test
  void aWorkWithOnlyAFeedAbstractIsAskedAndItIsReplaced() {
    Work feedOnly = work(null, "<jats:p>A teaser …</jats:p>", "FEED");
    Work after = work("The real abstract from Europe PMC.", null, null);
    when(works.get(7L)).thenReturn(feedOnly, after);
    when(works.fillAbstract(eq(7L), eq("The real abstract from Europe PMC."), eq(null), eq("EUROPEPMC"))).thenReturn(1);

    var r = chain().run(feedOnly, null, false);

    assertThat(asked.get()).isEqualTo(1);
    assertThat(r.changed()).isTrue();
    verify(works).fillAbstract(7L, "The real abstract from Europe PMC.", null, "EUROPEPMC");
  }

  @Test
  void aRequestCutOffByTheTaskLimitIsNoAnswer() {
    try {
      assertThatThrownBy(() -> chain(true).run(work(null, null, null), null, false))
          .hasMessage("Interrupted while asking EUROPEPMC about work 7");
    } finally {
      Thread.interrupted();
    }
    verify(lookups, never()).record(anyLong(), any(), anyBoolean()); // else not asked again for 180 days
  }

  @Test
  void otherAbstractsAreLeftAlone() {
    for (Work w : new Work[] {work("An OpenAlex abstract.", null, null), work(null, "<jats:p>OAI</jats:p>", "OAI"),
        work("An OpenAlex abstract.", "<jats:p>A teaser …</jats:p>", "FEED")}) {
      assertThat(chain().run(w, null, false).changed()).isFalse();
    }
    assertThat(asked.get()).isZero();
    verify(works, never()).fillAbstract(anyLong(), any(), any(), anyString());
  }
}
