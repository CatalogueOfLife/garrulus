package org.catalogueoflife.garrulus.indexer.content.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.catalogueoflife.garrulus.store.blob.BlobStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfStoreTest {

  @TempDir Path dir;

  static byte[] pdf(String variant) {
    try (InputStream in = PdfStoreTest.class.getResourceAsStream("/pdf/tiny.pdf")) {
      byte[] base = in.readAllBytes();
      byte[] extra = ("% " + variant + "\n").getBytes(StandardCharsets.US_ASCII);
      byte[] out = new byte[base.length + extra.length];
      System.arraycopy(base, 0, out, 0, base.length);
      System.arraycopy(extra, 0, out, base.length, extra.length);
      return out;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private long files(String tree) throws IOException {
    Path t = dir.resolve(tree);
    if (!Files.isDirectory(t)) return 0;
    try (Stream<Path> s = Files.walk(t)) {
      return s.filter(Files::isRegularFile).count();
    }
  }

  @Test
  void writesIntoTheRightTree() throws IOException {
    PdfStore store = new PdfStore(dir);
    byte[] open = pdf("open");
    byte[] closed = pdf("closed");

    String a = store.put(open, true);
    String b = store.put(closed, false);

    assertThat(a).isEqualTo(BlobStore.sha256(open));
    Path pa = dir.resolve("pdf-open").resolve(a.substring(0, 2)).resolve(a + ".pdf");
    Path pb = dir.resolve("pdf-closed").resolve(b.substring(0, 2)).resolve(b + ".pdf");
    assertThat(Files.readAllBytes(pa)).isEqualTo(open); // not gzipped
    assertThat(Files.readAllBytes(pb)).isEqualTo(closed);
    assertThat(store.get(a, true)).contains(open);
    assertThat(store.get(a, false)).isEmpty();
    assertThat(store.exists(b, false)).isTrue();
    assertThat(store.exists(b, true)).isFalse();
    // no temp files left behind
    assertThat(files("pdf-open")).isEqualTo(1);
    assertThat(files("pdf-closed")).isEqualTo(1);
  }

  @Test
  void sameBytesOneFile() throws IOException {
    PdfStore store = new PdfStore(dir);
    byte[] p = pdf("same");
    String a = store.put(p, false);
    String b = store.put(p, false);
    assertThat(a).isEqualTo(b);
    assertThat(files("pdf-closed")).isEqualTo(1);
  }

  @Test
  void teiNextToThePdf() throws IOException {
    PdfStore store = new PdfStore(dir);
    String sha = store.put(pdf("tei"), false);
    byte[] tei = "<TEI/>".getBytes(StandardCharsets.UTF_8);

    store.putTei(sha, false, "0.8.2", tei);

    Path f = dir.resolve("pdf-closed").resolve(sha.substring(0, 2)).resolve(sha + ".0.8.2.tei.xml.gz");
    assertThat(f).exists();
    assertThat(store.getTei(sha, false, "0.8.2")).contains(tei);
    assertThat(store.getTei(sha, false, "0.8.1")).isEmpty();
    assertThat(store.getTei(sha, true, "0.8.2")).isEmpty();
  }

  @Test
  void moveBetweenTrees() throws IOException {
    PdfStore store = new PdfStore(dir);
    byte[] p = pdf("move");
    String sha = store.put(p, false);
    store.putTei(sha, false, "0.8.1", "<a/>".getBytes(StandardCharsets.UTF_8));
    store.putTei(sha, false, "0.8.2", "<b/>".getBytes(StandardCharsets.UTF_8));
    store.markUnreadable(sha, false, "0.7.0");

    assertThat(store.move(sha, true)).isTrue();
    assertThat(store.unreadable(sha, true, "0.7.0")).isTrue(); // the marker goes with the PDF
    assertThat(store.unreadable(sha, false, "0.7.0")).isFalse();

    assertThat(store.get(sha, true)).contains(p);
    assertThat(store.get(sha, false)).isEmpty();
    assertThat(store.getTei(sha, true, "0.8.1")).contains("<a/>".getBytes(StandardCharsets.UTF_8));
    assertThat(store.getTei(sha, true, "0.8.2")).contains("<b/>".getBytes(StandardCharsets.UTF_8));
    assertThat(files("pdf-closed")).isZero();
    assertThat(files("pdf-open")).isEqualTo(4);

    // and back; a missing PDF moves nothing
    assertThat(store.move(sha, false)).isTrue();
    assertThat(store.get(sha, false)).contains(p);
    assertThat(store.move("ab" + "0".repeat(62), true)).isFalse();
  }

  @Test
  void deleteClosedRemovesThePdfAndItsTei() throws IOException {
    PdfStore store = new PdfStore(dir);
    String sha = store.put(pdf("delete"), false);
    store.putTei(sha, false, "0.8.2", "<a/>".getBytes(StandardCharsets.UTF_8));
    store.markUnreadable(sha, false, "0.8.1");

    assertThat(store.deleteClosed(sha)).isTrue();

    assertThat(files("pdf-closed")).isZero();
    assertThat(store.deleteClosed(sha)).isFalse();
  }

  @Test
  void aDeletedClosedTreeIsNoError() throws IOException {
    PdfStore store = new PdfStore(dir);
    String sha = store.put(pdf("gone"), false);
    store.putTei(sha, false, "0.8.2", "<a/>".getBytes(StandardCharsets.UTF_8));
    // the emergency removal: the whole folder deleted by hand
    try (Stream<Path> s = Files.walk(dir.resolve("pdf-closed"))) {
      s.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
    }

    assertThat(store.get(sha, false)).isEmpty();
    assertThat(store.getTei(sha, false, "0.8.2")).isEmpty();
    assertThat(store.exists(sha, false)).isFalse();
    assertThat(store.move(sha, true)).isFalse();
    assertThat(store.deleteClosed(sha)).isFalse();
    // writing again recreates the tree
    assertThat(store.put(pdf("gone"), false)).isEqualTo(sha);
    assertThat(store.exists(sha, false)).isTrue();
  }

  @Test
  void copyKeepsTheSourceAndTakesTheDerivedFiles() {
    PdfStore store = new PdfStore(dir);
    byte[] bytes = pdf("copy");
    String sha = store.put(bytes, true);
    store.putTei(sha, true, "0.8.2", "<TEI/>".getBytes(StandardCharsets.UTF_8));
    store.markUnreadable(sha, true, "0.7.0");

    assertThat(store.copy(sha, false)).isTrue();

    assertThat(store.get(sha, true)).contains(bytes);
    assertThat(store.get(sha, false)).contains(bytes);
    assertThat(store.getTei(sha, true, "0.8.2")).isPresent();
    assertThat(store.getTei(sha, false, "0.8.2")).isPresent();
    assertThat(store.unreadable(sha, false, "0.7.0")).isTrue();
    // a second copy changes nothing; a missing source is false
    assertThat(store.copy(sha, false)).isTrue();
    assertThat(store.copy(BlobStore.sha256(pdf("none")), false)).isFalse();
  }

  @Test
  void copyKeepsTheModificationTime(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    PdfStore store = new PdfStore(dir);
    String sha = store.put(pdf("mtime"), false);
    java.nio.file.Path closed = dir.resolve(PdfStore.CLOSED_TREE).resolve(sha.substring(0, 2)).resolve(sha + ".pdf");
    java.nio.file.attribute.FileTime old = java.nio.file.attribute.FileTime.from(java.time.Instant.parse(
        "2026-01-02T03:04:05Z"));
    java.nio.file.Files.setLastModifiedTime(closed, old);

    org.assertj.core.api.Assertions.assertThat(store.copy(sha, true)).isTrue();

    java.nio.file.Path open = dir.resolve(PdfStore.OPEN_TREE).resolve(sha.substring(0, 2)).resolve(sha + ".pdf");
    org.assertj.core.api.Assertions.assertThat(java.nio.file.Files.getLastModifiedTime(open)).isEqualTo(old);
  }
}
