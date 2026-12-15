package org.catalogueoflife.garrulus.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SearchSchemaTest {

  /** SHA-256 of works-index.json. Recompute with {@code shasum -a 256 search/src/main/resources/org/catalogueoflife/garrulus/search/works-index.json}. */
  static final String PINNED_HASH = "890aa5d7c45011736f7944a28c95b4ab4f3f5881f5b447129696403f55f53f45";

  @Test
  void definitionIsPinned() throws Exception {
    byte[] bytes;
    try (InputStream in = SearchSchema.indexDefinition()) {
      bytes = in.readAllBytes();
    }
    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    assertThat(hash)
        .as("the index definition changed: bump SearchSchema.VERSION if web's queries depend on the change "
            + "(two-step deploy: indexer first), else update the hash and queue SEARCH_REBUILD after the deploy")
        .isEqualTo(PINNED_HASH);
    assertThat(SearchSchema.VERSION).isEqualTo(1);
    JsonNode meta = JsonMapper.builder().build().readTree(bytes).path("mappings").path("_meta");
    assertThat(meta.path("schemaVersion").asInt(-1)).isEqualTo(SearchSchema.VERSION);
  }

  @Test
  void names() {
    assertThat(SearchSchema.alias("garrulus-works")).isEqualTo("garrulus-works-v1");
    assertThat(SearchSchema.newIndexName("garrulus-works", Instant.parse("2026-12-14T15:30:00Z")))
        .isEqualTo("garrulus-works-v1-20261214-153000");
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v1-20261214-153000")).isTrue();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v1")).isTrue();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-worksx-1")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "clbprod")).isFalse();
    // one plain name: no list, wildcard, space, upper case or other character Elasticsearch reads as more
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-a,clbprod")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-*")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-a b")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-A")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-a/b")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-a?")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-a:b")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", null)).isFalse();
    // only the names this installation makes: the alias, a physical index of a version, a scale test's scratch index
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v12")).isTrue();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-scale-20261214-153000")).isTrue();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-a")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v1-missing")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v1-20261214")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-scale-1")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v")).isFalse();
    // another installation whose prefix starts with ours (garrulus-works-dev, -v2, -scale) is not ours
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-dev-v1")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-dev-v1-20261214-153000")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-dev-scale-20261214-153000")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v2-v1")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-v2-v1-20261214-153000")).isFalse();
    assertThat(SearchSchema.ours("garrulus-works", "garrulus-works-scale-v1-20261214-153000")).isFalse();
    // and the other installation's own names are its, not ours
    assertThat(SearchSchema.ours("garrulus-works-dev", "garrulus-works-dev-v1-20261214-153000")).isTrue();
    assertThat(SearchSchema.ours("garrulus-works-dev", "garrulus-works-v1-20261214-153000")).isFalse();
    assertThat(SearchSchema.versionOf("garrulus-works", "garrulus-works-v12-20261214-153000")).isEqualTo(12);
    assertThat(SearchSchema.versionOf("garrulus-works", "garrulus-works-v3")).isEqualTo(3);
    assertThat(SearchSchema.versionOf("garrulus-works", "garrulus-works-scale-1")).isEqualTo(-1);
    assertThat(SearchSchema.versionOf("garrulus-works", "clbprod")).isEqualTo(-1);
  }
}
