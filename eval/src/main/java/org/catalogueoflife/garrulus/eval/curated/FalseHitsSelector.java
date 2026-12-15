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
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.LiveDocuments;
import org.catalogueoflife.garrulus.eval.corpus.OpenAlexAbstracts;
import org.catalogueoflife.garrulus.finder.api.Act;
import org.catalogueoflife.garrulus.finder.api.Block;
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
  static final String HEADER = "workId\tword\trole\tsplit\tnote";

  private FalseHitsSelector() {}

  /** CASE: production holds a wrong name for the word. COUNTER: the same words are right, and must stay found. */
  public enum Role { CASE, COUNTER }

  /**
   * One work of {@code works.tsv}.
   *
   * @param word the wrong name's first word as the index stores it ("Osca" for OSCA); for a COUNTER the word the case is about
   * @param split dev or test; all rows of one word share it
   */
  public record Row(long workId, String word, Role role, String split, String note) {}

  /** The rows of a works.tsv (tab-separated, header row {@code workId word role split note}); blank lines are skipped. */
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
      if (c.length != 5) throw new IllegalArgumentException(at + "needs 5 columns, got " + c.length);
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
      rows.add(new Row(id, word, role, split, c[4].strip()));
    }
    return rows;
  }

  /**
   * The document of a work for the corpus. Without a {@code text} array, or when the licence is not cc-by or cc0, its title and
   * abstract ({@link LiveDocuments#document}). Else every TITLE and ABSTRACT block, every other non-REFERENCE block that holds
   * {@code word} as a whole word in any case, and up to {@code maxReferences} REFERENCE blocks (those holding the word first,
   * then the earliest), in the work's order with the API's block ids. Null when there is nothing to read.
   */
  public static @Nullable Document excerpt(JsonNode work, String word, int maxReferences) {
    String licence = work.path("licence").asString("").trim().toLowerCase(Locale.ROOT);
    boolean open = licence.equals("cc-by") || licence.equals("cc0");
    JsonNode text = work.path("text");
    if (!open || !text.isArray() || text.isEmpty()) return LiveDocuments.document(work, null);
    Document full = LiveDocuments.fullOrAbstract(work, null);
    if (full == null) return null;
    Pattern holds = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    List<Block> blocks = full.blocks();
    Set<Integer> keep = new LinkedHashSet<>();
    List<Integer> refsWithWord = new ArrayList<>();
    List<Integer> refsWithout = new ArrayList<>();
    for (int i = 0; i < blocks.size(); i++) {
      Block b = blocks.get(i);
      boolean has = holds.matcher(b.text()).find();
      if (b.type() == BlockType.REFERENCE) (has ? refsWithWord : refsWithout).add(i);
      else if (b.type() == BlockType.TITLE || b.type() == BlockType.ABSTRACT || has) keep.add(i);
    }
    List<Integer> refs = new ArrayList<>(refsWithWord);
    refs.addAll(refsWithout);
    keep.addAll(refs.subList(0, Math.min(Math.max(maxReferences, 0), refs.size())));
    List<Block> out = new ArrayList<>();
    for (int i = 0; i < blocks.size(); i++) if (keep.contains(i)) out.add(blocks.get(i));
    return new Document(full.id(), full.language(), out, full.meta());
  }

  /** The first word of a name, "Osca" for "Osca gene"; the verbatim when the mention has no name. */
  private static String firstWord(String name) {
    String s = name.strip();
    int sp = s.indexOf(' ');
    return sp < 0 ? s : s.substring(0, sp);
  }

  private static boolean hasWord(String name, Row row) {
    return firstWord(name).equalsIgnoreCase(row.word());
  }

  /**
   * What the finder accepted, as the first guess of a document: for a CASE row without the mentions whose name's first word
   * is the row's word (any case; the stored name, so the verbatim "OSCA" is matched by "Osca"), for a COUNTER row all of them.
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
    FinderResult filtered = new FinderResult(result.info(), kept, acts, result.contexts(), List.of(), result.diagnostics());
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
  public static CuratedSelector.@Nullable Pick pick(JsonNode work, Row row, String apiBase, int maxReferences) {
    Document d = excerpt(work, row.word(), maxReferences);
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
