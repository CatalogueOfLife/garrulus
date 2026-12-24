package org.catalogueoflife.garrulus.finder.service;

import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The finder on one {@code dictionary-<key>.bin} of a folder, exchanged while the service runs when a caller expects
 * another key whose file is there. A call in flight ends on the dictionary it started with; both are in memory until then.
 */
final class DictionaryFolderFinder implements NameFinder {
  private static final System.Logger LOG = System.getLogger(DictionaryFolderFinder.class.getName());
  /** Also the check of a key that comes with a request: digits only, so it cannot name a file elsewhere. */
  private static final Pattern FILE = Pattern.compile("dictionary-(\\d{1,9})\\.bin");

  private final Path dir;
  private final Function<Path, NameFinder> build;
  private final AtomicBoolean loading = new AtomicBoolean();
  private volatile NameFinder current;

  DictionaryFolderFinder(Path dir, Path first, Function<Path, NameFinder> build) {
    this.dir = dir;
    this.build = build;
    this.current = build.apply(first);
  }

  /** The dictionary of the highest key in the folder, null if it has none. */
  static @Nullable Path newest(Path dir) throws IOException {
    if (!Files.isDirectory(dir)) return null;
    try (Stream<Path> s = Files.list(dir)) {
      return s.filter(p -> key(p) >= 0).max(Comparator.comparingInt(DictionaryFolderFinder::key)).orElse(null);
    }
  }

  private static int key(Path p) {
    Matcher m = FILE.matcher(p.getFileName().toString());
    return m.matches() ? Integer.parseInt(m.group(1)) : -1;
  }

  NameFinder current() {
    return current;
  }

  /**
   * Starts to load the dictionary of {@code key} in the background, unless a load is running; false if the folder has no
   * such file. A file that cannot be read (a copy that is still under way) leaves the dictionary in use as it is.
   */
  boolean load(String key) {
    String name = "dictionary-" + key + ".bin";
    if (!FILE.matcher(name).matches() || !Files.isRegularFile(dir.resolve(name))) return false;
    if (loading.compareAndSet(false, true)) {
      Thread.ofPlatform().daemon().name("load-dictionary").start(() -> {
        try {
          NameFinder next = build.apply(dir.resolve(name));
          if (key.equals(next.info().dictionaryKey())) {
            current = next;
            LOG.log(System.Logger.Level.INFO, "Now on {0}", name);
          } else {
            LOG.log(System.Logger.Level.WARNING, "{0} holds release {1}: not used", name, next.info().dictionaryKey());
          }
        } catch (RuntimeException e) {
          LOG.log(System.Logger.Level.WARNING, "Cannot load {0}: {1}", name, e.toString());
        } finally {
          loading.set(false);
        }
      });
    }
    return true;
  }

  @Override
  public FinderInfo info() {
    return current.info();
  }

  @Override
  public FinderResult find(Document doc, FinderOptions opts) {
    return current.find(doc, opts);
  }
}
