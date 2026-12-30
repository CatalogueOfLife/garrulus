package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.doc.TeiConverter;
import org.catalogueoflife.garrulus.indexer.content.ContentRoute;
import org.catalogueoflife.garrulus.indexer.content.FetchedContent;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.indexer.content.route.AbstractRoute;
import org.catalogueoflife.garrulus.indexer.content.route.OpenAlexTeiRoute;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.http.CrawlPolicy;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HostBusy;
import org.catalogueoflife.garrulus.indexer.http.ChallengeRefused;
import org.catalogueoflife.garrulus.indexer.http.HostRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.ResponseTooLarge;
import org.catalogueoflife.garrulus.indexer.http.SitePaused;
import org.catalogueoflife.garrulus.indexer.http.TdmRep;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdf;
import org.catalogueoflife.garrulus.store.content.WorkPdfLink;
import org.catalogueoflife.garrulus.store.content.WorkPdfMapper;
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.notice.AdminNoticeMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Route {@code PDF}: the article PDF, read by the local GROBID. After every structured route (JATS, TEI, Europe PMC,
 * OAI JATS, Pensoft and the paid OpenAlex TEI, {@code @Order(5)}) and before the institutional route. Free only; off
 * without a GROBID URL ({@code garrulus.content.pdf.grobid-url}) or with {@code garrulus.content.pdf.enabled=false}.
 *
 * <p><b>Stored copies first.</b> A work with a {@code work_pdf} row whose file is in the {@link PdfStore} never
 * downloads it again. Its TEI is the one of the current GROBID version when kept, else the newest kept of an older
 * version: a new GROBID version re-runs nothing by itself (that is {@code PDF_REGROBID}). GROBID reads a stored PDF only
 * when it has no TEI at all (GROBID was down when it was fetched), and not again once that GROBID version could not read
 * it (an {@code .unreadable} marker). A file that is gone is no error: the work goes to its candidates only when the PDF
 * was open (a repair); a closed PDF that is gone (the {@code pdf-closed} tree deleted, an emergency removal) is never
 * fetched again, from no candidate and not through the fallback: the work keeps its TEI and names as derived data.
 *
 * <p><b>Candidates</b> ({@code work_pdf_link}), skipping those tried within 30 days (an outcome {@code DOWN} is tried
 * again), ranked: an open licence (the candidate's, else the work's) first, then repository copies, then the rest, the
 * landing-page fallback's ({@code LANDING}) last. Per candidate, with its outcome recorded:
 * <ul>
 *   <li>an excluded host ({@code EXCLUDED_HOST}: {@code garrulus.discovery.feeds.exclude-hosts}, default
 *       {@code zobodat.at}, which {@code garrulus.zobodat.enabled} lifts; no other) is not asked at all, nor is a
 *       redirect hop onto one, and asked again once it is no longer excluded;</li>
 *   <li>a host skipped after {@code host-refusals} refusals in a row ({@code HOST_SKIPPED}) or with a TDM reservation
 *       ({@code TDM_RESERVED}) is not asked at all, neither as the candidate's host nor as a redirect target (that hop
 *       is not sent);</li>
 *   <li>the day's cap spent ({@code daily-cap}, {@code api_usage} {@code PDF}; for the history and the
 *       catch-up {@code backfill-daily-cap}, {@code PDF_BACKFILL}; for a host in {@code host-daily-caps} its own cap,
 *       {@code PDF_HOST:<key>}, instead of those two; downloads only): the candidate is {@code CAPPED}, nothing is
 *       asked and the task goes on ({@code PDF_PENDING} asks it again a day later); a spent landing-page cap ends the
 *       route without full text;</li>
 *   <li>the host's turn too far away ({@code BUSY}): its in-flight slot not free within 3 seconds (see {@code
 *       garrulus.http.max-in-flight}), or another request already waiting for its spacing (the turn neither within 3
 *       seconds nor within one interval): nothing is sent, no cap spent, no refusal. When no other candidate had the text,
 *       the route throws a {@link ServiceOutageException} ({@link #HOST_BUSY}) that says when the host may have a turn,
 *       and {@code RESOLVE_CONTENT} asks again then;</li>
 *   <li>one {@link PoliteHttp#get(URI, Map, long)} under the crawling policy: robots.txt ({@code ROBOTS}) and
 *       {@code search=no} ({@code SEARCH_OPT_OUT}) refuse it; a body over {@code max-bytes} is {@code TOO_LARGE};</li>
 *   <li>a TDM reservation seen on the answer (header, start or final URL): the bytes are dropped
 *       ({@code TDM_RESERVED});</li>
 *   <li>anything but a 2xx {@code application/pdf} or a body starting {@code %PDF-} is {@code NOT_PDF}; a 400, 401, 403,
 *       429 or a 2xx HTML page (login, bot challenge) also counts as a refusal of the host (a 404 does not);</li>
 *   <li>a host that is down (5xx, no answer, robots.txt unreadable) is {@code DOWN} and counts no refusal; when every
 *       candidate asked was down the route throws {@link ServiceOutageException} ({@link #HOSTS_DOWN}, 30 minutes);</li>
 *   <li>GROBID is asked for its version (cached an hour) before any download or landing-page read: GROBID down is
 *       {@link ServiceOutageException} ("GROBID", 30 minutes) and nothing is fetched;</li>
 *   <li>the download, headers and body, must end within {@code download-timeout} ({@code DOWN} otherwise);</li>
 *   <li>else the PDF is stored (the open tree only when both the candidate's licence, else the work's, and the work's
 *       own are open; else closed), a {@code work_pdf} row written (with the
 *       URL that served it), the candidate {@code STORED}; GROBID reads it and its TEI is stored ({@code OK}): an
 *       unreadable PDF ({@code UNREADABLE}, GROBID 500/204 or not done within {@code grobid-timeout}, marked for that
 *       version) or a TEI without body text ({@code NO_TEXT}) keeps the PDF and goes on to the next candidate; GROBID
 *       down after the download is {@link ServiceOutageException} ("GROBID", 30 minutes), the candidate left
 *       {@code STORED} and the stored copy converted by a later run.</li>
 * </ul>
 * With {@code max-store-bytes} set and reached the route asks nothing and defers ({@code "PDF store full"}, one day;
 * one admin notice {@code PDF_STORE_FULL} a day).
 *
 * <p><b>The history</b> (works of origin {@code BACKFILL}) does not wait for its PDFs: {@code RESOLVE_CONTENT} takes only
 * a stored PDF whose TEI is kept, downloads nothing and asks GROBID nothing (unless it re-fetches a full text that is
 * gone). {@code PDF_PENDING} queues such works, and those of any origin it takes up again, for {@code PDF_FETCH}
 * ({@link #download}: the candidates as above up to the first PDF stored, no GROBID needed, downloads counted as
 * {@code PDF_BACKFILL} whatever the origin, so that they never use up the new articles' cap) and {@code PDF_READ}
 * ({@link #read}: the stored PDFs, by GROBID when no TEI is kept).
 *
 * <p>The answer is {@code FetchedContent("PDF", "TEI", tei, …)}: {@code RESOLVE_CONTENT} keeps the TEI and the document
 * as blobs for an open licence and spools the document otherwise. The PDF itself lives only in the PDF trees.
 */
@Component
@Order(5)
public class PdfRoute implements ContentRoute {

  public static final String ROUTE = "PDF";
  /** The {@code api_usage} service of the daily cap of works not of origin {@code BACKFILL}. */
  public static final String USAGE = "PDF";
  /** The {@code api_usage} service of the daily cap of the history and the catch-up: BACKFILL works, {@code PDF_FETCH}. */
  public static final String BACKFILL_USAGE = "PDF_BACKFILL";
  /** Not asked: the day's cap was spent. Asked again by {@code PDF_PENDING} a day later. */
  public static final String CAPPED = "CAPPED";
  /**
   * Not asked: the host is excluded ({@code garrulus.discovery.feeds.exclude-hosts}, {@code zobodat.at} by default; for
   * zobodat.at until {@code garrulus.zobodat.enabled}). Asked again when the exclusion no longer applies to the host.
   */
  public static final String EXCLUDED_HOST = "EXCLUDED_HOST";
  /**
   * Not asked: the host's turn was too far away ({@link HostBusy}: its in-flight slot not free within {@link
   * #SLOT_WAIT}, or another request waiting for its spacing). No failure and no refusal; asked again when it may have
   * a turn, and by {@code PDF_PENDING} a day later.
   */
  public static final String BUSY = "BUSY";
  /** The {@link ServiceOutageException#service} of a run that left a candidate {@code BUSY}: {@code retryAt} is its turn. */
  public static final String HOST_BUSY = "PDF host busy";
  /** The {@link ServiceOutageException#service} of a run whose candidates were all {@code DOWN}. */
  public static final String HOSTS_DOWN = "PDF hosts";
  /** The {@code api_usage} prefix of a host with a daily cap of its own ({@code host-daily-caps}): {@code PDF_HOST:<key>}. */
  public static final String HOST_USAGE = "PDF_HOST:";
  public static final String OK = "OK";
  /** Downloaded and stored, not converted yet ({@code PDF_READ} is to come, or GROBID went down): converted later. */
  public static final String STORED = "STORED";
  /** Its stored PDF is no longer there (removed by hand, or its host reserved TDM): {@code PDF_PENDING} passes it over. */
  public static final String LOST = "LOST";
  public static final String NOT_PDF = "NOT_PDF";
  public static final String TDM_RESERVED = "TDM_RESERVED";
  public static final String DOWN = "DOWN";
  public static final String HOST_SKIPPED = "HOST_SKIPPED";
  public static final String TOO_LARGE = "TOO_LARGE";
  public static final String FAILED = "FAILED";
  public static final String UNREADABLE = "UNREADABLE";
  public static final String NO_TEXT = "NO_TEXT";
  /** The origin of a candidate the landing-page fallback found: tried last. */
  public static final String LANDING = "LANDING";
  /**
   * How long a download waits for the host's in-flight slot, and for its spacing (or one interval, when that is longer),
   * before the candidate is {@code BUSY}: one worker at most waits for a slow host, the others go on.
   */
  static final Duration SLOT_WAIT = Duration.ofSeconds(3);
  /** The least time before a busy host is asked again. */
  static final Duration MIN_BUSY_DELAY = Duration.ofMinutes(1);
  static final Duration TRIED_WITHIN = Duration.ofDays(30);
  static final Duration HOST_SKIP = Duration.ofDays(30);
  static final Duration OUTAGE_DELAY = Duration.ofMinutes(30);
  static final Duration STORE_FULL_DELAY = Duration.ofDays(1);
  /** How long the summed-up size of the store is trusted; the cap may be passed by what this time brings. */
  static final Duration STORE_SIZE_TTL = Duration.ofMinutes(1);
  static final Map<String, String> ACCEPT = Map.of("Accept", "application/pdf,*/*");
  private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
  private static final Logger LOG = LoggerFactory.getLogger(PdfRoute.class);

  private final PdfProperties props;
  private final PdfStore store;
  private final PoliteHttp http;
  private final TdmRep tdmRep;
  private final PdfLinkMapper links;
  private final WorkPdfMapper pdfs;
  private final CrawlHostMapper hosts;
  private final ApiUsageMapper usage;
  private final AdminNoticeMapper notices;
  private final ContentMapper contents;
  private final LicencePolicy policy;
  private final Clock clock;
  private final Predicate<String> isKnownWord;
  private final @Nullable PdfCandidateFallback fallback;
  private final @Nullable GrobidPdfClient grobid;
  private final ExcludedHosts excluded;
  private final ZobodatProperties zobodat;
  /** The size of the PDF trees as last summed up, and when; the sum reads all of {@code work_pdf}. */
  private record StoreSize(long bytes, Instant read) {
  }

  private volatile @Nullable StoreSize storeSize;
  /** GROBID's version request failed for good: the route is off until restart. */
  private volatile boolean grobidBroken;

  @Autowired
  public PdfRoute(PdfProperties props, PdfStore store, PoliteHttp http, TdmRep tdmRep, PdfLinkMapper links,
      WorkPdfMapper pdfs, CrawlHostMapper hosts, ApiUsageMapper usage, AdminNoticeMapper notices,
      ContentMapper contents, LicencePolicy policy, Clock clock, OpenAlexTeiRoute tei,
      ObjectProvider<PdfCandidateFallback> fallback, ServiceRegister register, ExcludedHosts excluded,
      ZobodatProperties zobodat) {
    this(props, store, http, tdmRep, links, pdfs, hosts, usage, notices, contents, policy, clock, tei.knownWords(),
        fallback.getIfAvailable(), register, excluded, zobodat);
  }

  public PdfRoute(PdfProperties props, PdfStore store, PoliteHttp http, TdmRep tdmRep, PdfLinkMapper links,
      WorkPdfMapper pdfs, CrawlHostMapper hosts, ApiUsageMapper usage, AdminNoticeMapper notices,
      ContentMapper contents, LicencePolicy policy, Clock clock, Predicate<String> isKnownWord,
      @Nullable PdfCandidateFallback fallback) {
    this(props, store, http, tdmRep, links, pdfs, hosts, usage, notices, contents, policy, clock, isKnownWord, fallback,
        ServiceRegister.NONE);
  }

  /** {@code register}: GROBID's requests report to it (fail fast while it is held down). */
  public PdfRoute(PdfProperties props, PdfStore store, PoliteHttp http, TdmRep tdmRep, PdfLinkMapper links,
      WorkPdfMapper pdfs, CrawlHostMapper hosts, ApiUsageMapper usage, AdminNoticeMapper notices,
      ContentMapper contents, LicencePolicy policy, Clock clock, Predicate<String> isKnownWord,
      @Nullable PdfCandidateFallback fallback, ServiceRegister register) {
    this(props, store, http, tdmRep, links, pdfs, hosts, usage, notices, contents, policy, clock, isKnownWord, fallback,
        register, ExcludedHosts.of(), ZobodatProperties.OFF);
  }

  /**
   * {@code excluded}: hosts nothing is fetched from ({@code garrulus.discovery.feeds.exclude-hosts}), also as a
   * redirect hop; {@code zobodat}: its switch lifts the exclusion of zobodat.at and its subdomains only.
   */
  public PdfRoute(PdfProperties props, PdfStore store, PoliteHttp http, TdmRep tdmRep, PdfLinkMapper links,
      WorkPdfMapper pdfs, CrawlHostMapper hosts, ApiUsageMapper usage, AdminNoticeMapper notices,
      ContentMapper contents, LicencePolicy policy, Clock clock, Predicate<String> isKnownWord,
      @Nullable PdfCandidateFallback fallback, ServiceRegister register, ExcludedHosts excluded,
      ZobodatProperties zobodat) {
    this.excluded = excluded;
    this.zobodat = zobodat;
    this.props = props;
    this.store = store;
    this.http = http;
    this.tdmRep = tdmRep;
    this.links = links;
    this.pdfs = pdfs;
    this.hosts = hosts;
    this.usage = usage;
    this.notices = notices;
    this.contents = contents;
    this.policy = policy;
    this.clock = clock;
    this.isKnownWord = isKnownWord;
    this.fallback = fallback;
    this.grobid = props.active() ? new GrobidPdfClient(props.grobidUrl(), props.grobidTimeout(), register) : null;
    if (!props.enabled()) {
      LOG.info("PDF route switched off (garrulus.content.pdf.enabled)");
    } else if (grobid == null) {
      LOG.warn("PDF route off: no GROBID configured (GARRULUS_GROBID_URL); works keep their abstract level");
    } else {
      LOG.info("PDF route on, GROBID at {}", props.grobidUrl());
    }
  }

  @Override
  public String route() {
    return ROUTE;
  }

  @Override
  public boolean applies(Work w, @Nullable Source s) {
    return applies(w, s, false);
  }

  /**
   * A work with a stored PDF, a candidate or one the fallback may find; unless it is a re-fetch for reprocessing, not
   * a work that has a full text from another route. A work of the history only with a stored PDF.
   */
  @Override
  public boolean applies(Work w, @Nullable Source s, boolean reprocess) {
    if (!active() || w.id() == null) return false;
    long id = w.id();
    if (!reprocess && otherFullText(id)) return false;
    List<WorkPdf> stored = pdfs.forWork(id);
    if (stored.stream().anyMatch(p -> store.exists(p.sha256(), open(p)))) return true;
    if (!reprocess && history(w)) return false; // its candidates are PDF_FETCH's
    // a closed PDF removed by hand is never fetched again: the work keeps its TEI and names
    if (stored.stream().anyMatch(p -> !open(p))) return false;
    return links.hasCandidates(id) || fallback != null && fallback.applies(w);
  }

  /** The route is on: enabled, a GROBID URL, and GROBID did not turn out to be something else. */
  public boolean active() {
    return grobid != null && !grobidBroken;
  }

  /** A work of the history: its PDFs are fetched and read in tasks of their own. */
  private static boolean history(Work w) {
    return "BACKFILL".equals(w.origin());
  }

  /** The work has a full text from another route. */
  private boolean otherFullText(long workId) {
    return contents.listByWork(workId).stream()
        .anyMatch(c -> !AbstractRoute.ROUTE.equals(c.route()) && !ROUTE.equals(c.route()));
  }

  /** A work of the history with a candidate {@code PDF_FETCH} may still ask, or a stored PDF GROBID has not read. */
  @Override
  public boolean later(Work w) {
    if (!active() || w.id() == null || !history(w)) return false;
    List<WorkPdfLink> all = links.forWork(w.id());
    return all.stream().anyMatch(l -> STORED.equals(l.outcome())) || !due(all, Set.of()).isEmpty();
  }

  @Override
  public Optional<FetchedContent> fetch(Work w, @Nullable Source s) {
    return fetch(w, s, false);
  }

  @Override
  public Optional<FetchedContent> fetch(Work w, @Nullable Source s, boolean reprocess) {
    if (!active() || w.id() == null) return Optional.empty();
    if (!reprocess && history(w)) return kept(w);
    long id = w.id();

    // stored copies first: never downloaded again
    Set<String> storedUrls = new HashSet<>();
    boolean closedGone = false;
    for (WorkPdf p : pdfs.forWork(id)) {
      boolean open = open(p);
      if (!store.exists(p.sha256(), open)) {
        // removed by hand: an open one may be fetched again (repair), a closed one never
        if (!open) closedGone = true;
        continue;
      }
      storedUrls.add(p.url());
      Converted c = convert(w, p.sha256(), open, () -> store.get(p.sha256(), open).orElse(null), licence(w, p), p.url());
      if (c.content() != null) {
        // a candidate left STORED (GROBID was down after its download) is converted now
        links.forWork(id).stream().filter(l -> l.url().equals(p.url()) && STORED.equals(l.outcome()))
            .forEach(l -> links.setOutcome(id, l.url(), OK));
        return Optional.of(c.content());
      }
    }

    if (closedGone) {
      LOG.debug("Work {}: its closed PDF was removed, it is not fetched again", id);
      return Optional.empty();
    }

    // then the candidates
    List<WorkPdfLink> due = due(links.forWork(id), storedUrls);
    boolean useFallback = due.isEmpty() && fallback != null && fallback.applies(w);
    if (due.isEmpty() && !useFallback) return Optional.empty();
    checkStoreSize(); // a full store asks nothing, not even the fallback's landing page
    if (useFallback) {
      grobidUp(); // no landing page read while GROBID could not read its PDF
      try {
        due = due(fallback.find(w), storedUrls);
      } catch (BudgetExhaustedException e) {
        // the landing pages' cap is spent: no wait of the whole task, the RESOLVE_CONTENT rechecks come back to it
        LOG.debug("Work {}: landing-page cap spent", id);
        return Optional.empty();
      }
    }
    if (due.isEmpty()) return Optional.empty();
    int asked = 0;
    int down = 0;
    Duration busy = null; // the first turn a busy host may have
    for (WorkPdfLink c : rank(due, w)) {
      Attempt a = attempt(w, c, true);
      if (a.asked()) asked++;
      if (DOWN.equals(a.outcome())) down++;
      if (a.busy() != null && (busy == null || a.busy().compareTo(busy) < 0)) busy = a.busy();
      if (a.content() != null) return Optional.of(a.content());
    }
    if (busy != null) {
      throw new ServiceOutageException(HOST_BUSY, turn(busy));
    }
    if (asked > 0 && down == asked) {
      throw new ServiceOutageException(HOSTS_DOWN, clock.instant().plus(OUTAGE_DELAY));
    }
    return Optional.empty();
  }

  /** The full text of a stored PDF whose TEI is kept; nothing is downloaded and GROBID reads nothing. */
  private Optional<FetchedContent> kept(Work w) {
    String version = null;
    try {
      version = grobid.version();
    } catch (HttpProblem e) {
      if (!e.retryable()) misconfigured(e); // the newest TEI does as well
    }
    for (WorkPdf p : pdfs.forWork(w.id())) {
      boolean open = open(p);
      if (!store.exists(p.sha256(), open)) continue;
      Optional<byte[]> tei = keptTei(p.sha256(), open, version);
      if (tei.isEmpty()) continue;
      Converted c = converted(w, p.sha256(), tei.get(), licence(w, p), p.url());
      if (c.content() != null) return Optional.of(c.content());
    }
    return Optional.empty();
  }

  /**
   * What {@link #download} did: a PDF is stored for GROBID to read (now or earlier), or when the busy host of a candidate
   * may have a turn (null: none is waited for).
   */
  public record Download(boolean stored, @Nullable Instant busyUntil) {
  }

  /**
   * {@code PDF_FETCH}: asks the work's candidates in their order until one gives a PDF, stores it (the candidate is
   * {@code STORED}) and leaves the reading to {@link #read}. Nothing is asked while a stored PDF of the work waits for
   * GROBID, nor for a work that has a full text. GROBID may be down meanwhile. A candidate that is down or over a cap
   * keeps that outcome ({@code PDF_PENDING} takes the work up again a day later). A full store throws, as in
   * {@link #fetch(Work, Source)}.
   */
  public Download download(Work w) {
    Download nothing = new Download(false, null);
    if (!active() || w.id() == null || "FULLTEXT".equals(w.textLevel()) || otherFullText(w.id())) return nothing;
    long id = w.id();
    List<WorkPdfLink> all = links.forWork(id);
    Set<String> storedUrls = new HashSet<>();
    for (WorkPdf p : pdfs.forWork(id)) {
      if (store.exists(p.sha256(), open(p))) {
        storedUrls.add(p.url());
      } else if (!open(p)) {
        lost(id, all.stream().filter(PdfRoute::unanswered)); // a closed PDF removed by hand is never fetched again
        return nothing;
      }
    }
    // stored and not read; without an outcome when the task ended right after storing the file
    List<WorkPdfLink> unread = all.stream().filter(l -> l.outcome() == null ? storedUrls.contains(l.url())
        : STORED.equals(l.outcome())).toList();
    if (!unread.isEmpty() && !storedUrls.isEmpty()) {
      // tried now: should its PDF_READ fail for good, PDF_PENDING comes back to it in a day, not in an hour
      unread.forEach(l -> links.setOutcome(id, l.url(), STORED));
      return new Download(true, null);
    }
    lost(id, unread.stream());
    List<WorkPdfLink> due = due(all, storedUrls);
    if (due.isEmpty()) return nothing;
    checkStoreSize();
    Duration busy = null;
    for (WorkPdfLink c : rank(due, w)) {
      Attempt a = attempt(w, c, false);
      if (STORED.equals(a.outcome())) return new Download(true, null);
      if (a.busy() != null && (busy == null || a.busy().compareTo(busy) < 0)) busy = a.busy();
    }
    return new Download(false, busy == null ? null : turn(busy));
  }

  /** A candidate {@code PDF_PENDING} queues its work for, now or later. */
  private static boolean unanswered(WorkPdfLink l) {
    return l.outcome() == null || DOWN.equals(l.outcome()) || CAPPED.equals(l.outcome()) || BUSY.equals(l.outcome())
        || STORED.equals(l.outcome()) || EXCLUDED_HOST.equals(l.outcome());
  }

  private void lost(long workId, Stream<WorkPdfLink> candidates) {
    candidates.forEach(l -> links.setOutcome(workId, l.url(), LOST));
  }

  /** What {@link #read} found: a full text, or none; {@code more}: another candidate is still to be asked. */
  public record Reading(@Nullable FetchedContent content, boolean more) {
  }

  /**
   * {@code PDF_READ}: the full text of the work's stored PDFs, from the TEI kept or else by GROBID, whose TEI is then
   * kept; every one read gets its outcome ({@code OK}, {@code UNREADABLE}, {@code NO_TEXT}), and so does a candidate that
   * gave the same file from another address (it has no {@code work_pdf} row of its own). GROBID down is a
   * {@link ServiceOutageException}. Nothing for a work that has a full text from another route meanwhile.
   */
  public Reading read(Work w) {
    if (!active() || w.id() == null || otherFullText(w.id())) return new Reading(null, false);
    long id = w.id();
    Set<String> storedUrls = new HashSet<>();
    Converted last = null;
    for (WorkPdf p : pdfs.forWork(id)) {
      boolean open = open(p);
      if (!store.exists(p.sha256(), open)) {
        if (!open) return new Reading(null, false); // removed by hand: as in download
        continue;
      }
      storedUrls.add(p.url());
      Converted c = convert(w, p.sha256(), open, () -> store.get(p.sha256(), open).orElse(null), licence(w, p), p.url());
      links.setOutcome(id, p.url(), c.outcome());
      last = c;
      if (c.content() != null) break;
    }
    if (last != null) {
      for (WorkPdfLink l : links.forWork(id)) {
        if (STORED.equals(l.outcome()) && !storedUrls.contains(l.url())) links.setOutcome(id, l.url(), last.outcome());
      }
      if (last.content() != null) return new Reading(last.content(), false);
    }
    return new Reading(null, !due(links.forWork(id), storedUrls).isEmpty());
  }

  /** Whether the day's cap of the history and the catch-up has downloads left. */
  public boolean downloadsLeft() {
    Map<String, Object> today = usage.get(BACKFILL_USAGE, LocalDate.now(clock.withZone(ZoneOffset.UTC)));
    return (today == null ? 0 : ((Number) today.get("calls")).longValue()) < props.backfillDailyCap();
  }

  /** The licence that governs a stored PDF of the work. */
  private @Nullable String licence(Work w, WorkPdf p) {
    return governing(p.licence() != null ? p.licence() : w.license(), w.license());
  }

  /** When a busy host may have a turn, at least {@link #MIN_BUSY_DELAY} from now. */
  private Instant turn(Duration busy) {
    return clock.instant().plus(busy.compareTo(MIN_BUSY_DELAY) < 0 ? MIN_BUSY_DELAY : busy);
  }

  private @Nullable String governing(@Nullable String fetch, @Nullable String work) {
    return policy.governing(fetch, work);
  }

  private static boolean open(WorkPdf p) {
    return "OPEN".equals(p.store());
  }

  /**
   * The candidates not tried within 30 days (a {@code DOWN}, {@code CAPPED} or {@code BUSY} one is tried again, and an
   * {@code EXCLUDED_HOST} one once its host is no longer excluded), not stored already. A {@code STORED} one is
   * no exception to the 30 days: a PDF fetched and not read must not be fetched again at once, or PDF_FETCH and PDF_READ
   * could go round for ever.
   */
  private List<WorkPdfLink> due(List<WorkPdfLink> all, Set<String> storedUrls) {
    Instant since = clock.instant().minus(TRIED_WITHIN);
    return all.stream().filter(c -> !storedUrls.contains(c.url()))
        .filter(c -> c.outcome() == null || DOWN.equals(c.outcome()) || CAPPED.equals(c.outcome())
            || BUSY.equals(c.outcome()) || EXCLUDED_HOST.equals(c.outcome()) && !isExcluded(c.url())
            || c.lastTry() == null || c.lastTry().isBefore(since))
        .toList();
  }

  /** Open licence first, then repository copies, then the rest, the landing-page fallback's last; stable. */
  List<WorkPdfLink> rank(List<WorkPdfLink> due, Work w) {
    List<WorkPdfLink> out = new ArrayList<>(due);
    out.sort(Comparator.comparingInt(c -> {
      if (LANDING.equals(c.origin())) return 3;
      if (policy.isOpen(c.licence() != null ? c.licence() : w.license())) return 0;
      return c.repository() ? 1 : 2;
    }));
    return out;
  }

  /** A full store ({@code max-store-bytes}) is a {@link ServiceOutageException} of a day, with an admin notice. */
  public void checkStoreSize() {
    Long max = props.maxStoreBytes();
    if (max == null) return;
    StoreSize size = storeSize;
    if (size == null || !clock.instant().isBefore(size.read().plus(STORE_SIZE_TTL))) {
      size = new StoreSize(pdfs.sizes().stream().mapToLong(WorkPdfMapper.StoreSize::bytes).sum(), clock.instant());
      storeSize = size;
    }
    long total = size.bytes();
    if (total < max) return;
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    if (notices.insert("PDF_STORE_FULL", "pdf-store-full:" + today, "The PDF store is full",
        "The PDF trees hold " + total + " bytes, at or above garrulus.content.pdf.max-store-bytes (" + max
            + "). The PDF route fetches nothing until the cap is raised or PDFs are removed.") > 0) {
      LOG.warn("PDF store full: {} bytes, cap {}; the PDF route defers", total, max);
    }
    throw new ServiceOutageException("PDF store full", clock.instant().plus(STORE_FULL_DELAY));
  }

  /**
   * What one candidate gave: its outcome, whether a request went out, the full text when it had one, and for a
   * {@code BUSY} one when its host may have a turn.
   */
  private record Attempt(String outcome, boolean asked, @Nullable FetchedContent content, @Nullable Duration busy) {
    static Attempt skipped(String outcome) {
      return new Attempt(outcome, false, null, null);
    }

    static Attempt asked(String outcome) {
      return new Attempt(outcome, true, null, null);
    }

    static Attempt busy(HostBusy e) {
      return new Attempt(BUSY, false, null, e.retryAfter());
    }
  }

  /** {@code read}: the PDF is read by GROBID at once ({@link #fetch}), else only stored ({@link #download}). */
  private Attempt attempt(Work w, WorkPdfLink c, boolean read) {
    Attempt a = request(w, c, read);
    if (a.outcome() != null) links.setOutcome(c.workId(), c.url(), a.outcome());
    return a;
  }

  private Attempt request(Work w, WorkPdfLink c, boolean read) {
    URI uri;
    try {
      uri = new URI(c.url());
    } catch (URISyntaxException e) {
      return Attempt.skipped(FAILED);
    }
    String key = CrawlPolicy.hostKey(uri);
    if (key == null) return Attempt.skipped(FAILED);
    String blocked;
    try {
      blocked = blocked(uri);
    } catch (HostBusy e) {
      // the host's turn was too far away for its TDMRep file or robots.txt: nothing was sent
      return Attempt.busy(e);
    } catch (HttpProblem e) {
      // the host's TDMRep file is unavailable: the candidate's host counts as down, nothing else is asked
      if (e.retryable()) return Attempt.asked(DOWN);
      throw e;
    }
    if (blocked != null) return Attempt.skipped(blocked);
    // nothing is downloaded to be read at once while GROBID is down: an outage of the route, the candidate stays as it was
    if (read) grobidUp();

    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    // a host with a daily cap of its own counts there, apart from the two general caps
    String capKey = props.hostCapKey(uri.getHost());
    String usageKey;
    int cap;
    if (capKey != null) {
      usageKey = HOST_USAGE + capKey;
      cap = props.hostDailyCap(capKey);
    } else if (!read || history(w)) {
      usageKey = BACKFILL_USAGE;
      cap = props.backfillDailyCap();
    } else {
      usageKey = USAGE;
      cap = props.dailyCap();
    }
    if (usage.reserve(usageKey, today, 1) > cap) {
      usage.reserve(usageKey, today, -1);
      return Attempt.skipped(CAPPED);
    }
    HttpResponse<byte[]> resp;
    try {
      // every redirect hop is checked too: a reserved or skipped host is never sent a request
      // and the whole download, body included, must end within download-timeout (a stalled host is DOWN)
      resp = http.get(uri, ACCEPT, hop -> blocked(hop) != null, props.maxBytes(), props.downloadTimeout(), SLOT_WAIT);
    } catch (CrawlRefused e) {
      // refused before the request (robots.txt) or its answer not taken (a search=no header): no download
      usage.reserve(usageKey, today, -1);
      return e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE ? Attempt.asked(DOWN)
          : Attempt.skipped(e.reason().name());
    } catch (HostBusy e) {
      // the host's turn was too far away: nothing was sent, no download counted, no refusal
      usage.reserve(usageKey, today, -1);
      return Attempt.busy(e);
    } catch (HostRefused e) {
      // a redirect into a reserved, skipped or excluded host: that hop was not sent
      usage.reserve(usageKey, today, -1);
      try {
        String why = blocked(e.uri());
        return Attempt.skipped(why != null ? why : HOST_SKIPPED);
      } catch (HostBusy b) { // that host's TDMRep file is due again and cannot be read now, as above
        return Attempt.busy(b);
      } catch (HttpProblem p) {
        if (Thread.currentThread().isInterrupted()) throw p; // as below
        return p.retryable() ? Attempt.asked(DOWN) : Attempt.skipped(HOST_SKIPPED);
      }
    } catch (ResponseTooLarge e) {
      return Attempt.asked(TOO_LARGE);
    } catch (SitePaused e) {
      // a site that kept failing is left alone for a while: down, but no download to count
      usage.reserve(usageKey, today, -1);
      return Attempt.asked(DOWN);
    } catch (HttpProblem e) {
      if (Thread.currentThread().isInterrupted()) throw e; // the task's time limit says nothing about the candidate
      if (e.status() == 429 || e instanceof ChallengeRefused) {
        // counted on the host that answered (PoliteHttp names the last hop), as the other refusals; an Anubis page
        // that was not answered is one too
        String at = e.uri() == null ? null : CrawlPolicy.hostKey(e.uri());
        refused(at != null ? at : key);
        return Attempt.asked(NOT_PDF);
      }
      if (e.retryable()) return Attempt.asked(DOWN);
      LOG.info("PDF candidate of work {} failed: {}", c.workId(), e.getMessage());
      return Attempt.asked(FAILED);
    }

    URI fin = resp.uri() != null ? resp.uri() : uri;
    String finKey = CrawlPolicy.hostKey(fin);
    if (finKey == null) finKey = key;
    // a reservation first seen on this answer (PoliteHttp read its headers): the bytes are dropped, nothing stored
    if (http.tdmReservedHost(uri) || http.tdmReservedHost(fin)) return Attempt.asked(TDM_RESERVED);

    int status = resp.statusCode();
    byte[] body = resp.body() == null ? new byte[0] : resp.body();
    String type = resp.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
    boolean ok = status >= 200 && status < 300;
    boolean pdf = ok && body.length > 0 && (type.startsWith("application/pdf") || startsWithPdf(body));
    if (!pdf) {
      if (refusal(status, type, body)) refused(finKey);
      return Attempt.asked(NOT_PDF);
    }
    hosts.pdfAccepted(finKey);

    // open only when both the licence it is fetched under and the work's are open
    String licence = c.licence() != null ? c.licence() : w.license();
    boolean open = policy.isOpen(licence) && policy.isOpen(w.license());
    String sha = store.put(body, open);
    String served = fin.toString().equals(c.url()) ? null : fin.toString();
    pdfs.insert(new WorkPdf(c.workId(), sha, c.url(), body.length, open ? "OPEN" : "CLOSED", licence, null, served));
    if (!read) return Attempt.asked(STORED);
    // stored, not yet converted: a GROBID outage below leaves it STORED, and a later run converts the stored copy
    links.setOutcome(c.workId(), c.url(), STORED);
    Converted conv = convert(w, sha, open, () -> body, governing(licence, w.license()), c.url());
    return new Attempt(conv.outcome(), true, conv.content(), null);
  }

  /** The URL's host is excluded and the ZOBODAT switch does not lift it. */
  private boolean isExcluded(String url) {
    try {
      URI u = new URI(url);
      return excluded.excluded(u) && !zobodat.lifts(u);
    } catch (URISyntaxException e) {
      return false;
    }
  }

  /**
   * Why a URL is not asked for a PDF: {@code EXCLUDED_HOST} (the host is excluded, see {@link ExcludedHosts}; only
   * zobodat.at is lifted, and only by {@code garrulus.zobodat.enabled}), {@code TDM_RESERVED} (a TDM reservation
   * recorded for its host, whatever the
   * scheme or port, or its origin's TDMRep file reserving it) or {@code HOST_SKIPPED} (skipped after refusals); null
   * when it may be asked. An unavailable TDMRep file is a retryable {@link HttpProblem}.
   */
  private @Nullable String blocked(URI u) {
    String key = CrawlPolicy.hostKey(u);
    if (key == null) return null;
    if (excluded.excluded(u) && !zobodat.lifts(u)) return EXCLUDED_HOST; // before anything is asked of the host
    if (http.tdmReservedHost(u) || tdmRep.reserved(u, SLOT_WAIT)) return TDM_RESERVED;
    Instant skip = hosts.pdfSkipUntil(key);
    return skip != null && skip.isAfter(clock.instant()) ? HOST_SKIPPED : null;
  }

  private void refused(String hostKey) {
    hosts.pdfRefused(hostKey, props.hostRefusals(), clock.instant().plus(HOST_SKIP));
  }

  /** The full text of a PDF, or the outcome why there is none. */
  private record Converted(@Nullable FetchedContent content, String outcome) {
  }

  /** The TEI of this GROBID version, else the newest kept of another. */
  private Optional<byte[]> keptTei(String sha, boolean open, @Nullable String version) {
    Optional<byte[]> current = version == null ? Optional.empty() : store.getTei(sha, open, version);
    return current.isPresent() ? current : store.newestTei(sha, open);
  }

  /**
   * The TEI of a stored PDF: the one of the current GROBID version when kept, else the newest kept of another version
   * (by file time; a new GROBID version re-runs nothing by itself, that is {@code PDF_REGROBID}), else GROBID's answer,
   * then kept. GROBID runs only on a PDF without any TEI, and not again on one the same version could not read.
   */
  private Converted convert(Work w, String sha, boolean open, Supplier<byte[]> pdf, @Nullable String licence,
      String url) {
    String version = null;
    HttpProblem unavailable = null;
    try {
      version = grobid.version();
    } catch (HttpProblem e) {
      if (!e.retryable()) misconfigured(e);
      unavailable = e;
    }
    Optional<byte[]> kept = keptTei(sha, open, version);
    if (kept.isPresent()) return converted(w, sha, kept.get(), licence, url);
    if (unavailable != null) {
      if (!unavailable.retryable()) throw unavailable;
      throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), unavailable);
    }
    if (store.unreadable(sha, open, version)) return new Converted(null, UNREADABLE);
    byte[] bytes = pdf.get();
    if (bytes == null) return new Converted(null, UNREADABLE); // removed meanwhile
    byte[] tei;
    try {
      tei = grobid.processFulltext(bytes);
    } catch (HttpProblem e) {
      // down, busy or interrupted: an outage, no mark; a 500/204 or a PDF it did not finish in time: unreadable
      if (e.retryable()) throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), e);
      LOG.info("GROBID {} cannot read the PDF {} of work {}: {}", version, sha, w.id(), e.getMessage());
      store.markUnreadable(sha, open, version);
      return new Converted(null, UNREADABLE);
    }
    store.putTei(sha, open, version, tei);
    return converted(w, sha, tei, licence, url);
  }

  /**
   * GROBID's version (cached an hour), asked before anything is downloaded: GROBID down is a
   * {@link ServiceOutageException} ("GROBID", 30 minutes), a wrong URL switches the route off and throws.
   */
  private void grobidUp() {
    try {
      grobid.version();
    } catch (HttpProblem e) {
      if (!e.retryable()) {
        misconfigured(e);
        throw e;
      }
      throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), e);
    }
  }

  /** GROBID answers its version request with an error that will repeat (a wrong URL): off until the next start. */
  private void misconfigured(HttpProblem e) {
    if (!grobidBroken) {
      grobidBroken = true;
      LOG.warn("PDF route off until restart: GROBID at {} does not tell its version ({}); check GARRULUS_GROBID_URL",
          props.grobidUrl(), e.getMessage());
    }
  }

  private Converted converted(Work w, String sha, byte[] tei, @Nullable String licence, String url) {
    Document doc;
    try {
      doc = new TeiConverter().convert(new ByteArrayInputStream(tei), "work:" + w.id(), isKnownWord);
    } catch (RuntimeException e) {
      LOG.info("Unusable TEI of the PDF {} of work {}: {}", sha, w.id(), e.getMessage());
      return new Converted(null, UNREADABLE);
    }
    if (doc.blocks().stream().noneMatch(b -> b.type() == BlockType.PARAGRAPH)) {
      return new Converted(null, NO_TEXT);
    }
    String source = PoliteHttp.redact(URI.create(url)).toString();
    return new Converted(new FetchedContent(ROUTE, "TEI", tei, doc, licence, source, true), OK);
  }

  static boolean startsWithPdf(byte[] b) {
    if (b.length < PDF_MAGIC.length) return false;
    for (int i = 0; i < PDF_MAGIC.length; i++) {
      if (b[i] != PDF_MAGIC[i]) return false;
    }
    return true;
  }

  /**
   * An answer without a PDF that says the host gives us none: 401, 403, 429, a 400 (api.wiley.com's to a request without
   * a token), or a 2xx page served instead (a login page, a bot challenge). A 404 or another 4xx is about that PDF only.
   */
  static boolean refusal(int status, String type, byte[] body) {
    return status == 400 || status == 401 || status == 403 || status == 429
        || status >= 200 && status < 300 && html(type, body);
  }

  /** An HTML page (a login page, a bot challenge), by its type or its first bytes. */
  static boolean html(String type, byte[] body) {
    if (type.startsWith("text/html") || type.startsWith("application/xhtml")) return true;
    String head = new String(body, 0, Math.min(body.length, 512), StandardCharsets.ISO_8859_1).stripLeading()
        .toLowerCase(Locale.ROOT);
    return head.startsWith("<!doctype html") || head.startsWith("<html");
  }
}
