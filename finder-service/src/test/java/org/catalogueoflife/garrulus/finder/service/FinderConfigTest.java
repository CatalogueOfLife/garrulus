package org.catalogueoflife.garrulus.finder.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryIO;
import org.catalogueoflife.garrulus.finder.remote.RemoteNameFinder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.DataOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

/** Startup behaviour of the real application. Command-line args win over any FINDER_DICTIONARY in the environment. */
class FinderConfigTest {

  private static ConfigurableApplicationContext run(String... args) {
    String[] all = new String[args.length + 2];
    all[0] = "--server.port=0";
    all[1] = "--spring.main.banner-mode=off";
    System.arraycopy(args, 0, all, 2, args.length);
    return new SpringApplicationBuilder(FinderServiceApplication.class).web(WebApplicationType.SERVLET).run(all);
  }

  private static Throwable root(Throwable t) {
    while (t.getCause() != null) t = t.getCause();
    return t;
  }

  @Test
  void aMissingDictionaryFailsStartup() {
    assertThatThrownBy(() -> run("--finder.dictionary="))
        .satisfies(e -> assertThat(root(e)).hasMessage("FINDER_DICTIONARY must point to a dictionary built by `eval build-dictionary`"));
  }

  @Test
  void aDictionaryFileThatDoesNotExistFailsStartup(@TempDir Path dir) {
    assertThatThrownBy(() -> run("--finder.dictionary=" + dir.resolve("nope.bin")))
        .satisfies(e -> assertThat(root(e)).hasMessageContaining("nope.bin"));
  }

  @Test
  void anOldFormatDictionaryFailsStartupWithTheDictionaryMessage(@TempDir Path dir) throws Exception {
    Path old = dir.resolve("old.bin");
    try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(old))) {
      out.writeInt(0x434F4C44);
      out.writeInt(1);
    }
    assertThatThrownBy(() -> run("--finder.dictionary=" + old))
        .satisfies(e -> assertThat(root(e)).hasMessageContaining("format version 1").hasMessageContaining("build-dictionary"));
  }

  private static void write(Path file, String key) throws Exception {
    String tsv = "col:ID\tcol:rank\tcol:uninomial\tcol:genericName\tcol:specificEpithet\tcol:infraspecificEpithet\n"
        + "1\tgenus\tCarabus\t\t\t\n2\tspecies\t\tCarabus\tnigrus\t\n";
    ColDictionaryIO.write(ColDictionaryBuilder.fromNameUsageTsv(new java.io.StringReader(tsv), key,
        org.catalogueoflife.garrulus.finder.dict.CommonWords.of(java.util.Set.of())), file);
  }

  @Test
  void aValidDictionaryStartsTheService(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("d.bin");
    write(file, "test-key");
    try (ConfigurableApplicationContext ctx = run("--finder.dictionary=" + file)) {
      assertThat(ctx.getBean(org.catalogueoflife.garrulus.finder.api.NameFinder.class).info().dictionaryKey()).isEqualTo("test-key");
    }
  }

  @Test
  void aFolderStartsOnItsNewestDictionaryAndAnEmptyOneFails(@TempDir Path dir) throws Exception {
    assertThatThrownBy(() -> run("--finder.dictionary=", "--finder.dictionary-dir=" + dir))
        .satisfies(e -> assertThat(root(e)).hasMessageContaining(dir.toString()).hasMessageContaining("FINDER_DICTIONARY"));
    write(dir.resolve("dictionary-99.bin"), "99");
    write(dir.resolve("dictionary-100.bin"), "100");
    try (ConfigurableApplicationContext ctx = run("--finder.dictionary=", "--finder.dictionary-dir=" + dir)) {
      assertThat(ctx.getBean(NameFinder.class).info().dictionaryKey()).isEqualTo("100");
    }
  }

  @Test
  void onlyAServiceWithATokenListensToOtherHosts(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("d.bin");
    write(file, "1");
    for (String address : new String[] {"0.0.0.0", ""}) {
      assertThatThrownBy(() -> run("--finder.dictionary=" + file, "--finder.token=", "--server.address=" + address))
          .satisfies(e -> assertThat(root(e)).hasMessageContaining("FINDER_SERVICE_TOKEN"));
    }
    try (ConfigurableApplicationContext ctx = run("--finder.dictionary=" + file, "--finder.token=s3cret", "--server.address=0.0.0.0")) {
      URI base = URI.create("http://127.0.0.1:" + ctx.getEnvironment().getProperty("local.server.port"));
      HttpClient http = HttpClient.newHttpClient();
      assertThat(new RemoteNameFinder(base, http, "s3cret").info().dictionaryKey()).isEqualTo("1");
      for (String token : new String[] {null, "s3cre", "s3cret2"}) {
        assertThatThrownBy(() -> new RemoteNameFinder(base, http, token).info()).hasMessageContaining("HTTP 401");
      }
      for (String path : new String[] {"/actuator/health", "/v1/openapi.yaml", "/actuator/..;/v1/info"}) {
        assertThat(http.send(HttpRequest.newBuilder(URI.create(base + path)).build(), HttpResponse.BodyHandlers.discarding())
            .statusCode()).as(path).isIn(400, 401);
      }
    }
  }
}
