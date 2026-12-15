package org.catalogueoflife.garrulus.eval.curated;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.LiveDocuments;
import org.catalogueoflife.garrulus.eval.corpus.OpenAlexAbstracts;
import org.catalogueoflife.garrulus.finder.api.Act;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.ClassificationContext;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The falsehits regression corpus: works of production where a word was taken for a name it is not (CASE) and works where
 * the same word is a real taxon, or a real genus stands before a method word, or the title is in capitals (COUNTER).
 * {@code works.tsv} lists them. A work enters as an excerpt ({@link #excerpt}): its title and abstract, the blocks that hold
 * the word, and the first entries of its reference list, so checking stays small. Its draft ({@link #draft}) is what the
 * finder accepts minus the wrong word.
 */
public final class FalseHitsSelector {
  public static final String STRATUM_CASE = "FALSEHIT_CASE";
  public static final String STRATUM_COUNTER = "FALSEHIT_COUNTER";
  static final String HEADER = "workId\tword\trole\tsplit\talso\tnote";

  private FalseHitsSelector() {}

  /** CASE: production holds a wrong name for the word. COUNTER: the same words are right, and must stay found. */
  public enum Role { CASE, COUNTER }

  /**
   * One work of {@code works.tsv}.
   *
   * @param word the wrong name as the index stores it ("Osca" for OSCA; "Fraxinus showing" for a bad span): a mention is wrong
   *     when its name is the word or starts with the word and a space. For a COUNTER the word the case is about. May be
   *     several words.
   * @param split dev or test; all rows of one word share it
   * @param also literal strings that make a block count as holding the word ("S. cerevisiae" for a name production expanded
   *     to "Sousa cerevisiae"); empty for none
   */
  public record Row(long workId, String word, Role role, String split, List<String> also, String note) {
    public Row {
      also = also == null ? List.of() : List.copyOf(also);
    }
  }

  /** The rows of a works.tsv (tab-separated, header row {@code workId word role split also note}; {@code also} is {@code |}-separated and may be empty); blank lines are skipped. */
  public static List<Row> read(Path worksTsv) {
    List<String> lines;
    try {
      lines = Files.readAllLines(worksTsv);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    if (lines.isEmpty() || !lines.get(0).equals(HEADER)) {
      throw new IllegalArgumentException(worksTsv + ": the header must be " + HEADER.replace('\t', ' '));
    }
    List<Row> rows = new ArrayList<>();
    Set<Long> ids = new HashSet<>();
    Map<String, String> splitOfWord = new HashMap<>();
    for (int i = 1; i < lines.size(); i++) {
      String line = lines.get(i);
      if (line.isBlank()) continue;
      String at = worksTsv + " line " + (i + 1) + ": ";
      String[] c = line.split("\t", -1);
      if (c.length != 6) throw new IllegalArgumentException(at + "needs 6 columns, got " + c.length);
      long id;
      try {
        id = Long.parseLong(c[0].strip());
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException(at + "bad work id " + c[0]);
      }
      Role role;
      try {
        role = Role.valueOf(c[2].strip());
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException(at + "role must be CASE or COUNTER, got " + c[2]);
      }
      String split = c[3].strip();
      if (!split.equals("dev") && !split.equals("test")) throw new IllegalArgumentException(at + "split must be dev or test, got " + split);
      String word = c[1].strip();
      if (word.isEmpty()) throw new IllegalArgumentException(at + "the word is empty");
      if (!ids.add(id)) throw new IllegalArgumentException(at + "work " + id + " is listed twice");
      String known = splitOfWord.putIfAbsent(word.toLowerCase(Locale.ROOT), split);
      if (known != null && !known.equals(split)) {
        throw new IllegalArgumentException(at + "all works of " + word + " go to one split, but it is in " + known + " and " + split);
      }
      List<String> also = new ArrayList<>();
      for (String a : c[4].split("\\|")) if (!a.isBlank()) also.add(a.strip());
      rows.add(new Row(id, word, role, split, also, c[5].strip()));
    }
    return rows;
  }

  /** Whether the excerpt of this work is built from its full text: an open licence (cc-by, cc0) and a {@code text} array. */
  public static boolean usesText(JsonNode work) {
    String licence = work.path("licence").asString("").trim().toLowerCase(Locale.ROOT);
    JsonNode text = work.path("text");
    return (licence.equals("cc-by") || licence.equals("cc0")) && text.isArray() && !text.isEmpty();
  }

  /**
   * The document of a work for the corpus. Without full text to use ({@link #usesText}) its title and abstract exactly as
   * {@code LiveAbstractRefetcher} rebuilds them ({@link LiveDocuments#document} with {@code jats}, Crossref's abstract or
   * null), so a text that is not stored matches its SHA-256 later. Else every TITLE and ABSTRACT block; the first
   * {@code maxBlocks} other non-REFERENCE blocks that hold the row's word ({@link Row#word}, as whole words in any case) or
   * one of its {@link Row#also} strings; and up to {@code maxReferences} REFERENCE blocks (those holding it first, then the
   * earliest). All in the work's order with the API's block ids. Null when there is nothing to read.
   */
  public static @Nullable Document excerpt(JsonNode work, @Nullable String jats, Row row, int maxBlocks, int maxReferences) {
    if (!usesText(work)) return LiveDocuments.document(work, jats);
    Document full = LiveDocuments.fullOrAbstract(work, jats);
    if (full == null) return null;
    List<Block> blocks = full.blocks();
    Set<Integer> keep = new LinkedHashSet<>();
    List<Integer> others = new ArrayList<>();
    List<Integer> refsWithWord = new ArrayList<>();
    List<Integer> refsWithout = new ArrayList<>();
    Predicate<String> holds = holds(row);
    for (int i = 0; i < blocks.size(); i++) {
      Block b = blocks.get(i);
      boolean has = holds.test(b.text());
      if (b.type() == BlockType.REFERENCE) (has ? refsWithWord : refsWithout).add(i);
      else if (b.type() == BlockType.TITLE || b.type() == BlockType.ABSTRACT) keep.add(i);
      else if (has) others.add(i);
    }
    keep.addAll(others.subList(0, Math.min(Math.max(maxBlocks, 0), others.size())));
    List<Integer> refs = new ArrayList<>(refsWithWord);
    refs.addAll(refsWithout);
    keep.addAll(refs.subList(0, Math.min(Math.max(maxReferences, 0), refs.size())));
    List<Block> out = new ArrayList<>();
    for (int i = 0; i < blocks.size(); i++) if (keep.contains(i)) out.add(blocks.get(i));
    return new Document(full.id(), full.language(), out, full.meta());
  }

  /** The word as whole words (spaces of the word match any run of white space) in any case, or an {@code also} string anywhere. */
  private static Predicate<String> holds(Row row) {
    String[] parts = row.word().strip().split("\\s+");
    String regex = String.join("\\s+", java.util.Arrays.stream(parts).map(Pattern::quote).toList());
    Pattern word = Pattern.compile("(?<![\\p{L}\\p{N}])" + regex + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    List<String> also = row.also().stream().map(a -> a.toLowerCase(Locale.ROOT)).toList();
    return text -> {
      if (word.matcher(text).find()) return true;
      String lower = text.toLowerCase(Locale.ROOT);
      return also.stream().anyMatch(lower::contains);
    };
  }

  /** The name is the row's word or starts with it and a space, in any case ("Scopus" for "Scopus data"). */
  private static boolean hasWord(String name, Row row) {
    String n = name.strip().toLowerCase(Locale.ROOT);
    String w = row.word().strip().toLowerCase(Locale.ROOT);
    return n.equals(w) || n.startsWith(w + " ");
  }

  /**
   * What the finder accepted, as the first guess of a document: for a CASE row without the mentions whose name is the row's
   * word or starts with it and a space (any case; the stored name, so the verbatim "OSCA" is matched by "Osca"), for a COUNTER
   * row all of them.
   */
  public static List<Mention> draft(List<Mention> accepted, Row row) {
    if (row.role() == Role.COUNTER) return List.copyOf(accepted);
    return accepted.stream().filter(m -> !hasWord(m.name() == null ? m.verbatim() : m.name(), row)).toList();
  }

  /** Production's main subjects as the draft takes them: for a CASE row without the names of the wrong word. */
  public static Set<String> draftMainSubjects(Set<String> mainSubjects, Row row) {
    Set<String> out = new LinkedHashSet<>();
    for (String s : mainSubjects) if (row.role() == Role.COUNTER || !hasWord(s, row)) out.add(s);
    return out;
  }

  /**
   * The draft prediction of a document: the finder result with {@link #draft} mentions only (and the acts of those), its
   * authorships and contexts, and {@code mainSubjects} (production's, minus the wrong word) pre-filled.
   */
  public static LabelStudioExporter.Draft draftTags(Document doc, FinderResult result, Row row, Set<String> mainSubjects) {
    List<Mention> kept = draft(result.mentions(), row);
    Set<String> ids = new HashSet<>();
    kept.forEach(m -> ids.add(m.id()));
    List<Act> acts = result.acts().stream().filter(a -> ids.contains(a.mentionId())).toList();
    // a classification context that only dropped mentions belong to is no context of the draft
    Set<String> keptContexts = new HashSet<>();
    kept.forEach(m -> { if (m.contextId() != null) keptContexts.add(m.contextId()); });
    Set<String> droppedContexts = new HashSet<>();
    result.mentions().stream().filter(m -> !ids.contains(m.id())).forEach(m -> { if (m.contextId() != null) droppedContexts.add(m.contextId()); });
    List<ClassificationContext> contexts = result.contexts().stream()
        .filter(c -> keptContexts.contains(c.id()) || !droppedContexts.contains(c.id())).toList();
    FinderResult filtered = new FinderResult(result.info(), kept, acts, contexts, List.of(), result.diagnostics());
    PreTagger.PreTags tags = PreTagger.pretagAll(doc, List.of(new Fixed(filtered)));
    return new LabelStudioExporter.Draft(tags.names(), tags.acts(), PreTagger.extras(doc, filtered, draftMainSubjects(mainSubjects, row)));
  }

  /** A finder that answers one given result. */
  private record Fixed(FinderResult result) implements NameFinder {
    @Override
    public FinderInfo info() {
      return result.info();
    }

    @Override
    public FinderResult find(Document doc, FinderOptions opts) {
      return result;
    }
  }

  /** What a reviewer is told about a document: which way the word should come out. */
  public static String reviewNote(Row row) {
    return (row.role() == Role.CASE ? "expected wrong: " : "expected right: ") + row.word();
  }

  /**
   * The pick of a row's work: its {@link #excerpt}, the stratum {@value #STRATUM_CASE} or {@value #STRATUM_COUNTER} (also in
   * the document's meta, so a report breaks the corpus down by it) and the split of the row. Null without an excerpt.
   */
  public static CuratedSelector.@Nullable Pick pick(JsonNode work, @Nullable String jats, Row row, String apiBase, int maxBlocks,
                                                    int maxReferences) {
    Document d = excerpt(work, jats, row, maxBlocks, maxReferences);
    if (d == null) return null;
    String stratum = row.role() == Role.CASE ? STRATUM_CASE : STRATUM_COUNTER;
    Document doc = new Document(d.id(), d.language(), d.blocks(), Map.of("stratum", stratum));
    String license = LiveSelector.license(work);
    String base = apiBase.endsWith("/") ? apiBase.substring(0, apiBase.length() - 1) : apiBase;
    return new CuratedSelector.Pick(doc.id(), stratum, row.split(), doc.language() == null ? "" : doc.language(), license,
        OpenAlexAbstracts.textMayBeStored(license), work.path("doi").asString(""), base + "/api/works/" + work.path("id").asLong(),
        GoldDocument.textHash(doc), doc);
  }
}
