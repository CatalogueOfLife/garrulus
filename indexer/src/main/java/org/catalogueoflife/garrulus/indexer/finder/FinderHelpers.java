package org.catalogueoflife.garrulus.indexer.finder;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.locks.ReentrantLock;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.remote.FinderBusyException;
import org.catalogueoflife.garrulus.finder.remote.FinderMismatchException;
import org.catalogueoflife.garrulus.finder.remote.RemoteNameFinder;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Finder services on other machines that take long documents off the in-process finder ({@code garrulus.finder.helpers},
 * {@code URL=calls,...}; blank = none; ADR-0018). A helper only ever saves time: whatever it does not answer is found in
 * process within the same task, so a machine that is switched off costs no attempt and defers nothing.
 *
 * <p>A document goes to the first helper with a free place that is known to be the same finder. That is checked on first
 * use, after a rest and after a minute without an answer, with a short text both have to read alike: the version, the
 * configHash and the dictionary key say which finder it is meant to be, the text shows another gnfinder or another build.
 * Every call names the expected finder again (409 otherwise) and so does every answer. A helper that fails, times out or
 * is another finder rests for five minutes; changes of its state are logged.
 */
@Component
public class FinderHelpers {

  private static final Logger LOG = LoggerFactory.getLogger(FinderHelpers.class);
  static final Duration REST = Duration.ofMinutes(5);
  /** A helper that answered this recently is not checked again before a call. */
  static final Duration FRESH = Duration.ofMinutes(1);
  /** The check is a few lines of text: a machine that sleeps holds a document up for no longer than this. */
  static final Duration CHECK_TIMEOUT = Duration.ofSeconds(5);
  static final Document CHECK = new Document("helper-check", "en", List.of(
      block("b1", BlockType.TITLE, "A new species of Carabus Linnaeus, 1758 (Coleoptera: Carabidae) from Mexico"),
      block("b2", BlockType.PARAGRAPH, "Carabus exemplaris Smith & Müller, sp. nov. is described near C. auratus and "
          + "Carabus (Archicarabus) nemoralis O. F. Müller, 1764. Its larvae feed on Lumbricus terrestris L. under Quercus "
          + "robur subsp. pedunculiflora; Escherichia coli and Bacillus sp. were isolated in Paris by Sousa and Morus."),
      block("b3", BlockType.REFERENCE, "Darwin C (1859) On Panthera leo and Homo sapiens. Aves 3: 1-20.")), Map.of());
  private static final FinderOptions CHECK_OPTIONS = new FinderOptions(true, null);

  private static final class Helper {
    final String url;
    final RemoteNameFinder finder;
    final Semaphore places;
    /** Held by the one call that checks the helper; the others meanwhile run in process. */
    final ReentrantLock checking = new ReentrantLock();
    volatile @Nullable FinderInfo checked;
    volatile Instant lastAnswer = Instant.MIN;
    volatile Instant restUntil = Instant.MIN;
    private String state = "";

    Helper(String url, int calls, HttpClient http, String token) {
      this.url = url;
      this.finder = new RemoteNameFinder(URI.create(url), http, token);
      this.places = new Semaphore(calls);
    }

    /** Logs a state that differs from the last one, so a machine that is off all night is one line. */
    synchronized void state(boolean ok, String now) {
      if (now.equals(state)) return;
      state = now;
      if (ok) LOG.info("Finder helper {}: {}", url, now);
      else LOG.warn("Finder helper {} is not used, next try in {} minutes: {}", url, REST.toMinutes(), now);
    }
  }

  private record Reading(FinderInfo info, Object names) {}

  private final List<Helper> helpers = new ArrayList<>();
  private final int minChars;
  private final Duration timeout;
  private final Clock clock;
  /** What the in-process finder reads in {@link #CHECK}. */
  private volatile @Nullable Reading mine;

  /**
   * @param url {@code garrulus.finder.url}: with a remote finder there is no in-process one to compare or fall back to,
   *     and the helpers are ignored
   * @param minChars shorter documents are found in process: the round trip costs as much as they do
   * @param timeout the longest a document may take there, the transfer included
   */
  @Autowired
  public FinderHelpers(@Value("${garrulus.finder.helpers:}") String spec, @Value("${garrulus.finder.url:}") String url,
      @Value("${garrulus.finder.token:}") String token, @Value("${garrulus.finder.helper-min-chars:20000}") int minChars,
      @Value("${garrulus.finder.helper-timeout:1m}") Duration timeout, Clock clock) {
    this.minChars = minChars;
    this.timeout = timeout;
    this.clock = clock;
    if (spec.isBlank()) return;
    if (!url.isBlank()) {
      LOG.warn("garrulus.finder.helpers is ignored: garrulus.finder.url sends every document to a finder service");
      return;
    }
    HttpClient http = HttpClient.newBuilder().connectTimeout(CHECK_TIMEOUT).build();
    parse(spec).forEach((u, calls) -> helpers.add(new Helper(u, calls, http, token)));
    LOG.info("Finder helpers for documents of {} characters and more: {}", minChars, spec);
  }

  /** {@code URL=calls,URL=calls}. */
  static Map<String, Integer> parse(String spec) {
    Map<String, Integer> out = new LinkedHashMap<>();
    for (String part : spec.split(",")) {
      if (part.isBlank()) continue;
      int eq = part.lastIndexOf('=');
      String u = eq < 0 ? "" : part.substring(0, eq).strip();
      String n = part.substring(eq + 1).strip();
      if (!u.matches("https?://[^/\\s]+\\S*") || !n.matches("[1-9]\\d{0,3}")) {
        throw new IllegalArgumentException("garrulus.finder.helpers entries look like http://host:port=calls: " + part);
      }
      out.put(u, Integer.parseInt(n));
    }
    return out;
  }

  /** The names a helper found in the document, or null: then the caller asks {@code local}, the in-process finder. */
  public @Nullable FinderResult find(NameFinder local, Document doc, FinderOptions options) {
    if (helpers.isEmpty() || doc.blocks().stream().mapToLong(b -> b.text().length()).sum() < minChars) return null;
    FinderInfo expected = local.info();
    for (Helper h : helpers) {
      if (!h.places.tryAcquire()) continue;
      try {
        if (!usable(h, local, expected)) continue;
        FinderResult r = h.finder.find(doc, options, expected, timeout);
        same(expected, r.info());
        h.lastAnswer = clock.instant();
        return r;
      } catch (FinderBusyException e) {
        LOG.debug("Finder helper {} is busy", h.url);
      } catch (RuntimeException e) {
        rest(h, e);
        return null; // one wait per document
      } finally {
        h.places.release();
      }
    }
    return null;
  }

  private boolean usable(Helper h, NameFinder local, FinderInfo expected) {
    Instant now = clock.instant();
    if (now.isBefore(h.restUntil)) return false;
    if (expected.equals(h.checked) && now.isBefore(h.lastAnswer.plus(FRESH))) return true;
    if (!h.checking.tryLock()) return false;
    try {
      Object names = readInProcess(local, expected);
      if (names == null) return false;
      FinderResult r = h.finder.find(CHECK, CHECK_OPTIONS, expected, CHECK_TIMEOUT);
      same(expected, r.info());
      if (!names.equals(names(r))) {
        throw new FinderMismatchException("it reads the check text differently: another gnfinder version or another build");
      }
      h.checked = expected;
      h.lastAnswer = clock.instant();
      h.state(true, "in use, " + expected);
      return true;
    } finally {
      h.checking.unlock();
    }
  }

  /** What the in-process finder reads in the check text; null if it cannot say, which is no fault of a helper. */
  private @Nullable Object readInProcess(NameFinder local, FinderInfo expected) {
    Reading r = mine;
    if (r == null || !r.info().equals(expected)) {
      FinderResult result;
      try {
        result = local.find(CHECK, CHECK_OPTIONS);
      } catch (RuntimeException e) {
        LOG.debug("No check of the finder helpers: the in-process finder failed", e);
        return null;
      }
      if (!result.info().equals(expected)) return null; // the dictionary was exchanged just now
      mine = r = new Reading(expected, names(result));
    }
    return r.names();
  }

  private static void same(FinderInfo expected, FinderInfo info) {
    if (!expected.equals(info)) throw new FinderMismatchException("it is " + info + ", expected " + expected);
  }

  private void rest(Helper h, RuntimeException e) {
    h.checked = null;
    h.restUntil = clock.instant().plus(REST);
    h.state(false, String.valueOf(e.getMessage()));
  }

  /** The result without its diagnostics (times), numbers to 6 decimals: gnfinder's odds differ in the last digit from call to call. */
  private static Object names(FinderResult r) {
    Map<?, ?> m = FinderJson.mapper().convertValue(
        new FinderResult(r.info(), r.mentions(), r.acts(), r.contexts(), r.rejected(), null), Map.class);
    return rounded(m);
  }

  private static Object rounded(Object o) {
    if (o instanceof Map<?, ?> m) {
      Map<Object, Object> out = new LinkedHashMap<>();
      m.forEach((k, v) -> out.put(k, rounded(v)));
      return out;
    }
    if (o instanceof List<?> l) {
      // the generators of a mention are a set: their order means nothing
      return l.stream().allMatch(String.class::isInstance) ? l.stream().sorted().toList()
          : l.stream().map(FinderHelpers::rounded).toList();
    }
    return o instanceof Double d ? (Object) Math.round(d * 1e6) : o;
  }

  private static Block block(String id, BlockType type, String text) {
    return new Block(id, type, 0, text, List.of(), List.of());
  }
}
