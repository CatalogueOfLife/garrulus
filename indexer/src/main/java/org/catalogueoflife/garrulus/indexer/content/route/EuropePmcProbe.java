package org.catalogueoflife.garrulus.indexer.content.route;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import org.catalogueoflife.garrulus.indexer.content.ResolveContentHandler;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClient;
import org.catalogueoflife.garrulus.indexer.link.DoiBatching;
import org.catalogueoflife.garrulus.indexer.task.Interruptible;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeMapper;
import org.catalogueoflife.garrulus.store.content.EuropePmcProbeRow;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkUpsert;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * What Europe PMC knows about a work's DOI (its PMCID and PMID, whether that PMCID is open access, its abstract), asked
 * in batches: the Europe PMC route, the PMC route and the abstract top-up of {@code RESOLVE_CONTENT} all read it, and a
 * work whose DOI was not asked recently is asked together with the DOIs of the next queued {@code RESOLVE_CONTENT}
 * tasks ({@value #BATCH} DOIs, {@code DOI:"a" OR DOI:"b"}, {@code resultType=core}; in quotes Europe PMC takes old DOIs
 * with brackets or angle signs as well). So Europe PMC (www.ebi.ac.uk,
 * spaced 200 ms) gets about one search per {@value #BATCH} works instead of one or two per work, at the same spacing.
 *
 * <p>Answers are kept in {@code europepmc_probe} for {@code garrulus.content.europepmc-probe.ttl} (3 days, shorter than
 * the first content re-check at 7 days, so a re-check asks again) and purged daily. A miss is kept only when its search
 * was answered in full (a page cut at {@value #PAGE} records keeps no miss: those DOIs are asked again). The abstract is
 * kept only for a work that had none when it was asked: only the top-up reads it. One batch is asked at a time (the
 * indexer is one process): a worker waiting for it usually finds its DOI answered. A failure propagates as the single
 * search did before. Without a store (tests, tools) every probe is one search for the DOI alone.
 */
@Component
public class EuropePmcProbe {

  /** An answer can take seconds for 20 DOIs and for 50 alike, so many of them share it (ADR-0012). */
  static final int BATCH = 50;
  /** A batch takes no more DOIs once they have this many characters: the search is a GET, its URL must stay short. */
  static final int MAX_DOI_CHARS = 3000;
  static final int PAGE = 100;
  /**
   * Queued tasks looked at for DOIs to ask along: this many after those a claim picks from
   * ({@code garrulus.indexer.spread-scan}). A claim takes turns by publisher among them, so a work of a publisher with few
   * tasks is claimed as soon as it comes into that range: it must be asked along before, or it is asked alone.
   */
  public static final int AHEAD = 1000;
  /** Tasks due this far ahead are asked along (a deferred task is not). */
  public static final Duration HORIZON = Duration.ofMinutes(10);
  private static final Logger LOG = LoggerFactory.getLogger(EuropePmcProbe.class);

  /** Europe PMC's answer for one DOI; {@code found} false: no record. */
  public record Answer(boolean found, @Nullable String pmcid, @Nullable String pmid, boolean openAccess,
      @Nullable String abstractHtml) {
    public static final Answer NONE = new Answer(false, null, null, false, null);
  }

  /** A DOI to ask and whether its work lacks an abstract (keep Europe PMC's then). */
  private record Asked(String key, String doi, boolean lacksAbstract) {
  }

  private final EuropePmcSearchClient client;
  private final @Nullable EuropePmcProbeMapper store;
  private final Clock clock;
  private final Duration ttl;
  private final int scan;
  private final ReentrantLock lock = new ReentrantLock();

  /** Without a store: every probe is one search for the DOI alone. */
  public EuropePmcProbe(PoliteHttp http, String baseUrl) {
    this(http, baseUrl, null, Clock.systemUTC(), Duration.ofDays(3), 0);
  }

  @Autowired
  public EuropePmcProbe(PoliteHttp http,
      @Value("${garrulus.europepmc.base-url:https://www.ebi.ac.uk/europepmc/webservices}") String baseUrl,
      @Nullable EuropePmcProbeMapper store, Clock clock,
      @Value("${garrulus.content.europepmc-probe.ttl:3d}") Duration ttl,
      @Value("${garrulus.indexer.spread-scan:2000}") int spreadScan) {
    this.client = new EuropePmcSearchClient(http, baseUrl);
    this.store = store;
    this.clock = clock;
    this.ttl = ttl;
    this.scan = spreadScan + AHEAD;
  }

  /** Europe PMC's answer for the work's DOI ({@link Answer#NONE} without one). */
  public Answer probe(Work w) {
    if (w.doi() == null || w.doi().isBlank()) return Answer.NONE;
    Asked me = new Asked(DoiBatching.key(w.doi()), w.doi().strip(), !WorkUpsert.hasNonFeedAbstract(w));
    if (store == null) return ask(List.of(me)).getOrDefault(me.key(), Answer.NONE);
    Instant since = clock.instant().minus(ttl);
    EuropePmcProbeRow row = store.get(me.key(), since);
    if (row != null) return answer(row);
    Interruptible.lock(lock, "the Europe PMC search of another task");
    try {
      row = store.get(me.key(), since); // a batch asked while this worker waited may have had it
      if (row != null) return answer(row);
      Map<String, Asked> batch = new LinkedHashMap<>();
      batch.put(me.key(), me);
      if (DoiBatching.quotable(me.doi())) {
        int chars = me.doi().length();
        for (EuropePmcProbeMapper.Upcoming u : store.upcoming(ResolveContentHandler.TYPE,
            clock.instant().plus(HORIZON), since, scan, BATCH * 2)) {
          if (batch.size() >= BATCH) break;
          String d = u.doi().strip();
          if (!DoiBatching.quotable(d) || chars + d.length() > MAX_DOI_CHARS) continue;
          if (batch.putIfAbsent(DoiBatching.key(d), new Asked(DoiBatching.key(d), d, !u.hasAbstract())) == null) {
            chars += d.length();
          }
        }
      }
      Map<String, Answer> got = ask(List.copyOf(batch.values()));
      Answer a = got.get(me.key());
      if (a == null && batch.size() > 1) a = ask(List.of(me)).get(me.key()); // its batch's page was cut
      return a == null ? Answer.NONE : a;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Asks Europe PMC for the DOIs and stores the answers. The returned map has an answer for every DOI whose search was
   * answered in full (a miss as {@link Answer#NONE}) and for every DOI found on a cut page.
   */
  private Map<String, Answer> ask(List<Asked> asked) {
    Set<String> complete = new HashSet<>();
    Map<String, Fold> folds = new HashMap<>();
    List<List<JsonNode>> pages = DoiBatching.eachQuoted(asked.stream().map(Asked::doi).toList(), dois -> {
      EuropePmcSearchClient.EpmcPage p = client.core(query(dois), PAGE);
      if (p.hitCount() <= p.results().size()) dois.forEach(d -> complete.add(DoiBatching.key(d)));
      return p.results();
    });
    for (List<JsonNode> rows : pages) {
      for (JsonNode r : rows) {
        String doi = r.path("doi").asString("").strip();
        if (!doi.isEmpty()) folds.computeIfAbsent(DoiBatching.key(doi), k -> new Fold()).add(r);
      }
    }
    Map<String, Answer> out = new HashMap<>();
    for (Asked a : asked) {
      Fold f = folds.get(a.key());
      Answer answer = f != null ? f.answer() : complete.contains(a.key()) ? Answer.NONE : null;
      if (answer == null) continue;
      out.put(a.key(), answer);
      if (store != null) {
        store.upsert(new EuropePmcProbeRow(a.key(), answer.found(), answer.pmcid(), answer.pmid(),
            answer.openAccess(), a.lacksAbstract() ? answer.abstractHtml() : null, null));
      }
    }
    return out;
  }

  static String query(List<String> dois) {
    return String.join(" OR ", dois.stream().map(d -> "DOI:\"" + d + "\"").toList());
  }

  private static Answer answer(EuropePmcProbeRow row) {
    return new Answer(row.found(), row.pmcid(), row.pmid(), row.openAccess(), row.abstractHtml());
  }

  /**
   * The records Europe PMC has for one DOI (a MEDLINE record, its PMC copy, a preprint): the PMCID of an open access
   * record if there is one, else any PMCID; any PMID; the first abstract.
   */
  private static final class Fold {
    private @Nullable String pmcid;
    private @Nullable String openPmcid;
    private @Nullable String pmid;
    private @Nullable String abstractHtml;

    void add(JsonNode r) {
      String id = PmcidResolver.normalise(r.path("pmcid").asString(""));
      if (pmcid == null) pmcid = id;
      if (openPmcid == null && id != null && "Y".equals(r.path("isOpenAccess").asString(""))) openPmcid = id;
      String p = r.path("pmid").asString("").strip();
      if (pmid == null && !p.isEmpty()) pmid = p;
      String abs = r.path("abstractText").asString("").strip();
      if (abstractHtml == null && !abs.isEmpty()) abstractHtml = abs;
    }

    Answer answer() {
      return new Answer(true, openPmcid != null ? openPmcid : pmcid, pmid, openPmcid != null, abstractHtml);
    }
  }

  /** Daily: forgets the answers older than the TTL. */
  @Scheduled(cron = "${garrulus.content.europepmc-probe.purge-cron:0 40 5 * * *}", zone = "UTC")
  void purge() {
    if (store == null) return;
    int n = store.purgeBefore(clock.instant().minus(ttl));
    if (n > 0) LOG.info("Purged {} Europe PMC answers older than {}", n, ttl);
  }
}
