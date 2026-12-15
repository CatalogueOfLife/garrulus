package org.catalogueoflife.garrulus.search;

import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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

  /** What a plain index name is made of: no list, wildcard, path, space, upper case or leading {@code _ - +}. */
  private static final Pattern PLAIN_NAME = Pattern.compile("[a-z0-9][a-z0-9._-]*");

  /** The names of one prefix, by prefix (a handful per JVM). */
  private static final Map<String, Pattern> OURS = new ConcurrentHashMap<>();

  /**
   * Whether an index or alias name belongs to Garrulus: one of the names this installation makes, the alias
   * {@code <prefix>-v<N>}, a physical index {@code <prefix>-v<N>-<yyyyMMdd-HHmmss>} or a scale test's scratch index
   * {@code <prefix>-scale-<yyyyMMdd-HHmmss>}, and one plain name ({@code [a-z0-9][a-z0-9._-]*}, so Elasticsearch cannot
   * read it as a list, a wildcard or a path). Every administrative call is guarded by this, so neither
   * {@code garrulus-works-a,clbprod} nor an index of another installation whose prefix starts with ours
   * ({@code garrulus-works-dev-v1-…} beside {@code garrulus-works}) is ours.
   */
  public static boolean ours(String prefix, String indexName) {
    if (prefix == null || indexName == null || !plainPrefix(prefix) || !PLAIN_NAME.matcher(indexName).matches()) {
      return false;
    }
    return OURS.computeIfAbsent(prefix, p -> Pattern.compile(
        "^" + Pattern.quote(p) + "-(?:v\\d{1,9}(?:-\\d{8}-\\d{6})?|scale-\\d{8}-\\d{6})$"))
        .matcher(indexName).matches();
  }

  /** Whether a prefix is itself a plain name; a prefix that is not could never name an index of ours. */
  public static boolean plainPrefix(String prefix) {
    return prefix != null && PLAIN_NAME.matcher(prefix).matches();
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
