package org.catalogueoflife.garrulus.web.api.public_;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import life.catalogue.api.vocab.TaxGroup;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.search.query.WorkSearch;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.content.Content;
import org.catalogueoflife.garrulus.store.content.ContentMapper;
import org.catalogueoflife.garrulus.store.discipline.Discipline;
import org.catalogueoflife.garrulus.store.discipline.DisciplineMapper;
import org.catalogueoflife.garrulus.store.ident.IdentifierLink;
import org.catalogueoflife.garrulus.store.ident.WorkSightingMapper;
import org.catalogueoflife.garrulus.store.index.ContextRow;
import org.catalogueoflife.garrulus.store.index.IndexMapper;
import org.catalogueoflife.garrulus.store.index.MentionRow;
import org.catalogueoflife.garrulus.store.lang.WorkTextMapper;
import org.catalogueoflife.garrulus.store.search.MainNameRow;
import org.catalogueoflife.garrulus.store.search.SearchMapper;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.catalogueoflife.garrulus.store.search.TitleMentionRow;
import org.catalogueoflife.garrulus.store.search.WorkHit;
import org.catalogueoflife.garrulus.store.search.WorkNameRow;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.catalogueoflife.garrulus.store.work.WorkUpsert;
import org.catalogueoflife.garrulus.web.api.public_.dto.Author;
import org.catalogueoflife.garrulus.web.api.public_.dto.ContextDto;
import org.catalogueoflife.garrulus.web.api.public_.dto.MentionSpan;
import org.catalogueoflife.garrulus.web.api.public_.dto.NameDetail;
import org.catalogueoflife.garrulus.web.api.public_.dto.NameRef;
import org.catalogueoflife.garrulus.web.api.public_.dto.Provenance;
import org.catalogueoflife.garrulus.web.api.public_.dto.SourceRef;
import org.catalogueoflife.garrulus.web.api.public_.dto.TaxonRef;
import org.catalogueoflife.garrulus.web.api.public_.dto.TextBlock;
import org.catalogueoflife.garrulus.web.api.public_.dto.WorkDetail;
import org.catalogueoflife.garrulus.web.api.public_.dto.WorkPage;
import org.catalogueoflife.garrulus.web.api.public_.dto.WorkSummary;
import org.gbif.nameparser.api.NomCode;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

/**
 * The public, unauthenticated read API for works: search with filters and facets, and the article. Only works in
 * state INDEXED or NOTIFIED exist here. Nothing is written.
 */
@RestController
public class WorkController {

  private static final Logger LOG = LoggerFactory.getLogger(WorkController.class);

  static final int MAX_LIMIT = 100;
  static final int MAX_OFFSET = 10_000;
  /**
   * The longest {@code q}, in characters: a query of more words could pass Elasticsearch's clause limit
   * ({@code indices.query.bool.max_clause_count}), whose refusal would be answered as "search is unavailable".
   */
  static final int MAX_QUERY_LENGTH = 500;
  public static final Set<String> CODES = enumNames(NomCode.values());
  public static final Set<String> TAXGROUPS = enumNames(TaxGroup.values());
  /** The {@code taxgroup} value that selects works whose main subjects have no group (the facet shows them as ''). */
  static final String TAXGROUP_NONE = "none";
  public static final Set<String> OA = Set.of("DIAMOND", "GOLD", "HYBRID", "CLOSED");
  private static final Set<String> FACETS = Set.copyOf(WorkSearch.FACETS);

  private final SearchMapper search;
  private final WorkMapper works;
  private final SourceMapper sources;
  private final ContentMapper contents;
  private final IndexMapper index;
  private final BlobStore blobs;
  private final DisciplineMapper disciplines;
  private final IdentifierViews identifiers;
  private final WorkTextMapper texts;
  private final WorkSearch workSearch;
  private final WorkSightingMapper sightings;
  private final CollectionParam collectionParam;

  public WorkController(SearchMapper search, WorkMapper works, SourceMapper sources, ContentMapper contents,
      IndexMapper index, BlobStore blobs, DisciplineMapper disciplines, IdentifierViews identifiers,
      WorkTextMapper texts, WorkSearch workSearch, WorkSightingMapper sightings, CollectionParam collectionParam) {
    this.collectionParam = collectionParam;
    this.sightings = sightings;
    this.workSearch = workSearch;
    this.texts = texts;
    this.identifiers = identifiers;
    this.disciplines = disciplines;
    this.search = search;
    this.works = works;
    this.sources = sources;
    this.contents = contents;
    this.index = index;
    this.blobs = blobs;
  }

  private static <E extends Enum<E>> Set<String> enumNames(E[] values) {
    return java.util.Arrays.stream(values).map(Enum::name).collect(Collectors.toUnmodifiableSet());
  }

  @GetMapping("/api/works")
  public WorkPage list(
      @RequestParam(required = false) @Nullable String taxon,
      @RequestParam(required = false) @Nullable Long name,
      @RequestParam(required = false) @Nullable String code,
      @RequestParam(required = false) @Nullable String taxgroup,
      @RequestParam(required = false) @Nullable String subfield,
      @RequestParam(required = false) @Nullable String discipline,
      @RequestParam(name = "level", required = false) @Nullable List<String> level,
      @RequestParam(required = false) @Nullable String oa,
      @RequestParam(required = false) @Nullable String country,
      @RequestParam(required = false) @Nullable Long source,
      @RequestParam(required = false) @Nullable String collection,
      @RequestParam(required = false) @Nullable Integer yearFrom,
      @RequestParam(required = false) @Nullable Integer yearTo,
      @RequestParam(required = false) @Nullable Boolean hasActs,
      @RequestParam(required = false) @Nullable Boolean hasNames,
      @RequestParam(required = false) @Nullable Boolean hasSpecies,
      @RequestParam(required = false) @Nullable String actType,
      @RequestParam(defaultValue = "false") boolean mainSubjectOnly,
      @RequestParam(required = false) @Nullable String q,
      @RequestParam(required = false) @Nullable String identifier,
      @RequestParam(name = "mentionedIn", required = false) @Nullable List<String> mentionedIn,
      @RequestParam(name = "language", required = false) @Nullable List<String> language,
      @RequestParam(defaultValue = "20") int limit,
      @RequestParam(defaultValue = "0") int offset,
      @RequestParam(name = "facet", required = false) @Nullable List<String> facet) {
    checkPaging(limit, offset);
    if (q != null && q.length() > MAX_QUERY_LENGTH) {
      throw bad("q must be at most " + MAX_QUERY_LENGTH + " characters");
    }
    requireOneOf("code", code, CODES);
    boolean taxgroupNone = taxgroup != null && taxgroup.strip().equalsIgnoreCase(TAXGROUP_NONE);
    if (taxgroupNone) {
      taxgroup = null;
    }
    requireOneOf("taxgroup", taxgroup, TAXGROUPS);
    requireOneOf("oa", oa, OA);
    List<String> facets = facet == null ? List.of() : facet.stream().distinct().toList();
    for (String f : facets) {
      requireOneOf("facet", f, FACETS);
    }
    WorkFilter f = WorkFilter.builder().taxon(blankToNull(taxon)).name(name).code(code).taxgroup(taxgroup).taxgroupNone(taxgroupNone)
        .subfield(discipline(subfield, discipline)).level(LevelParam.parse(level)).oa(oa)
        .country(blankToNull(country)).source(source == null ? null : sources.survivorOrSelf(source))
        .collection(collectionParam.check(collection))
        .yearFrom(yearFrom).yearTo(yearTo).hasActs(hasActs).hasNames(hasNames).hasSpecies(hasSpecies)
        .actType(blankToNull(actType)).mainSubjectOnly(mainSubjectOnly).q(blankToNull(q))
        .identifier(identifiers.parseWorkFilter(identifier)).mentionedIn(MentionedInParam.parse(mentionedIn))
        .languages(LanguageParam.parse(language)).build();
    return page(f, limit, offset, facets);
  }

  /** {@code discipline} is the alias of {@code subfield}; either resolves through replaced_by; 400 if both differ. */
  private @Nullable String discipline(@Nullable String subfield, @Nullable String discipline) {
    String a = blankToNull(subfield);
    String b = blankToNull(discipline);
    if (a != null && b != null && !a.equals(b)) {
      throw bad("subfield and discipline are the same filter; give one of them or the same value");
    }
    String code = a != null ? a : b;
    if (code == null) return null;
    return Discipline.resolve(disciplines.replacements(), code);
  }

  public static void checkPaging(int limit, int offset) {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw bad("limit must be 1.." + MAX_LIMIT);
    }
    if (offset < 0 || offset > MAX_OFFSET) {
      throw bad("offset must be 0.." + MAX_OFFSET);
    }
  }

  /**
   * The search, count and facets of one filter: the code path of /api/works, shared by the taxon and source endpoints.
   * Elasticsearch gives the ids of the page in order, the total and the facets; the rows come from Postgres by id. An id
   * Postgres no longer lists (the index is a moment behind) is skipped; the total stays Elasticsearch's.
   */
  WorkPage page(WorkFilter f, int limit, int offset, List<String> facets) {
    WorkSearch.SearchResult found = workSearch.page(f, limit, offset, facets);
    List<WorkHit> hits = found.ids().isEmpty() ? List.of() : inOrder(found.ids(), search.byIds(found.ids()));
    return new WorkPage(found.total(), limit, offset, summarise(hits), found.facets());
  }

  /** The hits in the order of the ids; an id without a hit is skipped. */
  static List<WorkHit> inOrder(List<Long> ids, List<WorkHit> hits) {
    Map<Long, WorkHit> byId = new LinkedHashMap<>();
    for (WorkHit h : hits) {
      byId.put(h.id(), h);
    }
    List<WorkHit> out = new ArrayList<>(ids.size());
    for (Long id : ids) {
      WorkHit h = byId.get(id);
      if (h != null) {
        out.add(h);
      }
    }
    return out;
  }

  /** The summaries of the listed works among the ids, by work id; works that are not listed are absent. */
  public Map<Long, WorkSummary> summaries(java.util.Collection<Long> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    return summarise(search.byIds(ids)).stream().collect(Collectors.toMap(WorkSummary::id, w -> w));
  }

  private List<WorkSummary> summarise(List<WorkHit> hits) {
    Map<Long, List<NameRef>> mainNames = hits.isEmpty() ? Map.of()
        : search.mainNames(hits.stream().map(WorkHit::id).toList()).stream().collect(
            Collectors.groupingBy(MainNameRow::workId, LinkedHashMap::new,
                Collectors.mapping(r -> new NameRef(r.nameStringId(), r.name(), r.placementMethod(), r.usageId(), r.kind(),
                    r.rank(), r.usageRank(), r.actTypes()),
                    Collectors.toList())));
    Map<Long, List<TitleMentionRow>> titles = hits.isEmpty() ? Map.of()
        : search.titleMentions(hits.stream().map(WorkHit::id).toList()).stream().collect(
            Collectors.groupingBy(TitleMentionRow::workId));
    return hits.stream().map(h -> summary(h, mainNames.getOrDefault(h.id(), List.of()),
        TextSpans.locate(h.title(), titles.getOrDefault(h.id(), List.of())))).toList();
  }

  @GetMapping("/api/works/{id}")
  public WorkDetail get(@PathVariable long id) {
    Work w = search.isIndexed(id) ? works.get(id) : null;
    if (w == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no work " + id);
    }
    Source src = w.sourceId() == null ? null : sources.get(w.sourceId());
    Optional<Content> full = Content.newestFullText(contents.listByWork(id));
    boolean retained = full.isPresent() && Boolean.TRUE.equals(full.get().retained());
    String licence = full.isPresent() && full.get().license() != null ? full.get().license() : w.license();

    List<NameDetail> names = search.workNames(id).stream().map(WorkController::nameDetail).toList();
    List<MentionRow> mentions = index.mentions(id);
    List<ContextDto> contexts = index.contexts(id).stream().map(WorkController::context).toList();
    List<TextBlock> text = retained ? text(id, full.get(), mentions) : null;
    var versions = texts.forWork(id);
    Shown shown = shownAbstract(w);
    String abstractText = shown.text();
    List<IdentifierLink> workIds = identifiers.work(id, w.doi());
    List<MentionSpan> abstractMentions = TextSpans.locate(abstractText, WorkMentions.inBlocks(mentions, "ABSTRACT"));

    return new WorkDetail(w.id(), w.doi(), w.title(), w.year() == null ? null : (int) w.year(), w.publicationDate(),
        src == null ? null : new SourceRef(src.id(), src.title()), authors(w.authors()), w.volume(), w.issue(),
        w.pages(), w.language(), w.type(), w.oaStatus(), w.bestOaUrl(), abstractText, licence, retained,
        w.textLevel(), Boolean.TRUE.equals(w.hasActs()), w.codes() == null ? List.of() : w.codes(),
        w.taxgroups() == null ? List.of() : w.taxgroups(), names, contexts, text,
        TextSpans.locate(w.title(), search.titleMentions(List.of(id))),
        abstractMentions, ActSpans.locate(abstractText, abstractMentions),
        text == null ? WorkMentions.bodySnippets(names, mentions) : List.of(), workIds,
        w.languageSource(), w.titleLang(), w.abstractLang(), TextVersions.of(versions, "TITLE"),
        TextVersions.of(versions, "ABSTRACT"), provenance(w, shown, full, workIds));
  }

  /** Sightings, metadata owner, the source of the abstract the page shows and (only for a full text work) its route. */
  private Provenance provenance(Work w, Shown shown, Optional<Content> full, List<IdentifierLink> workIds) {
    String route = "FULLTEXT".equals(w.textLevel()) && full.isPresent() ? full.get().route() : null;
    return ProvenanceBuilder.build(sightings.forWork(w.id()), w.metaLayer(), shown.source(), route, workIds);
  }

  /** The abstract the page shows and the stored source it came from. */
  private record Shown(@Nullable String text, @Nullable String source) {}

  /**
   * The Crossref JATS abstract as plain paragraphs, else the OpenAlex abstract: the finder reads them in that order too,
   * so the abstract mentions are found in the text they came from, and JATS keeps the paragraphs. The source is the
   * stored one of whichever is shown ({@code abstract_jats_source} or {@code abstract_source}); none without an abstract.
   */
  private static Shown shownAbstract(Work w) {
    String jats = JatsAbstract.plain(WorkUpsert.usableJats(w));
    if (jats != null) {
      return new Shown(jats, w.abstractJatsSource());
    }
    if (w.abstractText() != null && !w.abstractText().isBlank()) {
      return new Shown(w.abstractText(), w.abstractSource());
    }
    return new Shown(null, null);
  }

  /** The blocks of the retained document with their mention spans, or null if the blob is gone or unreadable, or if it is not the document the names were found in (names_doc_sha). */
  private @Nullable List<TextBlock> text(long workId, Content row, List<MentionRow> mentions) {
    // the mention offsets belong to the document the finder saw; serve text only if that is this document
    if (row.docSha256() == null || !row.docSha256().equals(search.namesDocSha(workId))) {
      return null;
    }
    Optional<byte[]> json = blobs.get(row.docSha256());
    if (json.isEmpty()) {
      return null;
    }
    Document doc;
    try {
      doc = FinderJson.mapper().readValue(json.get(), Document.class);
    } catch (RuntimeException e) {
      LOG.warn("Unreadable document {}: {}", row.docSha256(), e.toString());
      return null;
    }
    Map<String, List<MentionSpan>> byBlock = new LinkedHashMap<>();
    for (MentionRow m : mentions) {
      byBlock.computeIfAbsent(m.blockId(), k -> new ArrayList<>()).add(
          new MentionSpan(m.id(), m.nameStringId(), m.startCp(), m.endCp(), m.verbatim(), m.actType()));
    }
    List<TextBlock> out = new ArrayList<>();
    for (Block b : doc.blocks()) {
      List<MentionSpan> spans = byBlock.getOrDefault(b.id(), List.of()).stream()
          .sorted(java.util.Comparator.comparingInt(MentionSpan::startCp).thenComparingInt(MentionSpan::endCp)).toList();
      out.add(new TextBlock(b.id(), b.type().name(), b.level(), b.sectionPath(), b.text(), spans,
          ActSpans.locate(b.text(), spans)));
    }
    return out;
  }

  private static NameDetail nameDetail(WorkNameRow r) {
    List<TaxonRef> classification = List.of();
    try {
      classification = FinderJson.mapper().readValue(r.classification(), new TypeReference<List<TaxonRef>>() {});
    } catch (RuntimeException e) {
      LOG.warn("Unreadable classification of name {}: {}", r.nameStringId(), e.toString());
    }
    return new NameDetail(r.nameStringId(), r.name(), r.kind(), r.rank(), r.placementMethod(), r.usageId(),
        r.usageName(), r.usageRank(), r.usageStatus(), r.code(), r.taxgroup(), r.salience(), r.mainSubject(),
        r.onlyReference(), r.mentionCount(), r.actTypes(), r.bestSnippet(), classification, r.inTitle(), r.inAbstract(),
        r.inHeading(), r.bodyCount());
  }

  private static ContextDto context(ContextRow c) {
    JsonNode ranks = FinderJson.mapper().readTree(c.ranks());
    return new ContextDto(c.localId(), c.verbatim(), ranks, c.scope(), c.blockId(), c.untilBlockId());
  }

  private static WorkSummary summary(WorkHit h, List<NameRef> mainNames, List<MentionSpan> titleMentions) {
    List<Author> all = authors(h.authors());
    return new WorkSummary(h.id(), h.doi(), h.title(), h.year(), h.publicationDate(),
        h.sourceId() == null ? null : new SourceRef(h.sourceId(), h.sourceTitle()),
        all.stream().limit(3).map(Author::name).toList(), all.size(), h.textLevel(), h.hasActs(),
        mainNames.size() > 5 ? mainNames.subList(0, 5) : mainNames, h.volume(), h.issue(), h.pages(),
        titleMentions, h.language(), h.titleLang(), h.titleEn(), h.titleEnKind(),
        h.taxgroups() == null ? List.of() : h.taxgroups());
  }

  static List<Author> authors(@Nullable String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      return FinderJson.mapper().readValue(json, new TypeReference<List<Author>>() {});
    } catch (RuntimeException e) {
      LOG.warn("Unreadable authors json: {}", e.toString());
      return List.of();
    }
  }

  private static @Nullable String blankToNull(@Nullable String s) {
    return s == null || s.isBlank() ? null : s.strip();
  }

  public static void requireOneOf(String param, @Nullable String value, Set<String> allowed) {
    if (value != null && !allowed.contains(value)) {
      throw bad("unknown " + param + " " + value);
    }
  }

  public static ResponseStatusException bad(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }
}
