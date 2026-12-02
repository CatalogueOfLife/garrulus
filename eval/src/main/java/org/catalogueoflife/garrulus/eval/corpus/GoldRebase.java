package org.catalogueoflife.garrulus.eval.corpus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;

/**
 * Moves the annotations of a document whose source text changed after the annotation (OpenAlex rebuilt an abstract)
 * onto the new text. Both texts are cut into words and single punctuation marks, whitespace ignored, and aligned by
 * their longest common subsequence; a span whose first and last token are aligned and whose new text reads the same
 * moves, any other is lost. The new document carries the new text and its hash.
 */
public final class GoldRebase {
  private GoldRebase() {}

  /** lost and inserted read {@code <blockId> "<text>"}: spans that could not move, new text no annotation covers. */
  public record Rebased(GoldDocument doc, List<String> lost, List<String> inserted) {}

  /** The annotations of {@code annotated}, which holds the annotated text, on {@code newFlat} (blocks joined by a blank line). */
  public static Rebased rebase(GoldDocument annotated, String newFlat) {
    List<Block> blocks = annotated.document().blocks();
    String[] parts = newFlat.split("\n\n", -1);
    if (parts.length != blocks.size()) {
      throw new IllegalArgumentException("The new text of " + annotated.docId() + " has " + parts.length + " blocks, the annotated one "
          + blocks.size());
    }
    List<String> lost = new ArrayList<>();
    List<String> inserted = new ArrayList<>();
    List<Block> newBlocks = new ArrayList<>();
    List<GoldName> names = new ArrayList<>();
    List<GoldAct> acts = new ArrayList<>();
    for (int i = 0; i < blocks.size(); i++) {
      Block b = blocks.get(i);
      Alignment a = Alignment.of(b.text(), parts[i]);
      inserted.addAll(a.inserted().stream().map(s -> b.id() + " \"" + s + "\"").toList());
      for (GoldName n : annotated.names()) {
        if (!n.blockId().equals(b.id())) continue;
        int[] to = a.map(n.start(), n.end());
        if (to == null) lost.add(b.id() + " \"" + n.text() + "\"");
        else names.add(new GoldName(n.blockId(), to[0], to[1], n.text(), n.fullName(), n.rank(), n.authorship()));
      }
      for (GoldAct act : annotated.acts()) {
        if (!act.blockId().equals(b.id())) continue;
        int[] to = a.map(act.start(), act.end());
        if (to == null) lost.add(b.id() + " \"" + CodePoints.slice(b.text(), act.start(), act.end()) + "\" (act)");
        else acts.add(new GoldAct(act.blockId(), to[0], to[1], act.type(), act.nameText()));
      }
      newBlocks.add(new Block(b.id(), b.type(), b.level(), parts[i], b.styles(), b.sectionPath()));
    }
    Document d = new Document(annotated.document().id(), annotated.document().language(), newBlocks, annotated.document().meta());
    GoldDocument doc = new GoldDocument(annotated.docId(), annotated.corpus(), annotated.split(), annotated.license(), true,
        GoldDocument.textHash(d), d, names, acts, annotated.contexts(), annotated.mainSubjectNames());
    return new Rebased(doc, lost, inserted);
  }

  /**
   * Every stored document with its text: as stored, re-fetched, or, when the re-fetched text is no longer the annotated
   * one, rebased from its annotated text in {@code annotatedFlats} (by docId). A drifted document without its annotated
   * text is left out. Each rebase and each left-out document is logged.
   */
  public static List<GoldDocument> withTexts(List<GoldDocument> stored, TextRefetcher refetcher, Map<String, String> annotatedFlats,
      Consumer<String> log) {
    List<GoldDocument> out = new ArrayList<>();
    for (GoldDocument s : stored) {
      if (s.textRetained()) {
        out.add(s);
        continue;
      }
      String now = refetcher.refetch(s);
      if (GoldDocument.sha256(now).equals(s.textSha256())) {
        out.add(s.withText(now));
        continue;
      }
      String old = annotatedFlats.get(s.docId());
      if (old == null) {
        log.accept(s.docId() + ": the re-fetched text is not the annotated one and the annotated text is not given; left out");
        continue;
      }
      Rebased r = rebase(s.withText(old), now);
      log.accept(s.docId() + ": rebased onto the re-fetched text" + (r.lost().isEmpty() ? "" : ", lost " + String.join(", ", r.lost()))
          + (r.inserted().isEmpty() ? "" : ", new text " + String.join(", ", r.inserted())));
      out.add(r.doc());
    }
    return out;
  }

  /** Two block texts aligned token by token; offsets are code points. */
  private record Alignment(String oldText, String newText, int[][] oldTokens, int[][] newTokens, int[] toNew) {
    static Alignment of(String oldText, String newText) {
      int[][] o = tokens(oldText);
      int[][] n = tokens(newText);
      String[] os = strings(oldText, o);
      String[] ns = strings(newText, n);
      int[][] lcs = new int[os.length + 1][ns.length + 1];
      for (int i = os.length - 1; i >= 0; i--) {
        for (int j = ns.length - 1; j >= 0; j--) {
          lcs[i][j] = os[i].equals(ns[j]) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
        }
      }
      int[] toNew = new int[os.length];
      java.util.Arrays.fill(toNew, -1);
      for (int i = 0, j = 0; i < os.length && j < ns.length; ) {
        if (os[i].equals(ns[j])) toNew[i++] = j++;
        else if (lcs[i + 1][j] >= lcs[i][j + 1]) i++;
        else j++;
      }
      return new Alignment(oldText, newText, o, n, toNew);
    }

    /** The new span of the old span [start, end), or null when it does not move intact. */
    int[] map(int start, int end) {
      int first = tokenAt(oldTokens, start);
      int last = tokenAt(oldTokens, end - 1);
      if (first < 0 || last < 0 || toNew[first] < 0 || toNew[last] < 0) return null;
      int ns = newTokens[toNew[first]][0] + (start - oldTokens[first][0]);
      int ne = newTokens[toNew[last]][0] + (end - oldTokens[last][0]);
      if (ne <= ns || !CodePoints.slice(newText, ns, ne).equals(CodePoints.slice(oldText, start, end))) return null;
      return new int[] {ns, ne};
    }

    /** The runs of new tokens no old token aligns with, as text. */
    List<String> inserted() {
      boolean[] aligned = new boolean[newTokens.length];
      for (int t : toNew) if (t >= 0) aligned[t] = true;
      List<String> out = new ArrayList<>();
      for (int j = 0; j < newTokens.length; ) {
        if (aligned[j]) {
          j++;
          continue;
        }
        int k = j;
        while (k + 1 < newTokens.length && !aligned[k + 1]) k++;
        out.add(CodePoints.slice(newText, newTokens[j][0], newTokens[k][1]));
        j = k + 1;
      }
      return out;
    }

    private static int tokenAt(int[][] tokens, int cp) {
      for (int i = 0; i < tokens.length; i++) if (tokens[i][0] <= cp && cp < tokens[i][1]) return i;
      return -1;
    }

    /** Words (letters and digits) and single other marks, as code point spans; whitespace is no token. */
    private static int[][] tokens(String text) {
      List<int[]> out = new ArrayList<>();
      int[] cps = text.codePoints().toArray();
      for (int i = 0; i < cps.length; ) {
        if (Character.isWhitespace(cps[i])) {
          i++;
        } else if (Character.isLetterOrDigit(cps[i])) {
          int j = i;
          while (j < cps.length && Character.isLetterOrDigit(cps[j])) j++;
          out.add(new int[] {i, j});
          i = j;
        } else {
          out.add(new int[] {i, i + 1});
          i++;
        }
      }
      return out.toArray(new int[0][]);
    }

    private static String[] strings(String text, int[][] tokens) {
      String[] s = new String[tokens.length];
      for (int i = 0; i < tokens.length; i++) s[i] = CodePoints.slice(text, tokens[i][0], tokens[i][1]);
      return s;
    }
  }
}
