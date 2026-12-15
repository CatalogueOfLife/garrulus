package org.catalogueoflife.garrulus.eval.corpus;

import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Gold corpora as gzipped JSON lines, one {@link GoldDocument} per line. */
public final class CorpusStore {
  private CorpusStore() {}

  /**
   * Writes the documents as given; call {@link GoldDocument#withoutText()} first for licences that forbid storing text. The
   * file is written next to its target and moved into place, so a failed write leaves an existing corpus intact.
   */
  public static void write(Path jsonlGz, List<GoldDocument> docs) {
    Path tmp = null;
    try {
      Path dir = jsonlGz.toAbsolutePath().getParent();
      Files.createDirectories(dir);
      tmp = Files.createTempFile(dir, jsonlGz.getFileName().toString(), ".tmp");
      try (BufferedWriter w = new BufferedWriter(new java.io.OutputStreamWriter(
          new GZIPOutputStream(Files.newOutputStream(tmp)), StandardCharsets.UTF_8))) {
        for (GoldDocument d : docs) {
          w.write(FinderJson.mapper().writeValueAsString(d));
          w.write('\n');
        }
      }
      try {
        Files.move(tmp, jsonlGz, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(tmp, jsonlGz, StandardCopyOption.REPLACE_EXISTING);
      }
      tmp = null;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      if (tmp != null) {
        try {
          Files.deleteIfExists(tmp);
        } catch (IOException ignored) {
          // best effort
        }
      }
    }
  }

  /**
   * Reads the corpus. A document with textRetained=false needs the refetcher: its text is re-fetched and put back, and the
   * SHA-256 must match, otherwise this throws an IllegalStateException naming the docId.
   */
  public static List<GoldDocument> read(Path jsonlGz, @Nullable TextRefetcher refetcher) {
    return read(jsonlGz, refetcher, null);
  }

  /**
   * As {@link #read(Path, TextRefetcher)}; with {@code onDrift}, a document whose re-fetched text no longer matches its
   * annotation (the source changed it) is left out and reported there instead of failing the whole read.
   */
  public static List<GoldDocument> read(Path jsonlGz, @Nullable TextRefetcher refetcher,
      java.util.function.@Nullable Consumer<String> onDrift) {
    List<GoldDocument> out = new ArrayList<>();
    try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(
        new GZIPInputStream(Files.newInputStream(jsonlGz)), StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        if (line.isBlank()) continue;
        GoldDocument d = FinderJson.mapper().readValue(line, GoldDocument.class);
        if (!d.textRetained()) {
          if (refetcher == null) {
            throw new IllegalStateException("Document " + d.docId() + " has no stored text and no TextRefetcher was given");
          }
          try {
            d = d.withText(refetcher.refetch(d));
          } catch (GoldDocument.TextDrift e) {
            if (onDrift == null) throw e;
            onDrift.accept(e.getMessage() + "; left out");
            continue;
          }
        } else if (!GoldDocument.textHash(d.document()).equals(d.textSha256())) {
          throw new IllegalStateException("Stored text of " + d.docId() + " does not match its SHA-256");
        }
        out.add(d);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }

  /** The documents as stored: no text is re-fetched or checked, a document without stored text keeps its empty blocks. */
  public static List<GoldDocument> readStored(Path jsonlGz) {
    List<GoldDocument> out = new ArrayList<>();
    try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(
        new GZIPInputStream(Files.newInputStream(jsonlGz)), StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        if (!line.isBlank()) out.add(FinderJson.mapper().readValue(line, GoldDocument.class));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }

  /** One stored document with its text re-fetched and checked against its SHA-256 (as {@link #read} does for each). */
  public static GoldDocument refetched(GoldDocument stored, TextRefetcher refetcher) {
    return stored.withText(refetcher.refetch(stored));
  }

  static String flat(GoldDocument d) {
    return FlatText.of(d.document()).text();
  }
}
