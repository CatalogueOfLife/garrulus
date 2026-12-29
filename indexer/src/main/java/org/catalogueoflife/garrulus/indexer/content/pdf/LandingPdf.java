package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.http.CrawlRefused;
import org.catalogueoflife.garrulus.indexer.http.HostRefused;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.TdmRep;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.catalogueoflife.garrulus.indexer.zobodat.ZobodatProperties;
import org.catalogueoflife.garrulus.indexer.layer.ArticlePages;
import org.catalogueoflife.garrulus.indexer.layer.PageMeta;
import org.catalogueoflife.garrulus.indexer.link.LinkHttp;
import org.catalogueoflife.garrulus.store.content.PdfCandidate;
import org.catalogueoflife.garrulus.store.content.PdfLinkMapper;
import org.catalogueoflife.garrulus.store.content.TextLookupMapper;
import org.catalogueoflife.garrulus.store.content.WorkPdfLink;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.catalogueoflife.garrulus.store.work.Work;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The landing-page fallback of the PDF route: a live work with a DOI and no PDF candidate gets its DOI resolved
 * ({@code garrulus.content.pdf.landing.doi-base-url}, {@code https://doi.org/}), the landing page read for
 * {@code citation_pdf_url}, and a link found stored as a candidate of origin {@code LANDING} (tried last by
 * {@link PdfRoute}, which also keeps the TDM and opt-out rules for the PDF itself).
 *
 * <p>Everything goes through {@link PoliteHttp} under the crawling policy (robots.txt, delays, {@code search=no}); the DOI
 * resolver is not a trusted service, so it is crawled like any site. A landing site with a TDM reservation (recorded for
 * its host whatever the scheme, first seen on this page, or its {@link TdmRep TDMRep file} reserving the page) is not
 * asked for a PDF: no candidate. Each work is asked once in 180 days ({@code text_lookup}
 * {@code PDF_LANDING}), whether a link was found or not (a refusal by robots.txt or {@code search=no}, a missing page and
 * a page without a link are answers); an outage (5xx, no answer, robots.txt unreadable) is not recorded and propagates, so
 * the route counts as down. At most {@code daily-cap} pages a UTC day ({@code api_usage} {@code PDF_LANDING}), reserved
 * before the request; a spent cap is a {@link BudgetExhaustedException} to 00:05 UTC. Works of origin {@code BACKFILL}
 * are left out for now.
 */
@Component
public class LandingPdf implements PdfCandidateFallback {

  /** The {@code text_lookup} service and the {@code api_usage} service. */
  public static final String SERVICE = "PDF_LANDING";
  static final Duration RETRY = Duration.ofDays(180);
  private static final Logger LOG = LoggerFactory.getLogger(LandingPdf.class);

  private final PoliteHttp http;
  private final TdmRep tdmRep;
  private final PdfLinks pdfLinks;
  private final PdfLinkMapper links;
  private final TextLookupMapper lookups;
  private final ApiUsageMapper usage;
  private final Clock clock;
  private final boolean enabled;
  private final String doiBase;
  private final int dailyCap;
  private final ExcludedHosts excluded;
  private final ZobodatProperties zobodat;

  public LandingPdf(PoliteHttp http, TdmRep tdmRep, PdfLinks pdfLinks, PdfLinkMapper links, TextLookupMapper lookups,
      ApiUsageMapper usage, Clock clock, boolean enabled, String doiBase, int dailyCap) {
    this(http, tdmRep, pdfLinks, links, lookups, usage, clock, enabled, doiBase, dailyCap, ExcludedHosts.of(),
        ZobodatProperties.OFF);
  }

  @Autowired
  public LandingPdf(PoliteHttp http, TdmRep tdmRep, PdfLinks pdfLinks, PdfLinkMapper links, TextLookupMapper lookups,
      ApiUsageMapper usage, Clock clock,
      @Value("${garrulus.content.pdf.landing.enabled:true}") boolean enabled,
      @Value("${garrulus.content.pdf.landing.doi-base-url:https://doi.org/}") String doiBase,
      @Value("${garrulus.content.pdf.landing.daily-cap:2000}") int dailyCap, ExcludedHosts excluded,
      ZobodatProperties zobodat) {
    this.excluded = excluded;
    this.zobodat = zobodat;
    this.http = http;
    this.tdmRep = tdmRep;
    this.pdfLinks = pdfLinks;
    this.links = links;
    this.lookups = lookups;
    this.usage = usage;
    this.clock = clock;
    this.enabled = enabled;
    this.doiBase = LinkHttp.trimSlash(doiBase.strip());
    this.dailyCap = dailyCap;
  }

  @Override
  public boolean applies(Work w) {
    if (!enabled || w.id() == null || w.doi() == null || w.doi().isBlank() || "BACKFILL".equals(w.origin())) return false;
    // a work with a candidate (also an earlier landing one) is the route's business; the fallback is for none
    if (links.hasCandidates(w.id())) return false;
    return !lookups.triedSince(w.id(), SERVICE, clock.instant().minus(RETRY));
  }

  @Override
  public List<WorkPdfLink> find(Work w) {
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    if (usage.reserve(SERVICE, today, 1) > dailyCap) {
      usage.reserve(SERVICE, today, -1);
      throw new BudgetExhaustedException(SERVICE, today.plusDays(1).atTime(LocalTime.of(0, 5)).toInstant(ZoneOffset.UTC));
    }
    long id = w.id();
    String pdfUrl = pdfUrl(w);
    if (pdfUrl != null) {
      pdfLinks.add(id, List.of(new PdfCandidate(pdfUrl, PdfRoute.LANDING, null, false)));
    }
    lookups.record(id, SERVICE, pdfUrl != null); // an outage threw before this: not recorded
    return links.forWork(id).stream().filter(l -> PdfRoute.LANDING.equals(l.origin())).collect(Collectors.toList());
  }

  /** The {@code citation_pdf_url} of the DOI's landing page, or null: no page, no link, or a site not to be asked for it. */
  private String pdfUrl(Work w) {
    URI start = URI.create(doiBase + "/" + doiPath(w.doi()));
    ArticlePages.Landed page;
    try {
      // an excluded host (garrulus.discovery.feeds.exclude-hosts; zobodat.at is lifted by garrulus.zobodat.enabled) is
      // never read, not as a redirect hop either; a host with a recorded TDM reservation (any scheme), or a page its
      // TDMRep file reserves, is not read at all: no
      // PDF could be fetched there; an unavailable TDMRep file is an outage
      page = ArticlePages.readLanded(http, start,
          u -> excluded.excluded(u) && !zobodat.lifts(u) || http.tdmReservedHost(u) || tdmRep.reserved(u));
    } catch (HostRefused e) {
      LOG.debug("Landing page of work {} is on a TDM-reserved host: {}", w.id(), e.getMessage());
      return null;
    } catch (CrawlRefused e) {
      // refused before the request or its answer not taken: no page read, no cap used
      usage.reserve(SERVICE, LocalDate.now(clock.withZone(ZoneOffset.UTC)), -1);
      if (e.reason() == CrawlRefused.Reason.ROBOTS_UNAVAILABLE) throw e; // an outage
      LOG.debug("Landing page of work {} not read: {}", w.id(), e.getMessage());
      return null;
    } catch (HttpProblem e) {
      // an outage, or the task's time limit cut the request off: asked again next time
      if (e.retryable() || Thread.currentThread().isInterrupted()) throw e;
      LOG.debug("Landing page of work {} unreadable: {}", w.id(), e.getMessage());
      return null;
    }
    PageMeta meta = page.meta();
    // a reservation first seen on this very page (meta tag or header)
    if (meta.tdmReserved() || http.tdmReservedHost(page.uri()) || http.tdmReservedHost(start)) {
      LOG.debug("Landing page of work {} reserves text and data mining", w.id());
      return null;
    }
    return meta.pdfUrl();
  }

  /** The DOI as a URL path: each segment encoded, the slashes kept. */
  static String doiPath(String doi) {
    return java.util.Arrays.stream(doi.strip().split("/", -1)).map(LinkHttp::enc).collect(Collectors.joining("/"));
  }
}
