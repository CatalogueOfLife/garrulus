package org.catalogueoflife.garrulus.finder.dict;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A reviewed list of product, database, platform and gene-family names that are also COL genera ("Scopus", "Multiplex",
 * "Osca"), the evidence of the judge feature {@code product}. A text resource next to this class, one word per line as a
 * genus is written, {@code #} starts a comment. A changed list gets a new name, so the pipeline config key
 * {@code products} and with it the config hash change.
 */
public final class ProductWords {
  /** No word: the feature is false. */
  public static final ProductWords EMPTY = new ProductWords(Set.of());
  private static final Map<String, ProductWords> LOADED = new ConcurrentHashMap<>();

  private final Set<String> words;

  private ProductWords(Set<String> words) {
    this.words = words;
  }

  /**
   * The list of the resource {@code <name>.txt} next to this class, loaded once per JVM.
   *
   * @throws IllegalStateException naming the resource when it is missing or unreadable
   */
  public static ProductWords load(String name) {
    return LOADED.computeIfAbsent(name, n -> {
      String path = n + ".txt";
      try (InputStream in = ProductWords.class.getResourceAsStream(path)) {
        if (in == null) throw new IllegalStateException("No product word resource " + path + " next to " + ProductWords.class.getName());
        Set<String> words = new HashSet<>();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
          int hash = line.indexOf('#');
          String w = (hash < 0 ? line : line.substring(0, hash)).strip();
          if (!w.isEmpty()) words.add(w.toLowerCase(Locale.ROOT));
        }
        return new ProductWords(Set.copyOf(words));
      } catch (IOException e) {
        throw new IllegalStateException("Cannot read product word resource " + path + ": " + e.getMessage(), e);
      }
    });
  }

  /** @param word any case, may be null */
  public boolean contains(String word) {
    return word != null && words.contains(word.toLowerCase(Locale.ROOT));
  }

  public int size() {
    return words.size();
  }
}
