package org.catalogueoflife.garrulus.indexer.registry;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.crossref.CrossrefClient;
import org.catalogueoflife.garrulus.indexer.lookup.ExcludedHosts;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Turns what a user registered into the journal's identity, for {@link CandidateRegistry#offer}:
 * <ul>
 *   <li>ISSN: as given (web normalised it);</li>
 *   <li>DOI of an article: Crossref's record of the work (its ISSNs, container title and publisher), else OpenAlex's
 *   (the source of its primary location), else reason {@code DOI_UNKNOWN};</li>
 *   <li>URL: the page through {@link JournalPage} (public hosts only, redirects checked hop by hop). ISSNs from the
 *   {@code citation_issn}, {@code prism.issn}, {@code prism.eissn} and {@code dc.identifier} metas, else the first
 *   three in the page's text, else from a Magtech path ({@code /EN/<ISSN>/…}); title from
 *   {@code citation_journal_title} or {@code og:site_name}. A Magtech site ("Powered by Beijing Magtech" or the Magtech
 *   path) gives a MAGTECH route hint, an Open Journal Systems page ({@code <meta name="generator">}) an OAI hint on
 *   the journal's {@code /oai}; the page's feed link adds a FEED hint (OJS gateway RSS, else the first feed; only on
 *   the page's own host, never on an excluded host or a trusted authority, never a WordPress {@code /feed/} or
 *   {@code ?feed=}). An address on an excluded host ({@link ExcludedHosts}) is not fetched: {@code PAGE_UNREACHABLE}. Nothing is fetched for the hints. No ISSN gives reason {@code NO_ISSN_FOUND}; the page's own reasons pass through.</li>
 * </ul>
 * Crossref and OpenAlex failures propagate (the caller defers an outage); a spent OpenAlex budget defers too.
 */
@Component
public class RegistrationResolver {

  public static final String DOI_UNKNOWN = "DOI_UNKNOWN";
  public static final String LOOKUP_FAILED = "LOOKUP_FAILED";
  private static final Logger LOG = LoggerFactory.getLogger(RegistrationResolver.class);

  /** What the registration names: the journal's ISSNs and what else was learnt, or the reason it is not known. */
  public record Resolution(List<String> issns, @Nullable String title, @Nullable String publisher,
      @Nullable String openalexId, List<RouteHint> routes, @Nullable String reason) {
    static Resolution failed(String reason) {
      return new Resolution(List.of(), null, null, null, List.of(), reason);
    }
  }

  private final CrossrefClient crossref;
  private final OpenAlexClient openalex;
  private final JournalPage page;
  private final ExcludedHosts excluded;

  public RegistrationResolver(CrossrefClient crossref, OpenAlexClient openalex, JournalPage page,
      ExcludedHosts excluded) {
    this.crossref = crossref;
    this.openalex = openalex;
    this.page = page;
    this.excluded = excluded;
  }

  public Resolution resolve(String kind, String input) {
    return switch (kind) {
      case "ISSN" -> {
        String issn = Issn.normalise(input);
        yield issn == null ? Resolution.failed(JournalPage.NO_ISSN_FOUND)
            : new Resolution(List.of(issn), null, null, null, List.of(), null);
      }
      case "DOI" -> doi(input);
      case "URL" -> url(input);
      default -> throw new IllegalArgumentException("Unknown registration kind " + kind);
    };
  }

  private Resolution doi(String input) {
    String doi = IdScheme.DOI.normalise(input);
    if (doi == null) return Resolution.failed(DOI_UNKNOWN);
    Optional<JsonNode> work = crossref.work(doi);
    if (work.isPresent()) {
      List<String> issns = issns(work.get().path("ISSN"));
      if (!issns.isEmpty()) {
        return new Resolution(issns, first(work.get().path("container-title")), text(work.get().path("publisher")),
            null, List.of(), null);
      }
    }
    Optional<JsonNode> oa;
    try {
      oa = openalex.work("doi:" + doi);
    } catch (BudgetExhaustedException e) {
      throw new ServiceOutageException("api.openalex.org (budget)", e.retryAt(), e);
    }
    JsonNode src = oa.map(w -> w.path("primary_location").path("source")).orElse(null);
    if (src == null || !src.isObject()) return Resolution.failed(DOI_UNKNOWN);
    LinkedHashSet<String> issns = new LinkedHashSet<>(issns(src.path("issn")));
    String l = Issn.normalise(text(src.path("issn_l")));
    if (l != null) issns.add(l);
    String id = IdScheme.OPENALEX.normalise(text(src.path("id")));
    if (issns.isEmpty() && id == null) return Resolution.failed(DOI_UNKNOWN);
    return new Resolution(List.copyOf(issns), text(src.path("display_name")),
        text(src.path("host_organization_name")), id, List.of(), null);
  }

  private Resolution url(String input) {
    URI start;
    try {
      start = new URI(input.strip());
    } catch (URISyntaxException e) {
      return Resolution.failed(JournalPage.PAGE_UNREACHABLE);
    }
    JournalPage.Fetched f = page.fetch(start, excluded::excluded);
    if (JournalPage.EXCLUDED_HOST.equals(f.reason())) {
      // nothing is fetched from an excluded host (garrulus.discovery.feeds.exclude-hosts), not even for a registration
      LOG.info("Registered page {} not fetched: an excluded host", start);
      return Resolution.failed(JournalPage.PAGE_UNREACHABLE);
    }
    if (f.reason() != null || f.html() == null) {
      return Resolution.failed(f.reason() == null ? JournalPage.PAGE_UNREACHABLE : f.reason());
    }
    // the FEED hint: never on an excluded host or a trusted authority (it is fetched after the promotion unfiltered)
    return readPage(f.uri(), f.html(), u -> excluded.excluded(u) || page.trusts(u));
  }

  static Resolution readPage(URI uri, String html) {
    return readPage(uri, html, u -> false);
  }

  /**
   * The journal a page names, read as {@link PageFacts}: at most {@value PageFacts#MAX_ISSNS} ISSNs, a title of at most
   * {@value PageFacts#MAX_TITLE} code points, the route hints. A page that takes longer than
   * {@link PageFacts#PARSE_BUDGET} is {@code LOOKUP_FAILED}; one without an ISSN {@code NO_ISSN_FOUND}.
   */
  static Resolution readPage(URI uri, String html, Predicate<URI> refusedFeed) {
    PageFacts facts;
    try {
      facts = PageFacts.read(uri, html, refusedFeed);
    } catch (PageMarkup.TooSlow e) {
      LOG.warn("Registered page {}: reading it took longer than {}", uri, PageFacts.PARSE_BUDGET);
      return Resolution.failed(LOOKUP_FAILED);
    }
    if (facts.issns().isEmpty()) return Resolution.failed(JournalPage.NO_ISSN_FOUND);
    return new Resolution(facts.issns(), facts.title(), null, null, facts.hints(), null);
  }

  private static List<String> issns(JsonNode arr) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    arr.forEach(n -> {
      String i = Issn.normalise(n.asString(""));
      if (i != null) out.add(i);
    });
    return List.copyOf(out);
  }

  private static @Nullable String first(JsonNode arr) {
    for (JsonNode n : arr) {
      String t = text(n);
      if (t != null) return t;
    }
    return null;
  }

  private static @Nullable String text(JsonNode n) {
    if (n == null || n.isNull() || n.isMissingNode()) return null;
    String s = n.asString("").strip();
    return s.isEmpty() ? null : s;
  }
}
