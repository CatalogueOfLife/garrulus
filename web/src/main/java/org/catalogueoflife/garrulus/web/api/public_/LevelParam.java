package org.catalogueoflife.garrulus.web.api.public_;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The repeatable {@code level} parameter of work, source and feed searches: exact journal levels
 * ({@code TAXONOMIC}, {@code SPECIES}, {@code BROAD}, any case), OR-ed; {@code none} selects journals without a level
 * (the facet shows them as an empty value). 400 for any other value.
 */
public final class LevelParam {

  public static final Set<String> LEVELS = Set.of("TAXONOMIC", "SPECIES", "BROAD");

  /** The value that selects journals without a level. */
  public static final String NONE = "none";

  private LevelParam() {}

  /** The levels as the filter holds them: upper case, {@code ''} for none; empty for no restriction. */
  public static List<String> parse(@Nullable Collection<String> values) {
    if (values == null) {
      return List.of();
    }
    Set<String> out = new LinkedHashSet<>();
    for (String v : values) {
      out.add(one(v));
    }
    return List.copyOf(out);
  }

  /** One value: its level, {@code ''} for none; 400 for an unknown one. */
  public static String one(@Nullable String v) {
    String s = v == null ? "" : v.strip();
    if (s.equalsIgnoreCase(NONE)) {
      return "";
    }
    String up = s.toUpperCase(Locale.ROOT);
    if (!LEVELS.contains(up)) {
      throw WorkController.bad("unknown level " + v);
    }
    return up;
  }
}
