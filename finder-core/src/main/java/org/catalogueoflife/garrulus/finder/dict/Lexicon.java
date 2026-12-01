package org.catalogueoflife.garrulus.finder.dict;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Words that are no taxon names but look like one: taxonomic author surnames ("Sander", "Meigen") and place names
 * ("Namibia", "Yunnan"). Stored as sorted 64-bit {@link ColDictionary#hash hashes} of the words as printed (capitalised),
 * so lookups are case-sensitive. Built offline by {@link LexiconBuilder} and loaded from a classpath resource next to
 * this class; a resource is loaded once per JVM.
 *
 * <p>Format (big-endian): magic {@code GLEX}, int version 1, then per list (SURNAME, PLACE) an int count and that many
 * sorted longs.
 */
public final class Lexicon {
  static final int MAGIC = 0x474C4558; // "GLEX"
  static final int VERSION = 1;
  /** A lexicon without words. */
  public static final Lexicon EMPTY = new Lexicon(new long[0], new long[0]);
  private static final Map<String, Lexicon> LOADED = new ConcurrentHashMap<>();

  private final long[] surnames;
  private final long[] places;

  private Lexicon(long[] surnames, long[] places) {
    this.surnames = surnames;
    this.places = places;
  }

  /**
   * The lexicon of the resource {@code <name>.bin} next to this class, loaded once per JVM.
   *
   * @throws IllegalStateException naming the resource when it is missing or damaged
   */
  public static Lexicon load(String name) {
    return LOADED.computeIfAbsent(name, n -> {
      String path = n + ".bin";
      try (InputStream in = Lexicon.class.getResourceAsStream(path)) {
        if (in == null) throw new IllegalStateException("No lexicon resource " + path + " next to " + Lexicon.class.getName());
        return read(in);
      } catch (IOException e) {
        throw new IllegalStateException("Cannot read lexicon resource " + path + ": " + e.getMessage(), e);
      }
    });
  }

  /** @throws IOException for a stream that is not a lexicon of this version */
  public static Lexicon read(InputStream raw) throws IOException {
    DataInputStream in = new DataInputStream(new BufferedInputStream(raw));
    if (in.readInt() != MAGIC) throw new IOException("Not a lexicon (magic)");
    int v = in.readInt();
    if (v != VERSION) throw new IOException("Lexicon version " + v + ", expected " + VERSION);
    return new Lexicon(list(in), list(in));
  }

  private static long[] list(DataInputStream in) throws IOException {
    int n = in.readInt();
    if (n < 0) throw new IOException("Negative lexicon list size");
    long[] a = new long[n];
    for (int i = 0; i < n; i++) a[i] = in.readLong();
    for (int i = 1; i < n; i++) {
      if (a[i - 1] > a[i]) throw new IOException("Lexicon list not sorted");
    }
    return a;
  }

  public boolean isSurname(String word) {
    return word != null && Arrays.binarySearch(surnames, ColDictionary.hash(word)) >= 0;
  }

  public boolean isPlace(String word) {
    return word != null && Arrays.binarySearch(places, ColDictionary.hash(word)) >= 0;
  }

  public int surnames() {
    return surnames.length;
  }

  public int places() {
    return places.length;
  }
}
