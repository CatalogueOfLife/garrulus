package org.catalogueoflife.garrulus.web.feed;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import life.catalogue.api.vocab.TaxGroup;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.search.query.WorkSearch;
import org.catalogueoflife.garrulus.store.account.Hit;
import org.catalogueoflife.garrulus.store.account.HitMapper;
import org.catalogueoflife.garrulus.store.account.Subscription;
import org.catalogueoflife.garrulus.store.account.SubscriptionMapper;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.names.NameMapper;
import org.catalogueoflife.garrulus.store.search.FeedRow;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.web.api.public_.EnglishTitle;
import org.catalogueoflife.garrulus.web.api.public_.LevelParam;
import org.catalogueoflife.garrulus.web.api.public_.MentionedInParam;
import org.catalogueoflife.garrulus.web.digest.HitNames;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriUtils;

/**
 * Atom feeds. Public feeds (taxon, source, collection, name, taxgroup) list the works indexed for the target, published in the last
 * {@code garrulus.feeds.window-days} days, 50 at most, newest first_indexed_at first; {@code mentionedIn},
 * {@code hasActs} and the repeatable {@code level} filter them as on {@code /api/works} ({@code hasActs=true}: works with nomenclatural acts). The private feed
 * {@code /feeds/s/{token}.atom} lists the hits of one subscription, one entry per hit (id {@code /work/{id}#hit-{hitId}},
 * updated = the hit's created), so a NEW_NAMES hit of a work already listed is a new entry; its token is the only
 * credential. No cookies are set and no email address is written.
 */
@RestController
public class FeedController {

  static final int LIMIT = 50;
  static final MediaType ATOM = MediaType.parseMediaType("application/atom+xml;charset=UTF-8");
  private static final Set<String> PUBLIC_TIERS = Set.of("FOLLOWED");

  private final SearchMapper search;
  private final WorkSearch workSearch;
  private final SourceMapper sources;
  private final CollectionMapper collections;
  private final NameMapper names;
  private final SubscriptionMapper subscriptions;
  private final HitMapper hits;
  private final String publicUrl;
  private final int windowDays;

  public FeedController(SearchMapper search, WorkSearch workSearch, SourceMapper sources, CollectionMapper collections, NameMapper names,
      SubscriptionMapper subscriptions, HitMapper hits, @Value("${garrulus.public-url}") String publicUrl,
      @Value("${garrulus.feeds.window-days}") int windowDays) {
    this.search = search;
    this.workSearch = workSearch;
    this.sources = sources;
    this.collections = collections;
    this.names = names;
    this.subscriptions = subscriptions;
    this.hits = hits;
    this.publicUrl = publicUrl.strip().replaceAll("/+$", "");
    this.windowDays = windowDays;
  }

  @GetMapping("/feeds/taxon/{colId}.atom")
  public ResponseEntity<byte[]> taxon(@PathVariable String colId,
      @RequestParam(name = "mentionedIn", required = false) List<String> mentionedIn,
      @RequestParam(name = "hasActs", required = false) Boolean hasActs,
      @RequestParam(name = "level", required = false) List<String> level) {
    // a COL id cannot be checked without calling CLB: an unknown one is an empty feed
    return publicFeed("taxon/" + colId, "taxon " + colId,
        filter(colId, null, null, null, true, mentionedIn, hasActs, level));
  }

  @GetMapping("/feeds/source/{id}.atom")
  public ResponseEntity<byte[]> source(@PathVariable long id,
      @RequestParam(name = "mentionedIn", required = false) List<String> mentionedIn,
      @RequestParam(name = "hasActs", required = false) Boolean hasActs,
      @RequestParam(name = "level", required = false) List<String> level) {
    Source s = sources.getOrSurvivor(id); // a merged journal's feed is the survivor's
    if (s == null || !Boolean.TRUE.equals(s.active()) || !PUBLIC_TIERS.contains(s.tier())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no source " + id);
    }
    return publicFeed("source/" + s.id(), s.title(), filter(null, null, null, s.id(), false, mentionedIn, hasActs, level));
  }

  @GetMapping("/feeds/collection/{slug}.atom")
  public ResponseEntity<byte[]> collection(@PathVariable String slug,
      @RequestParam(name = "mentionedIn", required = false) List<String> mentionedIn,
      @RequestParam(name = "hasActs", required = false) Boolean hasActs,
      @RequestParam(name = "level", required = false) List<String> level) {
    Collection c = collections.bySlug(slug); // the slug as given: no case folding
    if (c == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no collection " + slug);
    }
    WorkFilter f = WorkFilter.builder().collection(c.slug()).mentionedIn(MentionedInParam.parse(mentionedIn)).hasActs(hasActs)
        .level(LevelParam.parse(level)).build();
    return publicFeed("collection/" + c.slug(), c.title(), f);
  }

  @GetMapping("/feeds/name/{id}.atom")
  public ResponseEntity<byte[]> name(@PathVariable long id,
      @RequestParam(name = "mentionedIn", required = false) List<String> mentionedIn,
      @RequestParam(name = "hasActs", required = false) Boolean hasActs,
      @RequestParam(name = "level", required = false) List<String> level) {
    var n = names.get(id);
    if (n == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no name " + id);
    }
    return publicFeed("name/" + id, n.name(), filter(null, id, null, null, false, mentionedIn, hasActs, level));
  }

  @GetMapping("/feeds/taxgroup/{group}.atom")
  public ResponseEntity<byte[]> taxgroup(@PathVariable String group,
      @RequestParam(name = "mentionedIn", required = false) List<String> mentionedIn,
      @RequestParam(name = "hasActs", required = false) Boolean hasActs,
      @RequestParam(name = "level", required = false) List<String> level) {
    try {
      TaxGroup.valueOf(group);
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no taxgroup " + group);
    }
    return publicFeed("taxgroup/" + group, group, filter(null, null, group, null, true, mentionedIn, hasActs, level));
  }

  @GetMapping("/feeds/s/{token}.atom")
  public ResponseEntity<byte[]> subscription(@PathVariable String token) {
    Subscription sub = subscriptions.byFeedToken(token);
    if (sub == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no feed");
    }
    List<Hit> rows = hits.newest(sub.id(), null, LIMIT);
    Map<Long, FeedRow> works = rows.isEmpty() ? Map.of() : search.feedByIds(rows.stream().map(Hit::workId).toList())
        .stream().collect(Collectors.toMap(FeedRow::id, Function.identity()));
    List<AtomWriter.Entry> entries = new ArrayList<>();
    for (Hit h : rows) {
      FeedRow w = works.get(h.workId());
      if (w != null) {
        AtomWriter.Entry e = entry(w, hitLines(h));
        entries.add(new AtomWriter.Entry(e.id() + "#hit-" + h.id(), e.title(), e.link(), e.doiUrl(),
            h.created() == null ? e.updated() : h.created(), e.summary()));
      }
    }
    String self = publicUrl + "/feeds/s/" + token + ".atom";
    byte[] xml = AtomWriter.write(new AtomWriter.Feed(self, "Garrulus: " + sub.label(), newest(entries), entries));
    // the token is the only credential: keep the URL out of search engines and referrers
    return ResponseEntity.ok().contentType(ATOM).header("Cache-Control", "private, no-store")
        .header("X-Robots-Tag", "noindex").header("Referrer-Policy", "no-referrer").body(xml);
  }

  private static WorkFilter filter(String taxon, Long name, String taxgroup, Long source, boolean mainSubjectOnly,
      List<String> mentionedIn, Boolean hasActs, List<String> level) {
    return WorkFilter.builder().taxon(taxon).name(name).taxgroup(taxgroup).source(source).mainSubjectOnly(mainSubjectOnly)
        .mentionedIn(MentionedInParam.parse(mentionedIn)).hasActs(hasActs).level(LevelParam.parse(level)).build();
  }

  private ResponseEntity<byte[]> publicFeed(String path, String label, WorkFilter f) {
    List<Long> ids = workSearch.feed(f, windowDays, LIMIT);
    List<AtomWriter.Entry> entries = ids.isEmpty() ? List.of() : inOrder(ids, search.feedByIds(ids)).stream()
        .map(w -> entry(w, "")).toList();
    String self = publicUrl + "/feeds/" + path + ".atom";
    byte[] xml = AtomWriter.write(new AtomWriter.Feed(self, "Garrulus: " + label, newest(entries), entries));
    return ResponseEntity.ok().contentType(ATOM).header("Cache-Control", "public, max-age=900").body(xml);
  }

  /** The rows in the order of the ids; an id Postgres does not list any more is skipped. */
  private static List<FeedRow> inOrder(List<Long> ids, List<FeedRow> rows) {
    Map<Long, FeedRow> byId = rows.stream().collect(Collectors.toMap(FeedRow::id, Function.identity(), (a, b) -> a));
    return ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
  }

  /** Elasticsearch could not answer: the status alone, a feed reader has no use for a body. */
  @ExceptionHandler(SearchUnavailableException.class)
  ResponseEntity<Void> searchUnavailable() {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
  }

  private static Instant newest(List<AtomWriter.Entry> entries) {
    return entries.stream().map(AtomWriter.Entry::updated).max(Comparator.naturalOrder()).orElse(null);
  }

  private AtomWriter.Entry entry(FeedRow w, String hitLines) {
    String url = publicUrl + "/work/" + w.id();
    StringBuilder sum = new StringBuilder();
    String english = EnglishTitle.line(null, null, w.titleEn(), w.titleEnKind());
    if (w.sourceTitle() != null) {
      sum.append(w.sourceTitle());
    }
    LocalDate date = w.publicationDate();
    if (date != null) {
      sum.append(sum.isEmpty() ? "" : ", ").append(date);
    } else if (w.year() != null) {
      sum.append(sum.isEmpty() ? "" : ", ").append(w.year());
    }
    if (english != null) {
      sum.append(sum.isEmpty() ? "" : "\n").append(english);
    }
    if (!hitLines.isEmpty()) {
      sum.append(sum.isEmpty() ? "" : "\n").append(hitLines);
    }
    // DOIs may hold # ? < > or spaces (SICI): percent-encoded as a path, like the digest does
    String doi = w.doi() == null || w.doi().isBlank() ? null
        : "https://doi.org/" + UriUtils.encodePath(w.doi().strip(), StandardCharsets.UTF_8);
    return new AtomWriter.Entry(url, w.title() == null || w.title().isBlank() ? "(untitled)" : w.title(), url, doi,
        w.firstIndexedAt(), sum.toString());
  }

  /**
   * "Names: A (sp. nov.), B, +3 more", or "New names: ..." for a NEW_NAMES hit: acts first, then main subjects, at most
   * {@link HitNames#MAX} (the snapshot of a journal follow holds every name of a checklist).
   */
  private static String hitLines(Hit h) {
    HitNames.Shown names = HitNames.of(h).shown();
    if (names.isEmpty()) {
      return "";
    }
    return ("NEW_NAMES".equals(h.kind()) ? "New names: " : "Names: ") + names.text();
  }
}
