package org.catalogueoflife.garrulus.eval.curated;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.LiveDocuments;
import org.catalogueoflife.garrulus.eval.corpus.LiveSource;
import org.catalogueoflife.garrulus.eval.corpus.OpenAlexAbstracts;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Selects curated documents from what a running Garrulus indexes (the live set): title and abstract, rebuilt as the
 * production finder reads them ({@link LiveDocuments}).
 *
 * <ul>
 *   <li>A sample is random within its language: by random work id when the language has more works than the list
 *       endpoint can page (English), else from the full list of the language's works, shuffled by seed.</li>
 *   <li>One work per journal over all samples of one selector, so the set spreads over as many journals as possible. A
 *       language that runs out (Chinese: 15 journals, one with 74 of 107 works) then takes a second work per journal, a
 *       third, and so on, up to {@value #MAX_PER_JOURNAL}.</li>
 *   <li>A work needs an abstract of at least {@value #MIN_ABSTRACT_CODE_POINTS} code points (title included), a text
 *       level other than NO_TEXT, and a DOI that no other corpus holds.</li>
 * </ul>
 * Dev documents are then chosen by {@link #uncertainty} among a larger random pool ({@link #mostUncertain}): those teach the
 * judge most. Test documents stay a plain random sample.
 */
public final class LiveSelector {
  public static final String LIVE_EN = LiveDocuments.LIVE_EN;
  public static final String LIVE_NON_EN = LiveDocuments.LIVE_NON_EN;
  static final int MIN_ABSTRACT_CODE_POINTS = 300;
  static final int MAX_PER_JOURNAL = 10;

  private final LiveSource source;
  private final String apiBase;
  private final Set<String> excludedDois;
  private final Map<Long, Integer> journalUse = new java.util.HashMap<>();

  /** @param excludedDois DOIs of the other corpora, never selected (compared in lower case) */
  public LiveSelector(LiveSource source, String apiBase, Set<String> excludedDois) {
    this.source = source;
    this.apiBase = apiBase.endsWith("/") ? apiBase.substring(0, apiBase.length() - 1) : apiBase;
    Set<String> ex = new HashSet<>();
    for (String d : excludedDois) ex.add(d.toLowerCase(Locale.ROOT));
    this.excludedDois = ex;
  }

  /** See {@link LiveDocuments#document}. */
  public static @Nullable Document document(JsonNode work, @Nullable String jats) {
    return LiveDocuments.document(work, jats);
  }

  /** The licence of a work as the manifest writes it: CC-BY and CC0 in capitals, any other as the API says, "unknown" when none. */
  static String license(JsonNode work) {
    String raw = work.path("licence").asString("").trim().toLowerCase(Locale.ROOT);
    return switch (raw) {
      case "cc-by" -> "CC-BY";
      case "cc0" -> "CC0";
      case "" -> "unknown";
      default -> raw;
    };
  }

  /** The pick of a work, with Crossref's JATS abstract; null without an abstract. */
  public CuratedSelector.@Nullable Pick pick(JsonNode work) {
    String doi = work.path("doi").asString("");
    Document d = document(work, source.jats(doi));
    if (d == null) return null;
    String license = license(work);
    String lang = d.language() == null ? "" : d.language();
    return new CuratedSelector.Pick(d.id(), LiveDocuments.stratum(lang), "", lang, license,
        OpenAlexAbstracts.textMayBeStored(license), doi, apiBase + "/api/works/" + work.path("id").asLong(),
        GoldDocument.textHash(d), d);
  }

  /** Up to n works of the language in random order (seeded), one per journal; fewer when the language runs out. */
  public List<CuratedSelector.Pick> sample(String language, int n, long seed) {
    List<CuratedSelector.Pick> out = new ArrayList<>();
    List<Long> order = order(language, seed);
    Set<Long> taken = new HashSet<>();
    Set<Long> unusable = new HashSet<>();
    for (int cap = 1; cap <= MAX_PER_JOURNAL && out.size() < n; cap++) {
      int before = out.size();
      for (long id : order) {
        if (out.size() >= n) break;
        if (taken.contains(id) || unusable.contains(id)) continue;
        JsonNode w = source.work(id);
        if (w == null || !usable(w, language)) {
          unusable.add(id);
          continue;
        }
        long journal = w.path("source").path("id").asLong(-1);
        if (journalUse.getOrDefault(journal, 0) >= cap) continue;
        CuratedSelector.Pick p = pick(w);
        if (p == null || length(p.document()) < MIN_ABSTRACT_CODE_POINTS) {
          unusable.add(id);
          continue;
        }
        journalUse.merge(journal, 1, Integer::sum);
        taken.add(id);
        out.add(p);
      }
      if (out.size() == before && cap > 1) break;
    }
    return out;
  }

  /** The language, some text, a journal, a DOI no other corpus holds and a long enough plain abstract. */
  private boolean usable(JsonNode w, String language) {
    if (!language.equals(w.path("language").asString(""))) return false;
    if ("NO_TEXT".equals(w.path("textLevel").asString(""))) return false;
    if (w.path("source").path("id").asLong(-1) < 0) return false;
    String doi = w.path("doi").asString("").toLowerCase(Locale.ROOT);
    if (!doi.isEmpty() && excludedDois.contains(doi)) return false;
    Document plain = document(w, null);
    return plain != null && length(plain) >= MIN_ABSTRACT_CODE_POINTS;
  }

  private List<Long> order(String language, long seed) {
    List<Long> listed = source.ids(language);
    if (listed != null) {
      List<Long> ids = new ArrayList<>(listed);
      Collections.sort(ids);
      Collections.shuffle(ids, new Random(seed));
      return ids;
    }
    long max = source.maxId();
    List<Long> ids = new ArrayList<>((int) max);
    for (long i = 1; i <= max; i++) ids.add(i);
    Collections.shuffle(ids, new Random(seed));
    return ids;
  }

  private static int length(Document d) {
    return CodePoints.length(FlatText.of(d).text());
  }

  /** The names production marks as main subjects of the work (its {@code names[].mainSubject}). */
  public static Set<String> mainSubjects(JsonNode work) {
    Set<String> out = new LinkedHashSet<>();
    for (JsonNode n : work.path("names")) {
      if (n.path("mainSubject").asBoolean(false)) out.add(n.path("name").asString());
    }
    return out;
  }

  /**
   * How much a document would teach the judge: the spans any of the judges scored between low and high, plus the spans
   * some judges accept and others do not. The results must include the rejected candidates.
   */
  public static int uncertainty(List<FinderResult> results, double low, double high) {
    Set<String> out = new HashSet<>();
    Set<String> union = new HashSet<>();
    Set<String> all = null;
    for (FinderResult r : results) {
      Set<String> accepted = new HashSet<>();
      for (Mention m : r.mentions()) accepted.add(key(m));
      union.addAll(accepted);
      if (all == null) all = new HashSet<>(accepted);
      else all.retainAll(accepted);
      List<Mention> judged = new ArrayList<>(r.mentions());
      judged.addAll(r.rejected());
      for (Mention m : judged) {
        Double s = m.evidence() == null || m.evidence().judge() == null ? null : m.evidence().judge().score();
        if (s != null && s >= low && s <= high) out.add(key(m));
      }
    }
    if (all != null) union.removeAll(all);
    out.addAll(union);
    return out.size();
  }

  private static String key(Mention m) {
    return m.blockId() + ":" + m.start() + ":" + m.end();
  }

  /** The n most uncertain picks of the pool, ties in pool order. */
  public static List<CuratedSelector.Pick> mostUncertain(List<CuratedSelector.Pick> pool, Map<String, Integer> uncertainty, int n) {
    List<CuratedSelector.Pick> sorted = new ArrayList<>(pool);
    sorted.sort(Comparator.comparingInt((CuratedSelector.Pick p) -> uncertainty.getOrDefault(p.docId(), 0)).reversed());
    return sorted.subList(0, Math.min(n, sorted.size()));
  }
}
