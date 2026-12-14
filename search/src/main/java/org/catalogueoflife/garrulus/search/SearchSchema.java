package org.catalogueoflife.garrulus.search;

import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The version of the works index and the names of its aliases and indices.
 *
 * <p>{@link #VERSION} is bumped when {@code works-index.json} changes in a way web's queries depend on: web reads the
 * alias of its own version, the indexer builds the new version beside it (two-step deploy, indexer first). Other
 * changes to the definition keep the version; the next {@code SEARCH_REBUILD} applies them.
 */
public final class SearchSchema {

  public static final int VERSION = 1;

  private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

  private SearchSchema() {
  }

  /** The alias of this schema version: {@code <prefix>-v<VERSION>}. */
  public static String alias(String prefix) {
    return prefix + "-v" + VERSION;
  }

  /** A physical index of this version: {@code <prefix>-v<VERSION>-<yyyyMMdd-HHmmss>} (UTC). */
  public static String newIndexName(String prefix, Instant now) {
    return alias(prefix) + "-" + STAMP.format(now);
  }

  /** Whether an index or alias name belongs to Garrulus: it starts with {@code <prefix>-}. */
  public static boolean ours(String prefix, String indexName) {
    return indexName != null && indexName.startsWith(prefix + "-");
  }

  /** The schema version in a name of the form {@code <prefix>-v<N>} or {@code <prefix>-v<N>-…}; -1 for any other. */
  public static int versionOf(String prefix, String name) {
    if (name == null) return -1;
    Matcher m = Pattern.compile("^" + Pattern.quote(prefix) + "-v(\\d{1,9})(?:-.*)?$").matcher(name);
    return m.matches() ? Integer.parseInt(m.group(1)) : -1;
  }

  /** The settings and mapping of a works index (the body of a create-index request). */
  public static InputStream indexDefinition() {
    InputStream in = SearchSchema.class.getResourceAsStream("works-index.json");
    if (in == null) throw new IllegalStateException("works-index.json is missing from the search module");
    return in;
  }
}
