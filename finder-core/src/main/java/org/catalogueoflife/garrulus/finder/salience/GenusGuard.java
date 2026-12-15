package org.catalogueoflife.garrulus.finder.salience;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The genus guard: a genus that nothing in the work supports is never a main subject. A lone genus-rank uninomial
 * that COL knows is often a word of another kind ("Scopus" the database, "Karnataka" the place, "Sousa" an author), so
 * it needs a support. Only names of kind UNINOMIAL with the parsed rank GENUS are checked; a checked name is supported
 * by any of these, each outside REFERENCE blocks:
 * <ul>
 *   <li>a mention of it with an act,</li>
 *   <li>a mention of it in italics or taxon markup ({@code marked}),</li>
 *   <li>a mention of it with a rank word naming its rank beside it ("the genus Sousa", {@code rankWord}),</li>
 *   <li>a mention of it with a qualifier ("Gracilaria sp.", "Besnoitia spp.", {@code qualified}),</li>
 *   <li>a mention of another name that starts with its name and a space (a species or subgenus of it).</li>
 * </ul>
 * Pure: the caller decides what to do with the result (the indexer drops the main-subject flag, salience stays).
 */
public final class GenusGuard {

  /** A name of the work: {@code key} is whatever the caller groups mentions by; kind and rank as the finder gave them. */
  public record Name(String key, String name, String kind, @Nullable String rank) {}

  /** One mention of the name with key {@code key}; {@code qualified}: it has a non-blank qualifier. */
  public record MentionView(String key, String blockType, @Nullable String actType, boolean marked, boolean rankWord,
      boolean qualified) {}

  private GenusGuard() {}

  /** True for the names the guard checks: uninomials of the parsed rank genus. */
  public static boolean checked(Name n) {
    return "UNINOMIAL".equals(n.kind()) && "GENUS".equals(n.rank());
  }

  /** The keys of the checked names nothing supports, in the order of {@code names}. */
  public static Set<String> unsupported(List<Name> names, List<MentionView> mentions) {
    Set<String> outside = new HashSet<>(); // keys with a mention outside the references
    Set<String> supported = new HashSet<>(); // keys with an act, markup, a rank word or a qualifier there
    for (MentionView m : mentions) {
      if ("REFERENCE".equals(m.blockType())) continue;
      outside.add(m.key());
      if (m.actType() != null || m.marked() || m.rankWord() || m.qualified()) supported.add(m.key());
    }
    List<Name> candidates = new ArrayList<>();
    for (Name n : names) if (checked(n)) candidates.add(n);
    if (candidates.isEmpty()) return Set.of();
    // the first words of the names mentioned outside the references: "Carabus (Morphocarabus) monilis" gives "Carabus"
    Set<String> withPrefix = new HashSet<>();
    for (Name n : names) {
      if (!outside.contains(n.key())) continue;
      int sp = n.name().indexOf(' ');
      if (sp > 0) withPrefix.add(n.name().substring(0, sp));
    }
    Set<String> out = new LinkedHashSet<>();
    for (Name n : candidates) {
      if (supported.contains(n.key()) || withPrefix.contains(n.name())) continue;
      out.add(n.key());
    }
    return out;
  }
}
