package org.catalogueoflife.garrulus.indexer.finder;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.doc.AbstractConverter;
import org.catalogueoflife.garrulus.indexer.AbstractPostgresIT;
import org.catalogueoflife.garrulus.indexer.task.ClearTasksAtStartup;
import org.catalogueoflife.garrulus.store.task.TaskPriority;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/** FIND_NAMES with a helper: its names are stored, and when it goes away the same run finds them in process. */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {"garrulus.indexer.workers=4", "garrulus.finder.helper-min-chars=500"})
@Import({ClearTasksAtStartup.class, FindNamesHelperIT.LocalConfig.class})
class FindNamesHelperIT extends AbstractPostgresIT {

  static final FinderInfo INFO = new FinderInfo("stub", "1", "cfg1", null);
  static final WireMockServer HELPER = new WireMockServer(WireMockConfiguration.options().dynamicPort());

  static {
    HELPER.start();
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("garrulus.finder.helpers", () -> HELPER.baseUrl() + "=1");
  }

  /** Both finders read the same in the check text; in a work each finds the name that tells who read it. */
  static FinderResult read(Document doc, String name) {
    for (Block b : doc.blocks()) {
      int at = b.text().indexOf(name);
      if (at >= 0) {
        return new FinderResult(INFO, List.of(new Mention("m1", b.id(), at, at + name.length(), name, name,
            NameKind.UNINOMIAL, null, null, null, 0.9, new Evidence(Set.of(Generator.DICTIONARY), null, null), null,
            null, Map.of())), null, null, null, null);
      }
    }
    return new FinderResult(INFO, null, null, null, null, null);
  }

  @TestConfiguration
  static class LocalConfig {
    @Bean
    NameFinder localFinder() {
      return new NameFinder() {
        @Override
        public FinderInfo info() {
          return INFO;
        }

        @Override
        public FinderResult find(Document doc, FinderOptions opts) {
          return read(doc, "Localus");
        }
      };
    }
  }

  @Autowired TaskQueue queue;
  @Autowired JdbcTemplate jdbc;

  /** Leaves no works or MATCH_NAMES tasks to the classes after this one. */
  @AfterEach
  void clean() {
    jdbc.update("DELETE FROM task");
    jdbc.update("DELETE FROM work");
  }

  private static final String TEXT = "Localus and Helperus are genera. " + "word ".repeat(100);

  /** The name found in a new work with {@link #TEXT}, after one attempt. */
  private String nameFoundIn(String doi) {
    long work = jdbc.queryForObject("INSERT INTO work (doi, title, abstract, origin, state, text_level) VALUES "
        + "(?, 'T', ?, 'LIVE', 'CONTENT_RESOLVED', 'ABSTRACT_ONLY') RETURNING id", Long.class, doi, TEXT);
    long id = queue.enqueue("FIND_NAMES", "{\"workId\":" + work + "}", TaskPriority.LIVE, "names:" + doi);
    await().atMost(20, SECONDS).untilAsserted(() -> assertThat(
        jdbc.queryForMap("SELECT state, attempts FROM task WHERE id = ?", id)).containsEntry("state", "DONE")
        .containsEntry("attempts", 1));
    return jdbc.queryForObject("SELECT verbatim FROM mention WHERE work_id = ?", String.class, work);
  }

  @Test
  void theHelperFindsTheNamesAndTheIndexerDoesWhenItFails() {
    HELPER.stubFor(post("/v1/find").willReturn(json(read(AbstractConverter.fromParts("w", "T", TEXT, null), "Helperus"))));
    HELPER.stubFor(post("/v1/find").withRequestBody(matchingJsonPath("$.document.id", equalTo("helper-check")))
        .willReturn(json(read(FinderHelpers.CHECK, "Localus"))));
    assertThat(nameFoundIn("10.1/helper")).isEqualTo("Helperus");

    HELPER.stubFor(post("/v1/find").willReturn(aResponse().withStatus(500)));
    assertThat(nameFoundIn("10.1/failed")).isEqualTo("Localus");
    assertThat(nameFoundIn("10.1/resting")).isEqualTo("Localus");
    HELPER.verify(3, postRequestedFor(urlEqualTo("/v1/find"))); // the check, the first and the second work
  }

  private static ResponseDefinitionBuilder json(FinderResult r) {
    return okJson(FinderJson.mapper().writeValueAsString(r));
  }
}
