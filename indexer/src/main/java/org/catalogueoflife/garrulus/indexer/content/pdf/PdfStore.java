package org.catalogueoflife.garrulus.indexer.content.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The fetched PDFs and GROBID's TEI of them, in two trees of the blob directory: {@code pdf-open/} for works with an open
 * licence and {@code pdf-closed/} for every other work. The closed tree is read only by the indexer (GROBID again), never
 * served or linked by {@code web}, and can be removed at once by deleting the folder (an emergency, by hand on the NFS).
 *
 * <p>A PDF is {@code <tree>/<sha256[0:2]>/<sha256>.pdf}, as fetched (not gzipped); its TEI lies next to it,
 * {@code <sha256>.<grobid version>.tei.xml.gz}, one per GROBID version. Files are content-addressed: the same bytes are
 * one file per tree, written through a temporary file and an atomic move. A missing file or tree is never an error:
 * reads give nothing, moves and deletes report false.
 */
@Component
public class PdfStore {

  public static final String OPEN_TREE = "pdf-open";
  public static final String CLOSED_TREE = "pdf-closed";
  private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");
  private static final String TEI_SUFFIX = ".tei.xml.gz";

  private final Path root;

  public PdfStore(Path blobsDir) {
    this.root = blobsDir;
  }

  /** Spring: the trees lie in the blob directory ({@code garrulus.blobs.dir}). */
  @Autowired
  public PdfStore(@Value("${garrulus.blobs.dir:./data/blobs}") String blobsDir) {
    this(Path.of(blobsDir));
  }

  /** Stores the PDF in the open or closed tree and returns its sha256; bytes already there are not written again. */
  public String put(byte[] pdf, boolean open) {
    String sha = BlobStore.sha256(pdf);
    Path target = pdfPath(sha, open);
    if (Files.isRegularFile(target)) return sha;
    write(target, pdf);
    return sha;
  }

  public boolean exists(String sha, boolean open) {
    return Files.isRegularFile(pdfPath(sha, open));
  }

  public Optional<byte[]> get(String sha, boolean open) {
    return read(pdfPath(sha, open));
  }

  /** Stores GROBID's TEI of a stored PDF, gzipped, next to it (whether the PDF is still there or not). */
  public void putTei(String sha, boolean open, String grobidVersion, byte[] tei) {
    ByteArrayOutputStream out = new ByteArrayOutputStream(tei.length / 4 + 64);
    try (OutputStream gz = new GZIPOutputStream(out)) {
      gz.write(tei);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    write(teiPath(sha, open, grobidVersion), out.toByteArray());
  }

  /** The TEI that GROBID {@code grobidVersion} made of the PDF, unzipped; empty when there is none. */
  public Optional<byte[]> getTei(String sha, boolean open, String grobidVersion) {
    Optional<byte[]> gz = read(teiPath(sha, open, grobidVersion));
    if (gz.isEmpty()) return gz;
    try (InputStream in = new GZIPInputStream(new java.io.ByteArrayInputStream(gz.get()))) {
      return Optional.of(in.readAllBytes());
    } catch (IOException e) {
      throw new UncheckedIOException("Unreadable TEI of " + sha, e);
    }
  }

  /** The most recently written TEI of the PDF, whatever GROBID version made it; empty when there is none. */
  public Optional<byte[]> newestTei(String sha, boolean open) {
    Path newest = null;
    long newestTime = Long.MIN_VALUE;
    for (Path t : teiFiles(sha, open)) {
      try {
        long m = Files.getLastModifiedTime(t).toMillis();
        if (newest == null || m > newestTime) {
          newest = t;
          newestTime = m;
        }
      } catch (IOException e) {
        // gone meanwhile
      }
    }
    if (newest == null) return Optional.empty();
    String name = newest.getFileName().toString();
    String version = name.substring(sha.length() + 1, name.length() - TEI_SUFFIX.length());
    return getTei(sha, open, version);
  }

  /**
   * Moves the PDF and its TEI files into the other tree (a licence that became open, or stopped being open). False when
   * the PDF is not in the source tree. A file the target already holds (the same bytes) is kept there and the source's
   * copy dropped.
   */
  public boolean move(String sha, boolean toOpen) {
    Path from = pdfPath(sha, !toOpen);
    if (!Files.isRegularFile(from)) return false;
    List<Path> files = new ArrayList<>(teiFiles(sha, !toOpen));
    files.add(from); // the PDF last: a move cut short leaves the PDF where its rows say it is
    for (Path f : files) {
      Path to = pdfPath(sha, toOpen).resolveSibling(f.getFileName());
      try {
        Files.createDirectories(to.getParent());
        if (Files.isRegularFile(to)) {
          Files.deleteIfExists(f);
        } else {
          moveAtomically(f, to);
        }
      } catch (NoSuchFileException e) {
        // removed meanwhile: nothing to move
      } catch (IOException e) {
        throw new UncheckedIOException("Cannot move " + f + " to " + to, e);
      }
    }
    return true;
  }

  /** Deletes a closed PDF and its TEI files. False when the PDF was not there. */
  public boolean deleteClosed(String sha) {
    try {
      for (Path t : teiFiles(sha, false)) Files.deleteIfExists(t);
      return Files.deleteIfExists(pdfPath(sha, false));
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot delete the closed PDF " + sha, e);
    }
  }

  // ---- paths and files

  Path tree(boolean open) {
    return root.resolve(open ? OPEN_TREE : CLOSED_TREE);
  }

  Path pdfPath(String sha, boolean open) {
    return tree(open).resolve(checked(sha).substring(0, 2)).resolve(sha + ".pdf");
  }

  Path teiPath(String sha, boolean open, String grobidVersion) {
    return pdfPath(sha, open).resolveSibling(sha + "." + safeVersion(grobidVersion) + TEI_SUFFIX);
  }

  /** A GROBID version as a file name part: anything but letters, digits, dot, dash and underscore becomes {@code _}. */
  static String safeVersion(String v) {
    String s = v == null ? "" : v.strip().replaceAll("[^A-Za-z0-9._-]", "_");
    if (s.isEmpty() || s.startsWith(".")) s = "v" + s;
    return s;
  }

  private static String checked(String sha) {
    if (sha == null || !SHA.matcher(sha).matches()) throw new IllegalArgumentException("Not a sha256: " + sha);
    return sha;
  }

  private List<Path> teiFiles(String sha, boolean open) {
    Path dir = pdfPath(sha, open).getParent();
    List<Path> out = new ArrayList<>();
    if (!Files.isDirectory(dir)) return out;
    try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, sha + ".*" + TEI_SUFFIX)) {
      s.forEach(out::add);
    } catch (NoSuchFileException e) {
      return out;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out;
  }

  private static Optional<byte[]> read(Path p) {
    try {
      return Optional.of(Files.readAllBytes(p));
    } catch (NoSuchFileException e) {
      return Optional.empty();
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot read " + p, e);
    }
  }

  private static void write(Path target, byte[] bytes) {
    try {
      Files.createDirectories(target.getParent());
      Path tmp = Files.createTempFile(target.getParent(), ".tmp-", ".part");
      try {
        Files.write(tmp, bytes);
        moveAtomically(tmp, target);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot write " + target, e);
    }
  }

  private static void moveAtomically(Path from, Path to) throws IOException {
    try {
      Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
    } catch (FileAlreadyExistsException e) {
      Files.deleteIfExists(from); // written meanwhile by another worker: the same bytes
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
    }
  }
}
