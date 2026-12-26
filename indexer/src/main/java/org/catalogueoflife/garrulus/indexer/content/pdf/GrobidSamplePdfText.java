package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.doc.TeiConverter;
import org.catalogueoflife.garrulus.indexer.content.route.OpenAlexTeiRoute;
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
import org.catalogueoflife.garrulus.store.crawl.CrawlHostMapper;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The text of an article PDF for journal sampling, as the PDF route reads one, but transient: the PDF is fetched, read
 * by the local GROBID and dropped. Nothing goes to the PDF store (no {@code work_pdf} row, no TEI file, no
 * {@code .unreadable} mark), no work is made, and nothing of it is kept beyond the text the sample's finder run reads.
 *
 * <p>The text is GROBID's abstract when it found one, else the first {@value #MAX_CHARS} characters of the body (the
 * paragraphs in order), so a PDF weighs about as much as an abstract in a sample; either is cut at a word boundary at
 * or below {@value #MAX_CHARS} characters ({@link #cut}). A PDF without any text gives none.
 *
 * <p>The request follows the PDF route's rules, each with the answer the sample can use:
 * <ul>
 *   <li>without a GROBID ({@code garrulus.content.pdf.*}), with the PDF route switched off or with a GROBID whose version
 *       request fails for good: {@link SamplePdfText.Result#UNAVAILABLE}, nothing sent (no text can be had, the
 *       journal is not measured); {@link SamplePdfText.Result#NONE}, nothing sent, for an excluded host ({@code garrulus.discovery.feeds.exclude-hosts},
 *       zobodat.at only with {@code garrulus.zobodat.enabled}, a redirect hop onto one too), a TDM reservation (or a TDMRep file that fails for good: that item only), a host
 *       skipped after refusals, or robots.txt and {@code search=no};</li>
 *   <li>the download counts under the same daily cap as the PDF route ({@code api_usage} {@code PDF}, or
 *       {@code PDF_HOST:<key>} for a host in {@code host-daily-caps}); when it is spent the task is deferred to the next
 *       UTC day ({@link ServiceOutageException}), as no sample of a half-read series is wanted;</li>
 *   <li>the host's in-flight slot is waited for {@value #SLOT_WAIT_SECONDS} seconds at most: busy gives
 *       {@link SamplePdfText.Result#LATER}, nothing sent and no cap spent;</li>
 *   <li>a body that is no PDF, too large, a refusal (401, 403, 429, an HTML page: counted as a refusal of the host
 *       like the PDF route does) or one GROBID cannot read gives none; GROBID or the host down is a
 *       {@link ServiceOutageException} or a retryable {@link HttpProblem}, so the task is deferred.</li>
 * </ul>
 */
@Component
public class GrobidSamplePdfText implements SamplePdfText {

  /** The longest text one PDF gives the sample, in characters. */
  public static final int MAX_CHARS = 3000;
  static final int SLOT_WAIT_SECONDS = 3;
  static final Duration SLOT_WAIT = Duration.ofSeconds(SLOT_WAIT_SECONDS);
  static final Duration OUTAGE_DELAY = Duration.ofMinutes(30);
  private static final Logger LOG = LoggerFactory.getLogger(GrobidSamplePdfText.class);

  private final PdfProperties props;
  private final PoliteHttp http;
  private final TdmRep tdmRep;
  private final CrawlHostMapper hosts;
  private final ApiUsageMapper usage;
  private final Clock clock;
  private final Predicate<String> isKnownWord;
  private final ExcludedHosts excluded;
  private final ZobodatProperties zobodat;
  private final @Nullable GrobidPdfClient grobid;
  /** GROBID's version request failed for good: off until restart (as the PDF route). */
  private volatile boolean grobidBroken;

  @Autowired
  public GrobidSamplePdfText(PdfProperties props, PoliteHttp http, TdmRep tdmRep, CrawlHostMapper hosts,
      ApiUsageMapper usage, Clock clock, OpenAlexTeiRoute tei, ServiceRegister register, ExcludedHosts excluded,
      ZobodatProperties zobodat) {
    this(props, http, tdmRep, hosts, usage, clock, tei.knownWords(), register, excluded, zobodat);
  }

  public GrobidSamplePdfText(PdfProperties props, PoliteHttp http, TdmRep tdmRep, CrawlHostMapper hosts,
      ApiUsageMapper usage, Clock clock, Predicate<String> isKnownWord, ServiceRegister register,
      ExcludedHosts excluded, ZobodatProperties zobodat) {
    this.props = props;
    this.http = http;
    this.tdmRep = tdmRep;
    this.hosts = hosts;
    this.usage = usage;
    this.clock = clock;
    this.isKnownWord = isKnownWord;
    this.excluded = excluded;
    this.zobodat = zobodat;
    this.grobid = props.active() ? new GrobidPdfClient(props.grobidUrl(), props.grobidTimeout(), register) : null;
  }

  @Override
  public Result text(URI pdf) {
    if (grobid == null || grobidBroken) return Result.UNAVAILABLE; // no text can be had: the journal is not measured
    String key = CrawlPolicy.hostKey(pdf);
    if (key == null) return Result.NONE;
    try {
      if (blocked(pdf)) return Result.NONE;
    } catch (HostBusy e) {
      return Result.LATER; // the slot of a limited host was not free for its TDMRep file or robots.txt: nothing sent
    } catch (HttpProblem e) {
      if (e.retryable()) throw e;
      LOG.info("Sampling: the PDF {} is skipped, its host's TDMRep file is no use: {}", PoliteHttp.redact(pdf),
          e.getMessage());
      return Result.NONE; // this item only
    }
    if (!grobidUp()) return Result.UNAVAILABLE; // nothing is downloaded while GROBID is down

    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    String capKey = props.hostCapKey(pdf.getHost());
    String usageKey = capKey != null ? PdfRoute.HOST_USAGE + capKey : PdfRoute.USAGE;
    int cap = capKey != null ? props.hostDailyCap(capKey) : props.dailyCap();
    if (usage.reserve(usageKey, today, 1) > cap) {
      usage.reserve(usageKey, today, -1);
      throw new ServiceOutageException("PDF daily cap", today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
          .plusSeconds(300));
    }
    HttpResponse<byte[]> resp;
    try {
      resp = http.get(pdf, PdfRoute.ACCEPT, hop -> blockedHop(hop), props.maxBytes(), props.downloadTimeout(),
          SLOT_WAIT);
    } catch (HostBusy e) {
      usage.reserve(usageKey, today, -1);
      return Result.LATER;
    } catch (CrawlRefused e) {
      usage.reserve(usageKey, today, -1);
      if (e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE) throw e; // retryable: the task is deferred
      return Result.NONE;
    } catch (HostRefused e) {
      usage.reserve(usageKey, today, -1);
      return Result.NONE;
    } catch (ResponseTooLarge e) {
      return Result.NONE;
    } catch (SitePaused e) { // nothing was sent
      usage.reserve(usageKey, today, -1);
      throw e;
    } catch (HttpProblem e) {
      if (e.status() == 429 || e instanceof ChallengeRefused) { // an unanswered Anubis page is a refusal too
        String at = e.uri() == null ? null : CrawlPolicy.hostKey(e.uri());
        refused(at != null ? at : key);
        return Result.NONE;
      }
      if (e.retryable()) throw e;
      LOG.info("Sampling: the PDF {} failed: {}", PoliteHttp.redact(pdf), e.getMessage());
      return Result.NONE;
    }

    URI fin = resp.uri() != null ? resp.uri() : pdf;
    String finKey = CrawlPolicy.hostKey(fin);
    if (finKey == null) finKey = key;
    if (http.tdmReservedHost(pdf) || http.tdmReservedHost(fin)) return Result.NONE; // a reservation seen on the answer
    int status = resp.statusCode();
    byte[] body = resp.body() == null ? new byte[0] : resp.body();
    String type = resp.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
    boolean ok = status >= 200 && status < 300;
    boolean isPdf = ok && body.length > 0 && (type.startsWith("application/pdf") || PdfRoute.startsWithPdf(body));
    if (!isPdf) {
      if (status == 401 || status == 403 || status == 429 || ok && PdfRoute.html(type, body)) refused(finKey);
      return Result.NONE;
    }
    hosts.pdfAccepted(finKey);

    byte[] tei;
    try {
      tei = grobid.processFulltext(body);
    } catch (HttpProblem e) {
      if (e.retryable()) throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), e);
      LOG.info("Sampling: GROBID cannot read the PDF {}: {}", PoliteHttp.redact(pdf), e.getMessage());
      return Result.NONE;
    }
    String text;
    try {
      text = fromTei(tei, isKnownWord);
    } catch (RuntimeException e) {
      LOG.info("Sampling: unusable TEI of the PDF {}: {}", PoliteHttp.redact(pdf), e.getMessage());
      return Result.NONE;
    }
    return text == null ? Result.NONE : Result.of(text);
  }

  /**
   * The sample's text of a TEI: its abstract when GROBID found one, else the first {@value #MAX_CHARS} characters of the
   * body's paragraphs, cut at a word boundary ({@link #cut}); null when there is neither.
   */
  public static @Nullable String fromTei(byte[] tei, Predicate<String> isKnownWord) {
    Document doc = new TeiConverter().convert(new ByteArrayInputStream(tei), "sample", isKnownWord);
    String abs = join(doc, BlockType.ABSTRACT);
    if (abs != null) return cut(abs);
    String body = join(doc, BlockType.PARAGRAPH);
    return body == null ? null : cut(body);
  }

  private static @Nullable String join(Document doc, BlockType type) {
    List<String> parts = new ArrayList<>();
    for (var b : doc.blocks()) {
      if (b.type() == type && !b.text().isBlank()) parts.add(b.text().strip());
    }
    return parts.isEmpty() ? null : String.join(" ", parts);
  }

  /**
   * The text cut to at most {@value #MAX_CHARS} characters at a word boundary: a word that would cross the limit is
   * dropped whole; a text without any blank in its first {@value #MAX_CHARS} characters is cut there (not between the
   * two halves of a surrogate pair). The cut text ends without a blank.
   */
  public static String cut(String text) {
    if (text.length() <= MAX_CHARS) return text;
    int end = MAX_CHARS;
    if (!Character.isWhitespace(text.charAt(end))) {
      int blank = end;
      while (blank > 0 && !Character.isWhitespace(text.charAt(blank - 1))) blank--;
      if (blank > 0) {
        end = blank;
      } else if (Character.isHighSurrogate(text.charAt(end - 1))) {
        end--;
      }
    }
    return text.substring(0, end).strip();
  }

  /** The URL's host is excluded and the ZOBODAT switch does not lift it. */
  private boolean excludedHost(URI u) {
    return excluded.excluded(u) && !zobodat.lifts(u);
  }

  /** True when the URL is not asked for a PDF (as {@code PdfRoute}'s blocked check); a busy TDMRep slot is {@link HostBusy}. */
  private boolean blocked(URI u) {
    String key = CrawlPolicy.hostKey(u);
    if (key == null) return false;
    if (excludedHost(u)) return true;
    if (http.tdmReservedHost(u) || tdmRep.reserved(u, SLOT_WAIT)) return true;
    Instant skip = hosts.pdfSkipUntil(key);
    return skip != null && skip.isAfter(clock.instant());
  }

  /** The check a redirect hop gets: its own busy slot means no request to it, which is a refusal of the hop. */
  private boolean blockedHop(URI hop) {
    try {
      return blocked(hop);
    } catch (HostBusy e) {
      return true;
    }
  }

  private void refused(String hostKey) {
    hosts.pdfRefused(hostKey, props.hostRefusals(), clock.instant().plus(PdfRoute.HOST_SKIP));
  }

  /**
   * GROBID's version (cached an hour) before any download: down is a {@link ServiceOutageException}; a version request
   * that fails for good (a wrong URL) switches the sampling of PDFs off until restart and gives false (no text can be
   * had).
   */
  private boolean grobidUp() {
    try {
      grobid.version();
      return true;
    } catch (HttpProblem e) {
      if (!e.retryable()) {
        if (!grobidBroken) {
          grobidBroken = true;
          LOG.warn("Sampling of PDFs off until restart: GROBID at {} does not tell its version ({})",
              props.grobidUrl(), e.getMessage());
        }
        return false;
      }
      throw new ServiceOutageException("GROBID", clock.instant().plus(OUTAGE_DELAY), e);
    }
  }
}
