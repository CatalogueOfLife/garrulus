package org.catalogueoflife.garrulus.web.api.public_;

import java.net.URI;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.search.query.WorkSearch;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.web.api.public_.dto.CollectionRef;
import org.catalogueoflife.garrulus.web.api.public_.dto.SourceDetail;
import org.catalogueoflife.garrulus.web.api.public_.dto.SourceItem;
import org.catalogueoflife.garrulus.web.api.public_.dto.SourcePage;
import org.catalogueoflife.garrulus.web.api.public_.dto.SourceRef;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/** The journals that are followed: active sources of tier FOLLOWED. Candidates and excluded ones do not exist here. */
@RestController
public class SourceController {

  private static final Logger LOG = LoggerFactory.getLogger(SourceController.class);
  private static final Set<String> PUBLIC_TIERS = Set.of("FOLLOWED");
  private static final Set<String> STATUSES = Set.of("ACTIVE", "CEASED");
  static final int RECENT = 10;

  private final SourceMapper sources;
  private final WorkController works;
  private final WorkSearch search;
  private final IdentifierViews identifiers;
  private final CollectionParam collectionParam;
  private final CollectionMapper collections;

  public SourceController(SourceMapper sources, WorkController works, WorkSearch search, IdentifierViews identifiers,
      CollectionParam collectionParam, CollectionMapper collections) {
    this.collections = collections;
    this.collectionParam = collectionParam;
    this.identifiers = identifiers;
    this.search = search;
    this.sources = sources;
    this.works = works;
  }

  @GetMapping("/api/sources")
  public SourcePage list(@RequestParam(required = false) String q,
      @RequestParam(name = "level", required = false) List<String> level,
      @RequestParam(required = false) String publicationStatus,
      @RequestParam(name = "collection", required = false) String collection,
      @RequestParam(defaultValue = "20") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    WorkController.checkPaging(limit, offset);
    List<String> levels = LevelParam.parse(level);
    if (publicationStatus != null && !STATUSES.contains(publicationStatus)) {
      throw WorkController.bad("unknown publicationStatus " + publicationStatus);
    }
    String term = q == null || q.isBlank() ? null : q.strip();
    String slug = collectionParam.check(collection);
    List<SourceItem> items = sources.listPublic(term, levels, publicationStatus, slug, limit, offset).stream()
        .map(this::item).toList();
    return new SourcePage(sources.countPublic(term, levels, publicationStatus, slug), limit, offset, items);
  }

  @GetMapping("/api/sources/{id}")
  public SourceDetail get(@PathVariable long id) {
    // a journal merged into another answers with the survivor (its own id in the body, no HTTP redirect)
    Source s = sources.getOrSurvivor(id);
    if (s == null || !Boolean.TRUE.equals(s.active()) || !PUBLIC_TIERS.contains(s.tier())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
    }
    WorkFilter f = WorkFilter.builder().source(s.id()).build();
    return new SourceDetail(s.id(), s.title(), s.publisher(), s.issnL(), shownLevel(s), s.primarySubfield(),
        nn(s.subfields()), nn(s.taxgroups()), shares(s), nn(s.codes()), s.oaModel(), s.country(), s.speciesPerWork(),
        s.actShare(), s.worksPerYear(), s.publicationStatus(), s.ceasedReason(), s.lastIssueYear(), ref(sources, s),
        search.yearCounts(f), works.page(f, RECENT, 0, List.of()).results(), identifiers.source(s),
        search.sourceLanguages(s.id()), webHomepage(s.homepage()),
        collections.forSource(s.id()).stream().map(c -> new CollectionRef(c.slug(), c.title())).toList());
  }

  /** The homepage as a link the page may show: an http(s) URL with a host, else null (OpenAlex and DOAJ values are not checked). */
  static @Nullable String webHomepage(@Nullable String url) {
    if (url == null) return null;
    try {
      URI u = new URI(url.strip());
      String scheme = u.getScheme();
      boolean web = scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
      return web && u.getHost() != null && !u.getHost().isEmpty() ? u.toString() : null;
    } catch (java.net.URISyntaxException e) {
      return null;
    }
  }

  /** The continuing journal of a ceased source as a reference; null when none is set or it is not itself public. */
  public static SourceRef ref(SourceMapper sources, Source s) {
    if (s.continuedBy() == null) return null;
    Source c = sources.get(s.continuedBy());
    boolean open = c != null && Boolean.TRUE.equals(c.active()) && PUBLIC_TIERS.contains(c.tier());
    return open ? new SourceRef(c.id(), c.title()) : null;
  }

  private SourceItem item(Source s) {
    return new SourceItem(s.id(), s.title(), s.publisher(), shownLevel(s), s.primarySubfield(),
        nn(s.subfields()), nn(s.taxgroups()), nn(s.codes()), s.oaModel(), s.country(), s.speciesPerWork(), s.actShare(),
        s.worksPerYear(), s.publicationStatus(), s.ceasedReason(), s.lastIssueYear(), ref(sources, s));
  }

  /** The measured level as the API shows it: null when none was measured or it is {@code NONE}. */
  static @Nullable String shownLevel(Source s) {
    return s.level() == null || "NONE".equals(s.level()) ? null : s.level();
  }

  private static List<String> nn(List<String> l) {
    return l == null ? List.of() : l;
  }

  private static JsonNode shares(Source s) {
    if (s.taxgroupShares() == null) {
      return null;
    }
    try {
      return FinderJson.mapper().readTree(s.taxgroupShares());
    } catch (RuntimeException e) {
      LOG.warn("Unreadable taxgroup_shares of source {}: {}", s.id(), e.toString());
      return null;
    }
  }
}
