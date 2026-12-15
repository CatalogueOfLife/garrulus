package org.catalogueoflife.garrulus.eval.curated;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

class LabelStudioDraftTest {
  private static final String TEXT = "Scopus and Betula pendula.";

  private static Mention m(String name, int s, int e) {
    return new Mention("m" + s, "b1", s, e, TEXT.substring(s, e), name, NameKind.UNINOMIAL, null, null, null, 0.9,
        new Evidence(Set.of(Generator.DICTIONARY), null, null), null, null, Map.of());
  }

  @Test
  void aDraftIsTheFirstPredictionAndTheNotesGoIntoTheTask(@TempDir Path dir) throws IOException {
    Document doc = new Document("garrulus:5", "en", List.of(new Block("b1", BlockType.TITLE, 0, TEXT, List.of(), List.of())), Map.of());
    CuratedSelector.Pick pick = new CuratedSelector.Pick("garrulus:5", "FALSEHIT_CASE", "dev", "en", "CC-BY", true, "10.1/x",
        "https://garrulus.app/api/works/5", "sha", doc);
    Mention scopus = m("Scopus", 0, 6);
    Mention betula = m("Betula pendula", 11, 25);
    Path tasks = dir.resolve("tasks.json");
    LabelStudioExporter.write(List.of(pick),
        Map.of("garrulus:5", new LabelStudioExporter.Draft(List.of(new PreTagger.PreTag(betula, 1.0)), List.of(),
            new PreTagger.Extras(List.of(), List.of(), Set.of("Betula pendula")))),
        Map.of("garrulus:5", "expected wrong: Scopus"),
        Map.of("garrulus:5", List.of(new PreTagger.PreTag(scopus, 0.8), new PreTagger.PreTag(betula, 1.0))), Map.of(),
        Map.of("garrulus:5", new PreTagger.Extras(List.of(), List.of(), Set.of("Scopus", "Betula pendula"))), tasks);

    JsonNode task = FinderJson.mapper().readTree(Files.readString(tasks)).get(0);
    assertThat(task.path("data").path("reviewNotes").asString()).isEqualTo("expected wrong: Scopus");
    assertThat(task.path("data").path("docId").asString()).isEqualTo("garrulus:5");
    JsonNode predictions = task.path("predictions");
    assertThat(predictions).hasSize(2);
    assertThat(predictions.get(0).path("model_version").asString()).isEqualTo("draft");
    assertThat(predictions.get(1).path("model_version").asString()).isEqualTo("pretag");
    List<String> draftNames = new java.util.ArrayList<>();
    for (JsonNode r : predictions.get(0).path("result")) {
      if ("label".equals(r.path("from_name").asString())) draftNames.add(r.path("value").path("text").asString());
    }
    assertThat(draftNames).containsExactly("Betula pendula");
    long pretagNames = 0;
    for (JsonNode r : predictions.get(1).path("result")) {
      if ("label".equals(r.path("from_name").asString())) pretagNames++;
    }
    assertThat(pretagNames).isEqualTo(2);
    long draftMain = 0;
    for (JsonNode r : predictions.get(0).path("result")) {
      if ("main_subject".equals(r.path("from_name").asString())) draftMain++;
    }
    assertThat(draftMain).isEqualTo(1);
  }
}
