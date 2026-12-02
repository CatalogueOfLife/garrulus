package org.catalogueoflife.garrulus.finder.dict;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Builds a {@link Lexicon}: author surnames from the authorship columns of a ColDP {@code NameUsage.tsv}, places from
 * GeoNames dump files. Offline only (the eval command {@code build-lexicon}); the finder reads the result.
 */
public final class LexiconBuilder {
  private LexiconBuilder() {}

  /** The authorship columns of a NameUsage.tsv that hold surnames. */
  static final String[] AUTHORSHIP_COLUMNS = {"col:authorship", "col:combinationAuthorship", "col:basionymAuthorship"};
  /** A surname as printed: a capital, then at least two more letters, apostrophes or hyphens. */
  private static final Pattern WORD = Pattern.compile("\\p{Lu}[\\p{L}'’-]{2,}");
  /** How often a surname must occur in the authorships. */
  static final int MIN_SURNAME_COUNT = 2;

  /**
   * The surnames of the authorship columns: capitalised words of three letters or more that are not abbreviations (a
   * dot right after them: "Benth.", "L."). Lower-case particles (de, van, ex, in, et) never match. Only surnames seen at
   * least {@value #MIN_SURNAME_COUNT} times are kept.
   */
  public static Set<String> surnamesFromNameUsage(Reader tsv) throws IOException {
    return fromNameUsage(tsv).surnames();
  }

  /**
   * What a NameUsage.tsv gives a lexicon: the surnames of its authorship columns, without the words that are COL names, and
   * those names themselves, which a lexicon must never hold: a genus that is also a surname or a place ("Rana", "Rosa",
   * "Ursus") would be blocked as a name. A name is the col:uninomial of an accepted or provisionally accepted usage (a
   * genus or higher taxon); a generic name seen only in a species row ("Yunnan orbivirus", "Germany basifasciata") and a
   * synonym genus ("Linnaeus Pickering, 1861", "Murcia") are not, those words are far more often the person or the place.
   * Without a col:status column every row counts as accepted.
   */
  public record Words(Set<String> surnames, Set<String> names) {}

  /** See {@link Words}; one pass over the file. */
  public static Words fromNameUsage(Reader tsv) throws IOException {
    BufferedReader r = new BufferedReader(tsv, 1 << 16);
    String header = r.readLine();
    if (header == null) throw new IOException("Empty NameUsage.tsv");
    String[] cols = header.split("\t", -1);
    int[] idx = Arrays.stream(AUTHORSHIP_COLUMNS).mapToInt(c -> indexOf(cols, c)).filter(i -> i >= 0).toArray();
    if (idx.length == 0) throw new IOException("No authorship column in NameUsage.tsv");
    int uni = indexOf(cols, "col:uninomial");
    int status = indexOf(cols, "col:status");
    Set<String> names = new HashSet<>();
    Map<String, Integer> counts = new HashMap<>();
    String line;
    while ((line = r.readLine()) != null) {
      String[] f = line.split("\t", -1);
      if (uni >= 0 && uni < f.length && !f[uni].isEmpty() && accepted(f, status)) names.add(f[uni]);
      for (int i : idx) {
        if (i >= f.length || f[i].isEmpty()) continue;
        Matcher m = WORD.matcher(f[i]);
        while (m.find()) {
          if (m.end() < f[i].length() && f[i].charAt(m.end()) == '.') continue;
          counts.merge(m.group(), 1, Integer::sum);
        }
      }
    }
    Set<String> out = new HashSet<>();
    counts.forEach((w, n) -> {
      if (n >= MIN_SURNAME_COUNT && !names.contains(w)) out.add(w);
    });
    return new Words(out, names);
  }

  /** The words that are no COL name. */
  public static Set<String> withoutNames(Set<String> words, Set<String> names) {
    Set<String> out = new HashSet<>(words);
    out.removeAll(names);
    return out;
  }

  /** The {@link Words} of the NameUsage.tsv entry of an XR zip. */
  public static Words fromXrZip(InputStream raw) throws IOException {
    try (ZipInputStream zin = new ZipInputStream(raw, StandardCharsets.UTF_8)) {
      ZipEntry e;
      while ((e = zin.getNextEntry()) != null) {
        if (e.getName().endsWith("NameUsage.tsv")) return fromNameUsage(new InputStreamReader(zin, StandardCharsets.UTF_8));
      }
    }
    throw new IOException("No NameUsage.tsv in the XR zip");
  }

  /**
   * One-word place names (name and ASCII name) of GeoNames {@code cities1000.txt}, {@code admin1CodesASCII.txt},
   * {@code admin2Codes.txt} and {@code countryInfo.txt} in {@code dir}; a missing file is skipped. Alternate names are
   * not read.
   */
  public static Set<String> placesFromGeoNames(Path dir) throws IOException {
    Set<String> out = new HashSet<>();
    columns(dir.resolve("cities1000.txt"), out, 1, 2);
    columns(dir.resolve("admin1CodesASCII.txt"), out, 1, 2);
    columns(dir.resolve("admin2Codes.txt"), out, 1, 2);
    columns(dir.resolve("countryInfo.txt"), out, 4);
    return out;
  }

  private static void columns(Path file, Set<String> out, int... cols) throws IOException {
    if (!Files.isRegularFile(file)) return;
    try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
      String line;
      while ((line = r.readLine()) != null) {
        if (line.startsWith("#")) continue;
        String[] f = line.split("\t", -1);
        for (int c : cols) {
          if (c < f.length && oneWord(f[c])) out.add(f[c]);
        }
      }
    }
  }

  private static boolean oneWord(String s) {
    return !s.isEmpty() && Character.isUpperCase(s.codePointAt(0)) && s.codePoints().noneMatch(Character::isWhitespace);
  }

  /** Writes a lexicon of these words, see {@link Lexicon} for the format. */
  public static void write(Set<String> surnames, Set<String> places, OutputStream raw) throws IOException {
    DataOutputStream out = new DataOutputStream(raw);
    out.writeInt(Lexicon.MAGIC);
    out.writeInt(Lexicon.VERSION);
    list(surnames, out);
    list(places, out);
    out.flush();
  }

  private static void list(Set<String> words, DataOutputStream out) throws IOException {
    long[] h = words.stream().mapToLong(ColDictionary::hash).distinct().sorted().toArray();
    out.writeInt(h.length);
    for (long x : h) out.writeLong(x);
  }

  private static boolean accepted(String[] f, int status) {
    if (status < 0) return true;
    String s = status < f.length ? f[status] : "";
    return s.equals("accepted") || s.equals("provisionally accepted");
  }

  private static int indexOf(String[] cols, String name) {
    for (int i = 0; i < cols.length; i++) {
      if (cols[i].equals(name)) return i;
    }
    return -1;
  }
}
