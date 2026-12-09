package org.catalogueoflife.garrulus.indexer.licence;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The licence values the mappers met and could not map to a code, counted in memory until {@link LicenceMissFlusher}
 * writes them to {@code licence_unmapped}. The mappers are static, so this is one process-wide counter: {@link #note}
 * is cheap and never fails, and at most {@link #MAX_PENDING} distinct values wait between two flushes (more are
 * dropped and counted in {@link #dropped}).
 *
 * <p>A value is trimmed, its whitespace collapsed and cut to {@link #MAX_LENGTH} code points. Access-right URIs
 * ({@code info:eu-repo/semantics/openAccess}) are no licence and are skipped; copyright statements ("Copyright (c) 2013
 * Daniel Leduc", "© The Authors", "Derechos de autor 2026 …", "Авторське право (c) 2021 …") are one value,
 * {@link #COPYRIGHT}, whatever the language, year and holder.
 */
public final class LicenceMisses {

  /** Where the value came from: Crossref licence URLs, OAI {@code dc:rights} or JATS, a JATS {@code license}, PMC, a Zenodo record's {@code rights}, a DataCite record's {@code rightsList}. */
  public static final String CROSSREF = "CROSSREF";
  public static final String OAI = "OAI";
  public static final String JATS = "JATS";
  public static final String PMC = "PMC";
  public static final String ZENODO = "ZENODO";
  public static final String DATACITE = "DATACITE";

  public static final String COPYRIGHT = "(a copyright statement)";
  static final int MAX_LENGTH = 300;
  static final int MAX_PENDING = 5000;
  private static final Pattern ACCESS_RIGHT = Pattern.compile("^info:eu-repo/semantics/\\w+$");
  /** "Copyright", "©", "(c)", also in the languages OJS writes them in ("Derechos de autor 2026 …", "Авторське право (c) …"). */
  private static final Pattern COPYRIGHT_STATEMENT = Pattern.compile("^(?:copyright\\b|©|\\(c\\)\\s"
      + "|derechos\\s+de\\s+autor\\b|direitos\\s+(?:de\\s+)?autor(?:ais)?\\b|droits?\\s+d['’]auteur\\b|urheberrecht\\b"
      + "|diritti\\s+d['’]autore\\b|prawa\\s+autorskie\\b|авторське\\s+право|авторское\\s+право)",
      Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  /** One value of one origin: the count and the first record seen with it. */
  public record Key(String origin, String value) {}

  static final class Pending {
    final AtomicLong seen = new AtomicLong();
    final @Nullable String example;

    Pending(@Nullable String example) {
      this.example = example;
    }
  }

  private static final Map<Key, Pending> PENDING = new ConcurrentHashMap<>();
  private static final AtomicLong DROPPED = new AtomicLong();

  private LicenceMisses() {
  }

  /** Counts a value that did not map; {@code example} is the DOI or record id that carried it (may be null). */
  public static void note(String origin, @Nullable String raw, @Nullable String example) {
    String v = clean(raw);
    if (v == null) return;
    Key key = new Key(origin, v);
    Pending p = PENDING.get(key);
    if (p == null) {
      if (PENDING.size() >= MAX_PENDING) {
        DROPPED.incrementAndGet();
        return;
      }
      p = PENDING.computeIfAbsent(key, k -> new Pending(example));
    }
    p.seen.incrementAndGet();
  }

  /** Counts every value of a record none of which mapped. */
  public static void noteAll(String origin, List<String> raw, @Nullable String example) {
    for (String r : raw) note(origin, r, example);
  }

  /** The value as it is stored, or null for one that is no licence (blank, an access right). */
  static @Nullable String clean(@Nullable String raw) {
    if (raw == null) return null;
    String v = raw.strip().replaceAll("\\s+", " ");
    if (v.isEmpty() || ACCESS_RIGHT.matcher(v.toLowerCase(Locale.ROOT)).matches()) return null;
    if (COPYRIGHT_STATEMENT.matcher(v).find()) return COPYRIGHT;
    return v.codePointCount(0, v.length()) <= MAX_LENGTH ? v : v.substring(0, v.offsetByCodePoints(0, MAX_LENGTH));
  }

  /** Takes the counts noted so far (each key once, with its count and example). */
  static Map<Key, Map.Entry<Long, @Nullable String>> drain() {
    Map<Key, Map.Entry<Long, @Nullable String>> out = new java.util.HashMap<>();
    for (Key k : List.copyOf(PENDING.keySet())) {
      Pending p = PENDING.remove(k);
      if (p != null) out.put(k, new java.util.AbstractMap.SimpleImmutableEntry<>(p.seen.get(), p.example));
    }
    return out;
  }

  /** Values dropped because too many were pending; reset by the call. */
  static long dropped() {
    return DROPPED.getAndSet(0);
  }

  /** Forgets everything pending (tests). */
  public static void reset() {
    PENDING.clear();
    DROPPED.set(0);
  }
}
