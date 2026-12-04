package org.catalogueoflife.garrulus.eval.corpus;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.jspecify.annotations.Nullable;

/**
 * Hand fixes of a gold corpus after its import from Label Studio, kept as a list so they can be applied again after a
 * re-import. A fix names a span by its text and its occurrence in the block (1 = the first word-bounded occurrence of
 * the text, counting no match inside a longer word), never by offsets.
 *
 * <p>The list is tab-separated: {@code docId op blockId text occ value note}; a header line starting with {@code docId},
 * blank lines and {@code #} comments are skipped. Operations:
 * <ul>
 *   <li>{@code add}: tags the occurrence as a name, {@code value} its authorship (empty: none). Without {@code occ} every
 *   occurrence of the block that no gold name overlaps is tagged.</li>
 *   <li>{@code remove}: drops the gold name at the occurrence, without {@code occ} every gold name with that text in the
 *   block. Fails while an act still names the text.</li>
 *   <li>{@code respan}: the gold name at the occurrence gets the span of {@code value}, which must lie on it; its
 *   authorship stays, acts and main subjects follow the new text.</li>
 *   <li>{@code authorship}: sets the authorship of the gold name at the occurrence ({@code value}, empty clears it).</li>
 *   <li>{@code genus}: the genus word of the gold name at the occurrence becomes a gold name of its own, inside it (a new
 *   genus introduced together with its species, "Aus bus gen. et sp. nov.", GUIDELINES section 4).</li>
 * </ul>
 * A fix already in effect (the span exists, the name is gone) is skipped, so the list can be applied twice.
 */
public final class GoldFixes {
  private GoldFixes() {}

  public record Fix(String docId, String op, String blockId, String text, @Nullable Integer occ, String value, String note) {
    @Override
    public String toString() {
      return docId + " " + op + " " + blockId + " \"" + text + "\"" + (occ == null ? "" : " #" + occ)
          + (value.isEmpty() ? "" : " → \"" + value + "\"");
    }
  }

  public record Result(List<GoldDocument> docs, List<String> applied, List<String> skipped) {}

  public static List<Fix> read(Reader tsv) {
    List<Fix> out = new ArrayList<>();
    try (BufferedReader r = new BufferedReader(tsv)) {
      String line;
      int no = 0;
      while ((line = r.readLine()) != null) {
        no++;
        if (line.isBlank() || line.startsWith("#") || line.startsWith("docId\t")) continue;
        String[] f = line.split("\t", -1);
        if (f.length < 4) throw new IllegalArgumentException("Line " + no + " has fewer than 4 columns: " + line);
        String occ = col(f, 4);
        out.add(new Fix(f[0], f[1], f[2], f[3], occ.isEmpty() ? null : Integer.valueOf(occ), col(f, 5), col(f, 6)));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }

  private static String col(String[] f, int i) {
    return i < f.length ? f[i] : "";
  }

  /** Applies the fixes in order; any fix that does not fit its document fails the whole run. */
  public static Result apply(List<GoldDocument> docs, List<Fix> fixes) {
    Map<String, GoldDocument> byId = new LinkedHashMap<>();
    for (GoldDocument d : docs) byId.put(d.docId(), d);
    List<String> applied = new ArrayList<>();
    List<String> skipped = new ArrayList<>();
    for (Fix fix : fixes) {
      GoldDocument d = byId.get(fix.docId());
      if (d == null) throw new IllegalArgumentException("No document " + fix.docId() + " for the fix " + fix);
      GoldDocument after = apply(d, fix);
      (after.equals(d) ? skipped : applied).add(fix.toString());
      byId.put(d.docId(), after);
    }
    return new Result(List.copyOf(byId.values()), applied, skipped);
  }

  private static GoldDocument apply(GoldDocument d, Fix fix) {
    String text = blockText(d, fix);
    List<int[]> occs = occurrences(text, fix.text());
    if (occs.isEmpty()) throw fail(fix, "\"" + fix.text() + "\" does not occur in block " + fix.blockId());
    if (fix.occ() != null && (fix.occ() < 1 || fix.occ() > occs.size())) {
      throw fail(fix, "\"" + fix.text() + "\" occurs " + occs.size() + " times, not " + fix.occ());
    }
    List<int[]> targets = fix.occ() == null ? occs : List.of(occs.get(fix.occ() - 1));
    List<GoldName> names = new ArrayList<>(d.names());
    List<GoldAct> acts = new ArrayList<>(d.acts());
    Set<String> main = new TreeSet<>(d.mainSubjectNames());
    switch (fix.op()) {
      case "add" -> {
        for (int[] t : targets) {
          if (find(names, fix.blockId(), t) != null) continue;
          GoldName clash = names.stream().filter(n -> n.blockId().equals(fix.blockId()) && n.start() < t[1] && t[0] < n.end())
              .findFirst().orElse(null);
          if (clash != null) {
            if (fix.occ() == null) continue;
            throw fail(fix, "the occurrence overlaps the gold name \"" + clash.text() + "\"");
          }
          names.add(new GoldName(fix.blockId(), t[0], t[1], fix.text(), null, null, fix.value().isEmpty() ? null : fix.value()));
        }
      }
      case "remove" -> {
        for (int[] t : targets) {
          GoldName n = find(names, fix.blockId(), t);
          if (n != null) names.remove(n);
        }
        if (names.stream().noneMatch(n -> n.text().equals(fix.text()))
            && acts.stream().anyMatch(a -> a.nameText().equals(fix.text()))) {
          throw fail(fix, "an act still names \"" + fix.text() + "\"");
        }
        if (names.stream().noneMatch(n -> n.text().equals(fix.text()))) main.remove(fix.text());
      }
      case "respan" -> {
        if (fix.occ() == null) throw fail(fix, "respan needs an occurrence");
        int[] t = targets.getFirst();
        GoldName n = find(names, fix.blockId(), t);
        int[] to = occurrences(text, fix.value()).stream().filter(o -> o[0] < t[1] && t[0] < o[1]).findFirst().orElse(null);
        if (n == null) {
          if (to != null && find(names, fix.blockId(), to) != null) break;
          throw fail(fix, "no gold name at that occurrence");
        }
        if (to == null) throw fail(fix, "\"" + fix.value() + "\" does not lie on \"" + fix.text() + "\"");
        names.set(names.indexOf(n), new GoldName(n.blockId(), to[0], to[1], fix.value(), n.fullName(), n.rank(), n.authorship()));
        if (names.stream().noneMatch(x -> x.text().equals(fix.text()))) {
          acts.replaceAll(a -> a.nameText().equals(fix.text())
              ? new GoldAct(a.blockId(), a.start(), a.end(), a.type(), fix.value()) : a);
          if (main.remove(fix.text())) main.add(fix.value());
        }
      }
      case "authorship" -> {
        if (fix.occ() == null) throw fail(fix, "authorship needs an occurrence");
        GoldName n = find(names, fix.blockId(), targets.getFirst());
        if (n == null) throw fail(fix, "no gold name at that occurrence");
        names.set(names.indexOf(n), n.withAuthorship(fix.value().isEmpty() ? null : fix.value()));
      }
      case "genus" -> {
        if (fix.occ() == null) throw fail(fix, "genus needs an occurrence");
        GoldName n = find(names, fix.blockId(), targets.getFirst());
        if (n == null) throw fail(fix, "no gold name at that occurrence");
        String genus = n.text().split("\\s+", 2)[0];
        int[] g = {n.start(), n.start() + genus.codePointCount(0, genus.length())};
        if (genus.equals(n.text())) throw fail(fix, "\"" + n.text() + "\" has no genus word of its own");
        if (find(names, fix.blockId(), g) == null) names.add(new GoldName(fix.blockId(), g[0], g[1], genus, null, null));
      }
      default -> throw fail(fix, "unknown operation " + fix.op() + " (add, remove, respan, authorship, genus)");
    }
    names.sort(Comparator.comparingInt((GoldName n) -> blockIndex(d, n.blockId())).thenComparingInt(GoldName::start)
        .thenComparingInt(GoldName::end));
    if (names.equals(sorted(d, d.names())) && acts.equals(d.acts()) && main.equals(d.mainSubjectNames())) return d;
    return new GoldDocument(d.docId(), d.corpus(), d.split(), d.license(), d.textRetained(), d.textSha256(), d.document(),
        names, acts, d.contexts(), main);
  }

  private static List<GoldName> sorted(GoldDocument d, List<GoldName> names) {
    List<GoldName> s = new ArrayList<>(names);
    s.sort(Comparator.comparingInt((GoldName n) -> blockIndex(d, n.blockId())).thenComparingInt(GoldName::start)
        .thenComparingInt(GoldName::end));
    return s;
  }

  private static int blockIndex(GoldDocument d, String blockId) {
    List<Block> blocks = d.document().blocks();
    for (int i = 0; i < blocks.size(); i++) if (blocks.get(i).id().equals(blockId)) return i;
    return Integer.MAX_VALUE;
  }

  private static @Nullable GoldName find(List<GoldName> names, String blockId, int[] span) {
    return names.stream().filter(n -> n.blockId().equals(blockId) && n.start() == span[0] && n.end() == span[1])
        .findFirst().orElse(null);
  }

  private static String blockText(GoldDocument d, Fix fix) {
    return d.document().blocks().stream().filter(b -> b.id().equals(fix.blockId())).findFirst()
        .orElseThrow(() -> fail(fix, "no block " + fix.blockId())).text();
  }

  /** The word-bounded occurrences of s in text, as code point spans. */
  static List<int[]> occurrences(String text, String s) {
    List<int[]> out = new ArrayList<>();
    if (s.isEmpty()) return out;
    for (int i = text.indexOf(s); i >= 0; i = text.indexOf(s, i + 1)) {
      int end = i + s.length();
      boolean startOk = !Character.isLetterOrDigit(s.codePointAt(0)) || i == 0
          || !Character.isLetterOrDigit(text.codePointBefore(i));
      boolean endOk = !Character.isLetterOrDigit(s.codePointBefore(s.length())) || end == text.length()
          || !Character.isLetterOrDigit(text.codePointAt(end));
      if (startOk && endOk) {
        int cp = CodePoints.toCodePoint(text, i);
        out.add(new int[] {cp, cp + CodePoints.length(s)});
      }
    }
    return out;
  }

  private static IllegalArgumentException fail(Fix fix, String why) {
    return new IllegalArgumentException("Fix " + fix + ": " + why);
  }
}
