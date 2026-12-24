package org.catalogueoflife.garrulus.indexer.registry.sample;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefWorks;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.layer.HarvestedWork;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcLayer;
import org.catalogueoflife.garrulus.indexer.layer.europepmc.EuropePmcSearchClient;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiLayer;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiPmhClient;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiRecord;
import org.catalogueoflife.garrulus.indexer.layer.oai.OaiRecordMapper;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexWorks;
import org.catalogueoflife.garrulus.indexer.openalex.WorkRecord;
import org.catalogueoflife.garrulus.indexer.content.pdf.SamplePdfText;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.layer.feed.FeedAbstracts;
import org.catalogueoflife.garrulus.indexer.layer.html.AdapterSwitchedOff;
import org.catalogueoflife.garrulus.indexer.layer.html.Entry;
import org.catalogueoflife.garrulus.indexer.layer.html.HtmlLayer;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.work.TitleText;
import org.catalogueoflife.garrulus.store.work.Work;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Reads the newest articles (title and abstract) of a candidate journal, without keeping anything. The routes in order
 * of cost, the first that yields at least {@value #ENOUGH} articles of the last two years with an abstract wins; at most
 * {@value #MAX} newest articles are returned:
 * <ol>
 *   <li>{@code CROSSREF} by the journal's ISSNs;
 *   <li>{@code OAI}: a route of the source whose status is VERIFIED or ACTIVE (never PENDING, BROKEN or PAUSED), at most 3 pages from two years
 *       ago. A PENDING route is a candidate's unverified (possibly user-supplied) address and is never fetched; these
 *       have passed verification, and every request still goes through {@link PoliteHttp};
 *   <li>{@code EUROPEPMC} by ISSN ({@code FIRST_PDATE}, newest first);
 *   <li>{@code OPENALEX} by the source's OpenAlex id (through the budget);
 *   <li>{@code HTML}: a VERIFIED or ACTIVE route read by a site adapter, the newest {@value #ENOUGH} articles from
 *       {@code garrulus.first-year} on (no two-year window), with a PDF's text for the ones without an abstract (see
 *       {@link #html}); a PENDING route (a candidate's unverified one) is never read.
 * </ol>
 * When no route has that many abstracts, the one with the most abstracts among those with at least {@value #ENOUGH}
 * articles is returned: names are in abstracts, and many publishers give Crossref none, so its bare titles would score
 * a journal too low that another route can measure. When none reaches {@value #ENOUGH} articles, the route with the most
 * is returned (a small sample, which the score counts as none); with no article at all the route is null. A route that
 * fails for good is skipped; a service that is down (retryable) or a spent OpenAlex budget is a
 * {@link ServiceOutageException}, so the task is deferred.
 */
@Component
public class SampleFetcher {

  static final int ENOUGH = 5;
  static final int MAX = 20;
  static final int YEARS = 2;
  static final int OAI_PAGES = 3;
  /** Entries asked of an HTML route beyond {@link #ENOUGH}: spare ones for articles whose PDF could not be asked now. */
  static final int HTML_SPARE = 3;
  private static final Logger LOG = LoggerFactory.getLogger(SampleFetcher.class);

  /**
   * The route the articles came from ({@code CROSSREF}, {@code OAI}, {@code EUROPEPMC}, {@code OPENALEX},
   * {@code HTML}), or null.
   */
  public record Sample(@Nullable String route, List<SampleArticle> articles, boolean measured) {
    static final Sample NONE = new Sample(null, List.of());
    /** The journal could not be measured now: the handler stores no row, so a later night samples it again. */
    static final Sample NOT_MEASURED = new Sample(null, List.of(), false);

    public Sample(@Nullable String route, List<SampleArticle> articles) {
      this(route, articles, true);
    }
  }

  private final CrossrefClient crossref;
  private final OpenAlexClient openAlex;
  private final EuropePmcSearchClient europePmc;
  private final OaiPmhClient oai;
  private final OaiLayer oaiLayer;
  private final SourceRouteMapper routes;
  private final HarvestOutage outage;
  private final Clock clock;
  private final @Nullable HtmlLayer html;
  private final SamplePdfText pdfText;

  /** Without the HTML route (tests of the other routes). */
  public SampleFetcher(PoliteHttp http, CrossrefClient crossref, OpenAlexClient openAlex, OaiLayer oaiLayer,
      SourceRouteMapper routes, HarvestOutage outage, Clock clock, String europePmcBase) {
    this(http, crossref, openAlex, oaiLayer, routes, outage, clock, europePmcBase, null, SamplePdfText.OFF);
  }

  @Autowired
  public SampleFetcher(PoliteHttp http, CrossrefClient crossref, OpenAlexClient openAlex, OaiLayer oaiLayer,
      SourceRouteMapper routes, HarvestOutage outage, Clock clock,
      @Value("${garrulus.europepmc.base-url:https://www.ebi.ac.uk/europepmc/webservices}") String europePmcBase,
      HtmlLayer html, SamplePdfText pdfText) {
    this.crossref = crossref;
    this.openAlex = openAlex;
    this.europePmc = new EuropePmcSearchClient(http, europePmcBase);
    this.oai = new OaiPmhClient(http);
    this.oaiLayer = oaiLayer;
    this.routes = routes;
    this.outage = outage;
    this.clock = clock;
    this.html = html;
    this.pdfText = pdfText;
  }

  public Sample fetch(Source s) {
    return fetch(s, false);
  }

  /**
   * The PDF host of an HTML route was busy for too many of its articles ({@link #htmlRoute}): the task is deferred, a
   * poor sample would stand for a year. The handler counts these deferrals.
   */
  public static class PdfHostBusy extends ServiceOutageException {
    PdfHostBusy(java.time.Instant retryAt) {
      super("PDF host busy", retryAt);
    }
  }

  /**
   * {@code settle}: the PDF host was busy on {@link SampleSourceHandler#MAX_BUSY_DEFERRALS} earlier tries; an HTML route
   * then gives what it could read (a smaller sample) instead of deferring again.
   */
  public Sample fetch(Source s, boolean settle) {
    LocalDate from = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusYears(YEARS);
    List<String> issns = issns(s);
    Sample best = Sample.NONE;
    boolean[] gap = {false};
    for (String route : List.of("CROSSREF", "OAI", "EUROPEPMC", "OPENALEX", "HTML")) {
      List<SampleArticle> got = read(route, s, issns, from, gap, settle);
      if (abstracts(got) >= ENOUGH) return new Sample(route, got);
      if (better(got, best.articles())) best = new Sample(route, got);
    }
    if (best.articles().size() >= ENOUGH) return best;
    // no route reached ENOUGH and an HTML route could not be read yet (unverified, its site switched off, no PDF text
    // to be had): what the others gave is no measure of the journal, and a stored row would keep it from being
    // sampled for a year
    return gap[0] ? Sample.NOT_MEASURED : best;
  }

  private static long abstracts(List<SampleArticle> articles) {
    return articles.stream().filter(SampleArticle::hasAbstract).count();
  }

  /** {@link #ENOUGH} articles before fewer; then, with enough of them, more abstracts; else more articles. */
  private static boolean better(List<SampleArticle> a, List<SampleArticle> b) {
    boolean enough = a.size() >= ENOUGH;
    if (enough != b.size() >= ENOUGH) return enough;
    return enough ? abstracts(a) > abstracts(b) : a.size() > b.size();
  }

  private List<SampleArticle> read(String route, Source s, List<String> issns, LocalDate from, boolean[] gap,
      boolean settle) {
    try {
      return switch (route) {
        case "CROSSREF" -> issns.isEmpty() ? List.of() : crossref(issns, from);
        case "OAI" -> oai(s, from);
        case "EUROPEPMC" -> issns.isEmpty() ? List.of() : europePmc(issns, from);
        case "HTML" -> html(s, gap, settle);
        default -> s.openalexId() == null ? List.of() : openAlex(s.openalexId(), from);
      };
    } catch (BudgetExhaustedException e) {
      throw new ServiceOutageException("openalex", e.retryAt(), e);
    } catch (RuntimeException e) {
      if (e instanceof ServiceOutageException) throw e;
      var down = HarvestOutage.retryable(e);
      if (down != null) {
        throw new ServiceOutageException(down.uri() == null ? route : down.uri().getHost(), outage.retryAt(), e);
      }
      LOG.info("Sampling source {}: route {} failed, skipped: {}", s.id(), route, e.toString());
      return List.of();
    }
  }

  private static List<String> issns(Source s) {
    Set<String> out = new LinkedHashSet<>();
    if (s.issnL() != null) out.add(s.issnL());
    if (s.issns() != null) out.addAll(s.issns());
    return List.copyOf(out);
  }

  private List<SampleArticle> crossref(List<String> issns, LocalDate from) {
    List<SampleArticle> out = new ArrayList<>();
    for (JsonNode item : crossref.recentArticles(issns, from, MAX)) {
      WorkRecord r;
      try {
        r = CrossrefWorks.parse(item);
      } catch (IllegalArgumentException e) {
        continue; // an item without a DOI
      }
      add(out, r.title(), r.abstractText(), r.abstractJats());
    }
    return out;
  }

  private List<SampleArticle> oai(Source s, LocalDate from) {
    for (SourceRoute r : routes.forSource(s.id())) {
      if (!"OAI".equals(r.layer()) || !Set.of("VERIFIED", "ACTIVE").contains(r.status())) continue;
      List<SampleArticle> got = oaiRoute(s, r, from);
      if (!got.isEmpty()) return got;
    }
    return List.of();
  }

  private List<SampleArticle> oaiRoute(Source s, SourceRoute route, LocalDate from) {
    JsonNode cfg = FinderJson.mapper().readTree(route.config());
    String base = text(cfg, "base");
    if (base == null) return List.of();
    String set = text(cfg, "set");
    String prefix = text(cfg, "prefix");
    if (prefix == null) prefix = "oai_dc";
    URI uri = URI.create(base);
    oaiLayer.polite(uri);
    Set<String> wanted = new HashSet<>();
    if (set == null) {
      for (JsonNode i : cfg.path("issns")) wanted.add(i.asString().strip().toUpperCase(Locale.ROOT));
    }
    List<Work> works = new ArrayList<>();
    String token = null;
    for (int page = 0; page < OAI_PAGES; page++) {
      OaiPmhClient.OaiPage p;
      try {
        p = oai.listRecords(uri, prefix, set, token == null ? from : null, null, token);
      } catch (OaiPmhClient.BadResumptionTokenException e) {
        break;
      }
      for (OaiRecord rec : p.records()) {
        if (!wanted.isEmpty() && !rec.deleted() && java.util.Collections.disjoint(wanted, OaiRecordMapper.issns(rec))) {
          continue; // a record of another journal of a shared endpoint
        }
        OaiRecordMapper.toHarvested(rec, s.id()).map(HarvestedWork::work).filter(w -> recent(w, from))
            .ifPresent(works::add);
      }
      token = p.token();
      if (token == null) break;
    }
    works.sort(Comparator.comparing(Work::publicationDate, Comparator.nullsLast(Comparator.reverseOrder())));
    List<SampleArticle> out = new ArrayList<>();
    for (Work w : works) {
      add(out, w.title(), w.abstractText(), w.abstractJats());
      if (out.size() == MAX) break;
    }
    return out;
  }

  /**
   * The newest {@value #ENOUGH} articles of a VERIFIED or ACTIVE HTML route ({@link HtmlLayer#sample}): of
   * {@code garrulus.first-year} on, however old (no two-year window: the series are irregular). The text of an article
   * is its abstract when the site gives one, else the text of its PDF ({@link SamplePdfText}: GROBID's abstract, else
   * the first 3,000 characters of the body), read transiently. An article whose PDF could not be asked now (its host's
   * slot was busy) is left out and the next newest takes its place; when that leaves fewer than {@value #ENOUGH} the
   * task is deferred ({@link PdfHostBusy}), because a poor sample would stand for a year, unless {@code settle}: then
   * the articles read are the sample (none read: the journal cannot be measured yet).
   *
   * <p>{@code gap[0]} is set when the journal cannot be measured yet, whatever the other routes give: it has an HTML route
   * of its own making that is still PENDING (not verified yet; a route that registration or discovery found waits for
   * the journal's promotion and does not count), a route whose adapter is switched off (no request is sent, no error),
   * or articles without abstracts when no PDF text can be had ({@link SamplePdfText.Result#unavailable}: no GROBID).
   */
  private List<SampleArticle> html(Source s, boolean[] gap, boolean settle) {
    if (html == null) return List.of();
    List<SampleArticle> found = List.of();
    for (SourceRoute r : routes.forSource(s.id())) {
      if (!"HTML".equals(r.layer())) continue;
      if ("PENDING".equals(r.status())) {
        if (!Set.of("REGISTERED", "DISCOVERED").contains(r.origin())) gap[0] = true;
        continue;
      }
      if (!Set.of("VERIFIED", "ACTIVE").contains(r.status()) || !found.isEmpty()) continue;
      found = htmlRoute(s, r, gap, settle);
    }
    return found;
  }

  private List<SampleArticle> htmlRoute(Source s, SourceRoute route, boolean[] gap, boolean settle) {
    List<Entry> entries;
    try {
      entries = html.sample(route, ENOUGH + HTML_SPARE);
    } catch (AdapterSwitchedOff off) {
      LOG.info("Sampling source {}: HTML route {} is not read: {}", s.id(), route.id(), off.getMessage());
      gap[0] = true;
      return List.of();
    } catch (IOException e) {
      LOG.info("Sampling source {}: HTML route {} failed, skipped: {}", s.id(), route.id(), e.toString());
      return List.of();
    }
    List<SampleArticle> out = new ArrayList<>();
    int later = 0;
    for (Entry e : entries) {
      if (out.size() == ENOUGH) break;
      String title = TitleText.clean(e.title());
      if (title == null || title.isBlank()) continue;
      String jats = FeedAbstracts.toJats(e.abstractHtml(), title);
      if (jats != null) {
        out.add(new SampleArticle(title, null, jats));
        continue;
      }
      String text = null;
      if (e.pdfUrl() != null) {
        SamplePdfText.Result r = pdfText.text(e.pdfUrl());
        if (r.unavailable()) {
          LOG.info("Sampling source {}: HTML route {} has no abstracts and no PDF text can be had", s.id(),
              route.id());
          gap[0] = true;
          return List.of();
        }
        if (r.later()) {
          later++;
          continue;
        }
        text = r.text();
      }
      out.add(new SampleArticle(title, text, null));
    }
    if (later > 0 && out.size() < ENOUGH) {
      if (!settle) throw new PdfHostBusy(outage.retryAt());
      if (out.isEmpty()) {
        // not one article read: no measure of the journal, not even a small one
        gap[0] = true;
        return out;
      }
      LOG.info("Sampling source {}: HTML route {}: the PDF host stayed busy, {} articles are the sample", s.id(),
          route.id(), out.size());
    }
    return out;
  }

  private static boolean recent(Work w, LocalDate from) {
    if (w.publicationDate() != null) return !w.publicationDate().isBefore(from);
    return w.year() != null && w.year() >= from.getYear();
  }

  private List<SampleArticle> europePmc(List<String> issns, LocalDate from) {
    String query = EuropePmcSearchClient.issnQuery(issns) + " AND FIRST_PDATE:[" + from + " TO "
        + LocalDate.now(clock.withZone(ZoneOffset.UTC)) + "]";
    List<SampleArticle> out = new ArrayList<>();
    for (JsonNode r : europePmc.first(query, "P_PDATE_D desc", MAX).results()) {
      HarvestedWork hw = EuropePmcLayer.toHarvested(r, 0);
      if (hw != null) add(out, hw.work().title(), hw.work().abstractText(), hw.work().abstractJats());
    }
    return out;
  }

  private List<SampleArticle> openAlex(String sourceId, LocalDate from) {
    List<SampleArticle> out = new ArrayList<>();
    for (JsonNode w : openAlex.recentWorks(sourceId, from, MAX)) {
      WorkRecord r = OpenAlexWorks.parse(w);
      add(out, r.title(), r.abstractText(), r.abstractJats());
    }
    return out;
  }

  private static void add(List<SampleArticle> out, @Nullable String title, @Nullable String abs,
      @Nullable String jats) {
    String t = TitleText.clean(title);
    if (t == null || t.isBlank() || out.size() >= MAX) return;
    out.add(new SampleArticle(t, abs, jats));
  }

  private static @Nullable String text(JsonNode n, String field) {
    JsonNode v = n.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }
}
