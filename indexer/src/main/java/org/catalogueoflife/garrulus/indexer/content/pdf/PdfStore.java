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
  private static final String UNREADABLE_SUFFIX = ".unreadable";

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

  /** True when the TEI that GROBID {@code grobidVersion} made of the PDF is kept (the file is not read). */
  public boolean hasTei(String sha, boolean open, String grobidVersion) {
    return Files.isRegularFile(teiPath(sha, open, grobidVersion));
  }

  /** True when any TEI of the PDF is kept, whatever GROBID version made it. */
  public boolean hasAnyTei(String sha, boolean open) {
    return !derivedFiles(sha, open, "*" + TEI_SUFFIX).isEmpty();
  }

  /**
   * Notes that GROBID {@code grobidVersion} could not read the PDF (an empty marker next to it), so the same version is
   * not asked again; it moves and is deleted with the PDF.
   */
  public void markUnreadable(String sha, boolean open, String grobidVersion) {
    write(pdfPath(sha, open).resolveSibling(sha + "." + safeVersion(grobidVersion) + UNREADABLE_SUFFIX), new byte[0]);
  }

  /** True when GROBID {@code grobidVersion} could not read the PDF ({@link #markUnreadable}). */
  public boolean unreadable(String sha, boolean open, String grobidVersion) {
    return Files.isRegularFile(
        pdfPath(sha, open).resolveSibling(sha + "." + safeVersion(grobidVersion) + UNREADABLE_SUFFIX));
  }

  /**
   * The most recently written TEI of the PDF (by file time), whatever GROBID version made it; empty when there is
   * none.
   */
  public Optional<byte[]> newestTei(String sha, boolean open) {
    Path newest = null;
    long newestTime = Long.MIN_VALUE;
    for (Path t : derivedFiles(sha, open, "*" + TEI_SUFFIX)) {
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
   * Moves the PDF and its TEI files (and unreadable markers) into the other tree (a licence that became open, or stopped being open). False when
   * the PDF is not in the source tree. A file the target already holds (the same bytes) is kept there and the source's
   * copy dropped.
   */
  public boolean move(String sha, boolean toOpen) {
    Path from = pdfPath(sha, !toOpen);
    if (!Files.isRegularFile(from)) return false;
    List<Path> files = new ArrayList<>(derivedFiles(sha, !toOpen, DERIVED));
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

  /**
   * Copies the PDF and its TEI files (and unreadable markers) into the other tree, keeping the source: for a file
   * several works share whose rows disagree about the store. A file the target already holds is left as it is. False
   * when the PDF is not in the source tree.
   */
  public boolean copy(String sha, boolean toOpen) {
    Path from = pdfPath(sha, !toOpen);
    if (!Files.isRegularFile(from)) return false;
    List<Path> files = new ArrayList<>(derivedFiles(sha, !toOpen, DERIVED));
    files.add(from); // the PDF last
    for (Path f : files) {
      Path to = pdfPath(sha, toOpen).resolveSibling(f.getFileName());
      if (Files.isRegularFile(to)) continue;
      try {
        Files.createDirectories(to.getParent());
        Path tmp = Files.createTempFile(to.getParent(), ".tmp-", ".part");
        try {
          // the modification time goes with it: the open tree's purge and the backups read it
          Files.copy(f, tmp, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
          moveAtomically(tmp, to);
        } finally {
          Files.deleteIfExists(tmp);
        }
      } catch (NoSuchFileException e) {
        // removed meanwhile: nothing to copy
      } catch (IOException e) {
        throw new UncheckedIOException("Cannot copy " + f + " to " + to, e);
      }
    }
    return true;
  }

  /** Deletes a closed PDF, its TEI files and unreadable markers. False when the PDF was not there. */
  public boolean deleteClosed(String sha) {
    try {
      for (Path t : derivedFiles(sha, false, DERIVED)) Files.deleteIfExists(t);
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

  /** The files made from a PDF: its TEI files and unreadable markers. */
  private static final String DERIVED = "*{" + TEI_SUFFIX + "," + UNREADABLE_SUFFIX + "}";

  /** The files {@code <sha>.<glob>} next to the PDF. */
  private List<Path> derivedFiles(String sha, boolean open, String glob) {
    Path dir = pdfPath(sha, open).getParent();
    List<Path> out = new ArrayList<>();
    if (!Files.isDirectory(dir)) return out;
    try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, sha + "." + glob)) {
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
