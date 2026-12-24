package org.catalogueoflife.garrulus.finder.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import org.catalogueoflife.garrulus.finder.api.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** The dictionary a caller expects is taken from the folder while the service runs. */
class DictionaryFolderFinderTest {
  @TempDir
  Path dir;

  /** A finder whose dictionary key is the content of its file. */
  private static NameFinder read(Path file) {
    String key;
    try {
      key = Files.readString(file);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    if (key.isEmpty()) throw new IllegalArgumentException("half a file");
    FinderInfo info = new FinderInfo("pipeline", "1", "cfg", key);
    return new NameFinder() {
      @Override
      public FinderInfo info() {
        return info;
      }

      @Override
      public FinderResult find(Document doc, FinderOptions opts) {
        return new FinderResult(info, null, null, null, null, null);
      }
    };
  }

  private Path file(String key, String content) throws Exception {
    return Files.writeString(dir.resolve("dictionary-" + key + ".bin"), content);
  }

  private static FindRequest expecting(String config, String key) {
    return new FindRequest(new Document("d", null, List.of(), Map.of()), null, new FinderInfo("pipeline", "1", config, key));
  }

  @Test
  void theDictionaryACallerExpectsIsLoadedWithoutARestart() throws Exception {
    file("99", "99");
    file("100", "100");
    assertThat(DictionaryFolderFinder.newest(dir)).hasFileName("dictionary-100.bin");
    FindController c = new FindController(new DictionaryFolderFinder(dir, DictionaryFolderFinder.newest(dir),
        DictionaryFolderFinderTest::read), 0);
    assertThat(c.find(expecting("cfg", "100")).info().dictionaryKey()).isEqualTo("100");

    assertThatThrownBy(() -> c.find(expecting("cfg", "200"))).isInstanceOf(ApiErrors.Mismatch.class)
        .hasMessageContaining("dictionaryKey=100").hasMessageContaining("dictionaryKey=200");
    file("200", ""); // a copy still under way: it cannot be read, the old dictionary stays in use
    assertThatThrownBy(() -> c.find(expecting("cfg", "200"))).isInstanceOf(ApiErrors.Loading.class);
    assertThat(c.find(expecting("cfg", "100")).info().dictionaryKey()).isEqualTo("100");
    file("200", "200");
    assertThatThrownBy(() -> c.find(expecting("other", "200"))).as("no dictionary helps another config")
        .isInstanceOf(ApiErrors.Mismatch.class);
    await().until(() -> {
      try {
        return c.find(expecting("cfg", "200")).info().dictionaryKey().equals("200");
      } catch (ApiErrors.Loading e) {
        return false;
      }
    });
    assertThat(c.info().dictionaryKey()).isEqualTo("200");
  }

  @Test
  void aKeyNeverNamesAFileElsewhere() throws Exception {
    Path sub = Files.createDirectory(dir.resolve("dictionary-1"));
    Files.writeString(sub.resolve("x.bin"), "1/x");
    DictionaryFolderFinder f = new DictionaryFolderFinder(dir, file("5", "5"), DictionaryFolderFinderTest::read);
    for (String key : new String[] {"1/x", "../5", "", "5.bin\u0000"}) assertThat(f.load(key)).as(key).isFalse();
    assertThat(f.load("5")).isTrue();
  }
}
