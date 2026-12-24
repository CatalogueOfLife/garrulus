package org.catalogueoflife.garrulus.store.work;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.ident.WorkSightingMapper;
import org.jspecify.annotations.Nullable;

/**
 * Finds or creates the single work row for a record arriving through one of the harvest layers.
 *
 * <p>Matching order, first hit wins: the record's DOI, its OpenAlex id, any other of its identifiers except the
 * weak {@code URL}, its {@code URL} among the works of the same source only (a web page can serve several articles and
 * one address can belong to different journals; the address of another journal's work is not recorded for the new
 * work, since an identifier belongs to one work; a work with another DOI never matches by URL; accepted limitation:
 * a DOI-less record that shares a page with an earlier article of its journal joins it, which is why the OAI mapper
 * leaves out listing pages), then a title
 * match (same source, same year, same {@link TitleKey}, the same first-author family name when both have authors,
 * never between two different DOIs; a record without a DOI joins nothing when the candidates hold two DOIs), then, for
 * a record without a DOI, the journal, year, volume and first page ({@link #byVolumePage}). Upserts
 * of the same title in the same source and year are serialised by a transaction-level advisory lock. A found row is locked ({@code FOR UPDATE}, so run the upsert inside the caller's
 * transaction) and merged field by field by layer precedence ({@link WorkMerger}); otherwise the record is inserted.
 * Every upsert then adds the record's identifiers and one sighting per layer. The work's DOI, OpenAlex id and PMCID
 * columns are mirrored into the identifiers and filled from them. Concurrent inserts are resolved by INSERT ... ON
 * CONFLICT DO NOTHING on the unique columns followed by a re-read and merge. The DOI is normalised and the title
 * cleaned of markup and entities ({@link TitleText}) before either.
 */
public class WorkUpsert {

  /**
   * {@code abstractChanged}: the effective abstract (the JATS one, else the plain text) of a work already past
   * DISCOVERED changed, so the content resolution that ran before has not seen it and should run again;
   * {@code abstractSha} is then the first 12 hex digits of the SHA-256 of the new effective abstract, else null.
   * {@code duplicateOf}: another work that holds one of the incoming identifiers (the lowest such id); the caller
   * enqueues MERGE_WORKS.
   * {@code teiAppeared}: {@code openalex_has_tei} went from false to true on a work past DISCOVERED whose text level is
   * not FULLTEXT, so the TEI route, which could not apply before, may now give its full text.
   * {@code licenceChanged}: the licence of a work past DISCOVERED changed, so what is kept of its full text was decided
   * under another one; the caller enqueues LICENCE_APPLY.
   */
  public record UpsertResult(long id, boolean created, boolean abstractChanged, @Nullable String abstractSha,
      @Nullable Long duplicateOf, boolean teiAppeared, boolean licenceChanged) {

    public UpsertResult(long id, boolean created, boolean abstractChanged, @Nullable String abstractSha,
        @Nullable Long duplicateOf) {
      this(id, created, abstractChanged, abstractSha, duplicateOf, false, false);
    }
  }

  private static final List<String> FIRST_SCHEMES = List.of(IdScheme.DOI.code(), IdScheme.OPENALEX.code());
  private static final int TRIES = 5;

  private final WorkMapper mapper;
  private final WorkIdentifierMapper identifiers;
  private final WorkSightingMapper sightings;

  public WorkUpsert(WorkMapper mapper, WorkIdentifierMapper identifiers, WorkSightingMapper sightings) {
    this.mapper = mapper;
    this.identifiers = identifiers;
    this.sightings = sightings;
  }

  /** Lower-cases and strips https://doi.org/, http://dx.doi.org/ (and the other resolver forms) and doi:. */
  public static @Nullable String normalizeDoi(@Nullable String doi) {
    if (doi == null) {
      return null;
    }
    String d = doi.strip().toLowerCase(Locale.ROOT);
    for (String prefix : new String[] {"https://doi.org/", "http://doi.org/", "https://dx.doi.org/",
        "http://dx.doi.org/", "doi:"}) {
      if (d.startsWith(prefix)) {
        d = d.substring(prefix.length()).strip();
        break;
      }
    }
    return d.isEmpty() ? null : d;
  }

  /**
   * Finds the work of the record (see the matching order) and merges the record into it, or inserts it. Writes the
   * identifiers and the layer's sighting. Throws IllegalArgumentException for a record without any identifier.
   */
  public UpsertResult upsert(Work in, Layer layer, List<Identifier> ids) {
    List<Identifier> all = identifiers(in, ids);
    Work incoming = normalized(in, all);
    TitleSlot slot = lockTitle(incoming);
    for (int i = 0; i < TRIES; i++) {
      Long found = find(incoming, all, slot);
      if (found == null) {
        Long id = mapper.insertIfAbsent(claimed(incoming, layer));
        if (id == null) {
          continue; // lost a race against a concurrent insert: re-read and merge
        }
        return new UpsertResult(id, true, false, null, record(id, incoming, layer, all));
      }
      Work existing = mapper.findForUpdate(found);
      if (existing == null) {
        continue; // merged away in the meantime
      }
      Work stored = withoutEmptyAuthors(existing);
      WorkMerger.Merged merged = WorkMerger.merge(stored, incoming, layer);
      if (merged.changed()) {
        mapper.updateMerged(merged.work());
      }
      String before = effectiveAbstract(stored);
      String after = effectiveAbstract(merged.work());
      String sha = after != null && !after.equals(before) && !"DISCOVERED".equals(stored.state())
          ? BlobStore.sha256(after).substring(0, 12) : null;
      boolean tei = !Boolean.TRUE.equals(stored.openalexHasTei()) && Boolean.TRUE.equals(merged.work().openalexHasTei())
          && !"DISCOVERED".equals(stored.state()) && !"FULLTEXT".equals(stored.textLevel());
      boolean licence = !Objects.equals(stored.license(), merged.work().license()) && !"DISCOVERED".equals(stored.state());
      return new UpsertResult(found, false, sha != null, sha, record(found, incoming, layer, all), tei, licence);
    }
    throw new IllegalStateException("Could not upsert work " + all);
  }

  /**
   * Inserts the record only when it matches no work (see the matching order), writes its identifiers and sighting and
   * returns the new id; an existing work is never touched. Losing a race against a concurrent insert also returns
   * empty.
   */
  public Optional<Long> insertIfNew(Work in, Layer layer, List<Identifier> ids) {
    List<Identifier> all = identifiers(in, ids);
    Work incoming = normalized(in, all);
    if (find(incoming, all, lockTitle(incoming)) != null) {
      return Optional.empty();
    }
    Long id = mapper.insertIfAbsent(claimed(incoming, layer));
    if (id == null) {
      return Optional.empty();
    }
    record(id, incoming, layer, all);
    return Optional.of(id);
  }

  /**
   * Writes the identifiers and the sighting of the work; returns another work holding one of the identifiers, but never
   * one with another DOI: MERGE_WORKS refuses such a pair, every night anew ({@link #twoDois}).
   */
  private @Nullable Long record(long id, Work incoming, Layer layer, List<Identifier> all) {
    identifiers.insertAll(id, all, layer.name());
    sightings.sight(id, layer.name(), incoming.sourceId());
    Long other = identifiers.findWorkIds(strong(all)).stream().filter(w -> w != id && !twoDois(id, w)).findFirst()
        .orElse(null);
    Long inSource = weakInSource(all, incoming).stream().filter(w -> w != id && !twoDois(id, w)).findFirst()
        .orElse(null);
    return other == null ? inSource : inSource == null ? other : Long.valueOf(Math.min(other, inSource));
  }

  /** Both works have a DOI and the DOIs differ. */
  private boolean twoDois(long a, long b) {
    Work one = mapper.get(a);
    Work two = mapper.get(b);
    return one != null && two != null && one.doi() != null && two.doi() != null
        && !one.doi().equalsIgnoreCase(two.doi());
  }

  private static boolean weak(Identifier i) {
    return i.scheme().equals(IdScheme.URL.code());
  }

  private static List<Identifier> strong(List<Identifier> all) {
    return all.stream().filter(i -> !weak(i)).toList();
  }

  /**
   * The works of the record's own source that hold one of its weak identifiers, without those whose DOI is another than
   * the record's (a page both articles list, such as an issue page, never joins two DOIs: as in {@link #byTitle}); none
   * for a record without a source. A record that also carries a strong identifier (OAI, MAGTECH, DOI, ...) joins only a
   * work with its title ({@link #sameTitle}): an OAI {@code dc:identifier} shared by distinct DOI-less articles must not
   * merge them, and such a record is found again by its strong identifier. A record whose only identifiers are URLs (a
   * feed item; a link two items share was already dropped) joins whatever the title, else a retitled item would be
   * stored anew on every poll, without any identifier (the URL stays with the first work).
   */
  private List<Long> weakInSource(List<Identifier> all, Work w) {
    List<Identifier> weak = all.stream().filter(WorkUpsert::weak).toList();
    if (weak.isEmpty() || w.sourceId() == null) {
      return List.of();
    }
    Set<String> mine = dois(all, w.doi());
    boolean titled = all.size() > weak.size() || !mine.isEmpty(); // a strong identifier beside the URL
    return identifiers.findWorkIdsInSource(weak, w.sourceId()).stream()
        .filter(id -> (!titled || sameTitle(w.title(), id)) && (mine.isEmpty() || !differentDois(mine, id))).toList();
  }

  /**
   * True when the work's title is the record's: equal {@link TitleKey}s, or, for two titles without a key (short or
   * generic), equal clean titles apart from case. A title missing on either side, or a key on one side only, is no
   * match: two DOI-less articles behind one URL stay apart (a duplicate is the safe side).
   */
  private boolean sameTitle(@Nullable String title, long workId) {
    Work other = mapper.get(workId);
    String theirs = other == null ? null : TitleText.clean(other.title());
    String mine = TitleText.clean(title);
    if (mine == null || theirs == null) {
      return false;
    }
    String a = TitleKey.of(mine);
    String b = TitleKey.of(theirs);
    if (a != null || b != null) {
      return a != null && a.equals(b);
    }
    return mine.equalsIgnoreCase(theirs);
  }

  private static Set<String> dois(List<Identifier> all, @Nullable String column) {
    Set<String> out = new HashSet<>();
    for (Identifier i : all) {
      if (i.scheme().equals(IdScheme.DOI.code())) {
        out.add(i.value());
      }
    }
    String d = normalizeDoi(column);
    if (d != null) {
      out.add(d);
    }
    return out;
  }

  /** True when the work holds a DOI and none of its DOIs is among {@code mine}. */
  private boolean differentDois(Set<String> mine, long workId) {
    Work other = mapper.get(workId);
    Set<String> theirs = new HashSet<>();
    String column = other == null ? null : normalizeDoi(other.doi());
    if (column != null) {
      theirs.add(column);
    }
    for (Identifier i : identifiers.list(workId)) {
      if (i.scheme().equals(IdScheme.DOI.code())) {
        theirs.add(i.value());
      }
    }
    return !theirs.isEmpty() && theirs.stream().noneMatch(mine::contains);
  }

  /** The id of the work the record belongs to, by the matching order, or null. */
  private @Nullable Long find(Work w, List<Identifier> all, @Nullable TitleSlot slot) {
    Long found = byIds(all, i -> i.scheme().equals(IdScheme.DOI.code()));
    if (found == null && w.doi() != null) {
      found = id(mapper.findByDoi(w.doi())); // a DOI the identifier rule rejects lives only in the column
    }
    if (found == null) {
      found = byIds(all, i -> i.scheme().equals(IdScheme.OPENALEX.code()));
    }
    if (found == null && w.openalexId() != null) {
      found = id(mapper.findByOpenalexId(w.openalexId()));
    }
    if (found == null) {
      found = byIds(all, i -> !FIRST_SCHEMES.contains(i.scheme()) && !weak(i));
    }
    if (found == null) {
      List<Long> ids = weakInSource(all, w);
      found = ids.isEmpty() ? null : ids.getFirst();
    }
    if (found == null) {
      found = byTitle(w, slot);
    }
    return found != null ? found : byVolumePage(w, all);
  }

  private @Nullable Long byIds(List<Identifier> all, Predicate<Identifier> scheme) {
    List<Identifier> some = all.stream().filter(scheme).toList();
    if (some.isEmpty()) {
      return null;
    }
    List<Long> ids = identifiers.findWorkIds(some);
    return ids.isEmpty() ? null : ids.getFirst();
  }

  /** Source, year and title key of a record that can take part in a title match. */
  private record TitleSlot(long sourceId, short year, String key) {

    /** The advisory-lock key: same-title upserts of one source and year wait for each other's commit. */
    String lockKey() {
      return sourceId + ":" + year + ":" + key;
    }
  }

  private static @Nullable TitleSlot slot(Work w) {
    String key = TitleKey.of(w.title());
    Short year = w.year() != null ? w.year()
        : w.publicationDate() == null ? null : (short) w.publicationDate().getYear();
    return key == null || w.sourceId() == null || year == null ? null : new TitleSlot(w.sourceId(), year, key);
  }

  /**
   * Serialises upserts of the same title in the same source and year until the caller's transaction ends, so two
   * layers bringing the same new paper without a shared identifier (Crossref with a DOI, OAI without) cannot both miss
   * the other's uncommitted row and insert twice.
   */
  private @Nullable TitleSlot lockTitle(Work w) {
    TitleSlot slot = slot(w);
    if (slot != null) {
      mapper.lockTitle(slot.lockKey());
    }
    return slot;
  }

  /**
   * The lowest-id work of the same source and year with the same title key and first author. A record with a DOI only
   * joins a work without one. A record without a DOI joins nothing when the matching works hold more than one DOI:
   * joining either would later ask MERGE_WORKS to merge two DOIs.
   */
  private @Nullable Long byTitle(Work w, @Nullable TitleSlot slot) {
    if (slot == null) {
      return null;
    }
    String word = Arrays.stream(slot.key().split(" ")).max(Comparator.comparingInt(String::length)).orElseThrow();
    String author = FirstAuthor.family(w.authors());
    Long first = null;
    Set<String> dois = new HashSet<>();
    for (WorkMapper.TitleCandidate c : mapper.findByTitleMatch(slot.sourceId(), slot.year(), w.doi() != null, word)) {
      if (w.doi() != null && c.doi() != null || !slot.key().equals(TitleKey.of(c.title()))) {
        continue;
      }
      String other = FirstAuthor.family(c.authors());
      if (author != null && other != null && !author.equals(other)) {
        continue;
      }
      if (first == null) {
        first = c.id();
      }
      if (c.doi() != null) {
        dois.add(c.doi());
      }
    }
    return dois.size() > 1 ? null : first;
  }

  private static final Pattern LEADING_NUMBER = Pattern.compile("^\\s*(\\d+)");

  /** The digits at the start of the text ({@code "1045 - 1059"} gives 1045, {@code "38_2"} 38), else null. */
  private static @Nullable String leadingNumber(@Nullable String text) {
    if (text == null) {
      return null;
    }
    Matcher m = LEADING_NUMBER.matcher(text);
    return m.find() ? m.group(1).replaceFirst("^0+(?=\\d)", "") : null;
  }

  /**
   * The work of the record's journal, year, volume and first page, for a record without a DOI (the last rule: a site
   * such as ZOBODAT lists no DOI and joins a German and an English title in one string, so the title rule misses the
   * work Crossref or OpenAlex holds). The volume is its first number ({@code 38_2} is 38), the first page the digits
   * at the start of the pages; a record without either never uses the rule. When both have authors their first family
   * names must agree; when both have an issue the issues must agree ({@link #sameIssue}: the pages of each issue of a
   * volume often start at 1), one side without an issue joins. The work may hold a DOI (the record adds its identifiers); a record that carries any DOI never
   * uses the rule, so two DOIs are never joined. A candidate with another id of a scheme the record carries (another
   * ZOBODAT id, another OAI id) is skipped, neither candidate nor ambiguity. More than one remaining candidate is
   * ambiguous and joins none.
   */
  private @Nullable Long byVolumePage(Work w, List<Identifier> all) {
    Short year = w.year() != null ? w.year()
        : w.publicationDate() == null ? null : (short) w.publicationDate().getYear();
    String volume = leadingNumber(w.volume());
    String page = leadingNumber(w.pages());
    if (w.sourceId() == null || year == null || volume == null || page == null || !dois(all, w.doi()).isEmpty()) {
      return null;
    }
    String author = FirstAuthor.family(w.authors());
    Long first = null;
    for (WorkMapper.VolumePageCandidate c : mapper.findByVolumePage(w.sourceId(), year, volume, page)) {
      String other = FirstAuthor.family(c.authors());
      if (author != null && other != null && !author.equals(other)) {
        continue;
      }
      if (!sameIssue(w.issue(), c.issue())) {
        continue; // another issue of the volume: neither a candidate nor an ambiguity
      }
      if (conflictingId(all, c.id())) {
        continue; // another article of its own site id: neither a candidate nor an ambiguity
      }
      if (first != null) {
        return null; // ambiguous
      }
      first = c.id();
    }
    return first;
  }

  /**
   * Whether two issues may be the same: true when either is blank; else their first numbers when both have one
   * ({@code 2} and {@code 02} agree), else the trimmed values ignoring case ({@code Suppl.}).
   */
  static boolean sameIssue(@Nullable String a, @Nullable String b) {
    if (a == null || a.isBlank() || b == null || b.isBlank()) {
      return true;
    }
    String na = leadingNumber(a);
    String nb = leadingNumber(b);
    if (na != null && nb != null) {
      return na.equals(nb);
    }
    return a.strip().equalsIgnoreCase(b.strip());
  }

  /**
   * True when the work holds a strong identifier (not a URL, not a DOI) of a scheme the record also carries, and none
   * of its values of that scheme is one of the record's: two ZOBODAT ids (or two OAI ids) are two articles, however
   * alike their volume and first page.
   */
  private boolean conflictingId(List<Identifier> all, long workId) {
    Set<String> schemes = new HashSet<>();
    for (Identifier i : all) {
      if (!weak(i) && !i.scheme().equals(IdScheme.DOI.code())) {
        schemes.add(i.scheme());
      }
    }
    if (schemes.isEmpty()) {
      return false;
    }
    List<Identifier> theirs = identifiers.list(workId);
    for (String scheme : schemes) {
      boolean held = false;
      boolean same = false;
      for (Identifier t : theirs) {
        if (t.scheme().equals(scheme)) {
          held = true;
          same |= all.contains(t);
        }
      }
      if (held && !same) {
        return true;
      }
    }
    return false;
  }

  /**
   * The given identifiers plus those of the work's DOI, OpenAlex id and PMCID columns, without duplicates. Throws when
   * there is none and the work has neither a DOI nor an OpenAlex id that the identifier rules reject (such a value is
   * kept in its column and matched there).
   */
  private static List<Identifier> identifiers(Work w, List<Identifier> ids) {
    Set<Identifier> all = new LinkedHashSet<>();
    for (Identifier i : ids) {
      if (i != null) {
        all.add(i);
      }
    }
    addIfValid(all, IdScheme.id(IdScheme.DOI, w.doi()));
    addIfValid(all, IdScheme.id(IdScheme.OPENALEX, w.openalexId()));
    addIfValid(all, IdScheme.id(IdScheme.PMCID, w.pmcid()));
    if (all.isEmpty() && normalizeDoi(w.doi()) == null && w.openalexId() == null) {
      throw new IllegalArgumentException("A work needs at least one identifier");
    }
    return new ArrayList<>(all);
  }

  private static void addIfValid(Set<Identifier> all, @Nullable Identifier i) {
    if (i != null) {
      all.add(i);
    }
  }

  /** The layer claims the fields it supplies on a new row. */
  private static Work claimed(Work w, Layer layer) {
    return copy(w, w.openalexId(), w.doi(), w.pmcid(), w.title(), w.authors(), w.abstractJatsSource(),
        WorkMerger.hasBiblio(w) ? layer.name() : null, WorkMerger.hasAccess(w) ? layer.name() : null);
  }

  /** DOI normalised, title cleaned, "[]" authors as none; DOI, OpenAlex id and PMCID filled from the identifiers. */
  private static Work normalized(Work w, List<Identifier> all) {
    String doi = normalizeDoi(w.doi());
    String openalexId = w.openalexId();
    String pmcid = w.pmcid();
    if (doi == null) {
      doi = first(all, IdScheme.DOI);
    }
    if (openalexId == null) {
      openalexId = first(all, IdScheme.OPENALEX);
    }
    if (pmcid == null) {
      pmcid = first(all, IdScheme.PMCID);
    }
    return copy(w, openalexId, doi, pmcid, TitleText.clean(w.title()), emptyAuthorsAsNull(w.authors()),
        w.abstractJatsSource(), w.metaLayer(), w.accessLayer());
  }

  private static @Nullable String first(List<Identifier> all, IdScheme scheme) {
    return all.stream().filter(i -> i.scheme().equals(scheme.code())).map(Identifier::value).findFirst().orElse(null);
  }

  private static Work withoutEmptyAuthors(Work w) {
    String authors = emptyAuthorsAsNull(w.authors());
    return authors == w.authors() ? w : copy(w, w.openalexId(), w.doi(), w.pmcid(), w.title(), authors,
        w.abstractJatsSource(), w.metaLayer(), w.accessLayer());
  }

  private static @Nullable String emptyAuthorsAsNull(@Nullable String authors) {
    return authors == null || authors.isBlank() || authors.replaceAll("\\s", "").equals("[]") ? null : authors;
  }

  private static @Nullable Long id(@Nullable Work w) {
    return w == null ? null : w.id();
  }

  /** The {@code abstract_jats_source} of an abstract a journal feed gave: used only when there is no other abstract. */
  public static final String FEED_JATS = "FEED";

  /**
   * The JATS abstract that counts, or null: the stored one, except that a feed's (often a teaser, "…") counts only
   * when the work has no plain abstract, OpenAlex's included. A safety net: {@link WorkMerger} never keeps a feed's
   * JATS next to plain text, so this state should no longer occur (rows written before that rule, a direct write).
   */
  public static @Nullable String usableJats(Work w) {
    if (blank(w.abstractJats())) return null;
    return FEED_JATS.equals(w.abstractJatsSource()) && !blank(w.abstractText()) ? null : w.abstractJats();
  }

  /**
   * The work has an abstract a top-up must not replace: plain text, or JATS from any source but the feed. A work whose
   * only abstract is the feed's (often a teaser) still gets a better one; for the text level it counts as an abstract.
   * Plain text next to a feed's JATS should no longer occur (see {@link #usableJats}).
   */
  public static boolean hasNonFeedAbstract(Work w) {
    return !blank(w.abstractText()) || !blank(w.abstractJats()) && !FEED_JATS.equals(w.abstractJatsSource());
  }

  /** The abstract the finder reads: the JATS one ({@link #usableJats}), else the plain text, else null. */
  public static @Nullable String effectiveAbstract(Work w) {
    String jats = usableJats(w);
    return jats != null ? jats : !blank(w.abstractText()) ? w.abstractText() : null;
  }

  private static boolean blank(@Nullable String s) {
    return s == null || s.isBlank();
  }

  private static Work copy(Work w, String openalexId, String doi, String pmcid, String title, String authors,
      String abstractJatsSource, String metaLayer, String accessLayer) {
    return new Work(w.id(), openalexId, doi, w.sourceId(), title, w.publicationDate(), w.year(), w.volume(),
        w.issue(), w.pages(), authors, w.type(), w.language(), w.oaStatus(), w.license(), w.bestOaUrl(),
        w.abstractText(), w.abstractSource(), w.origin(), w.state(), w.textLevel(), w.codes(), w.taxgroups(),
        w.hasActs(), w.firstSeenAt(), w.modified(), w.abstractJats(), pmcid, w.openalexHasTei(),
        w.openalexCheckedAt(), metaLayer, abstractJatsSource, accessLayer, w.languageSource(), w.titleLang(),
        w.abstractLang(), w.titleEn(), w.titleEnKind());
  }
}
