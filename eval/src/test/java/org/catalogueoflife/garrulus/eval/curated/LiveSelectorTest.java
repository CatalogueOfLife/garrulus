package org.catalogueoflife.garrulus.eval.curated;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.LiveSource;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Evidence;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.JudgeVerdict;
import org.catalogueoflife.garrulus.finder.api.Mention;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.api.Style;
import org.catalogueoflife.garrulus.finder.api.StyleSpan;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.doc.FlatText;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

class LiveSelectorTest {
  private static final String LONG = " The species was collected in the mountains during three seasons, and its morphology, ecology"
      + " and distribution are described in detail, with notes on the habitat, the host plants and the seasonal activity of"
      + " the adults; a key to the species of the region is given and the type material is listed with its depository.";

  /** A work as GET /api/works/{id} answers it. */
  static JsonNode work(long id, String lang, long source, String abs, String licence, String textLevel, String doi) {
    ObjectNode w = FinderJson.mapper().createObjectNode();
    w.put("id", id);
    w.put("doi", doi);
    w.put("title", "Notes on Aus bus " + id);
    w.put("language", lang);
    w.put("licence", licence);
    w.put("textLevel", textLevel);
    if (abs != null) w.put("abstract", abs);
    w.putObject("source").put("id", source).put("title", "Journal " + source);
    var names = w.putArray("names");
    names.addObject().put("name", "Aus bus").put("mainSubject", true);
    names.addObject().put("name", "Cus dus").put("mainSubject", false);
    return w;
  }

  static final class Fake implements LiveSource {
    final Map<Long, JsonNode> works = new HashMap<>();
    final Map<String, String> jats = new HashMap<>();
    final List<String> jatsAsked = new ArrayList<>();

    void add(JsonNode w) {
      works.put(w.path("id").asLong(), w);
    }

    @Override public long maxId() {
      return works.keySet().stream().mapToLong(Long::longValue).max().orElse(0);
    }

    @Override public List<Long> ids(String language) {
      if (language.equals("en")) return null; // more works than the list endpoint can page
      return works.values().stream().filter(w -> language.equals(w.path("language").asString(""))).map(w -> w.path("id").asLong())
          .sorted().toList();
    }

    @Override public JsonNode work(long id) {
      return works.get(id);
    }

    @Override public String jats(String doi) {
      jatsAsked.add(doi);
      return jats.get(doi);
    }
  }

  @Test
  void theDocumentKeepsTheItalicsOfTheJatsAbstract() {
    JsonNode w = work(7, "en", 3, "We studied Aus bus in Peru.", "cc-by", "ABSTRACT_ONLY", "10.1/x");
    Document d = LiveSelector.document(w, "<jats:p>We studied <jats:italic>Aus bus</jats:italic> in Peru.</jats:p>");
    assertThat(d.id()).isEqualTo("garrulus:7");
    assertThat(d.language()).isEqualTo("en");
    assertThat(d.blocks()).extracting(Block::type).containsExactly(BlockType.TITLE, BlockType.ABSTRACT);
    Block abs = d.blocks().get(1);
    assertThat(abs.text()).isEqualTo("We studied Aus bus in Peru.");
    assertThat(abs.styles()).containsExactly(new StyleSpan(11, 18, Style.ITALIC));
  }

  @Test
  void withoutJatsThePlainAbstractIsTheDocument() {
    JsonNode w = work(7, "es", 3, "Estudiamos Aus bus en Perú.", "cc-by", "ABSTRACT_ONLY", "10.1/x");
    Document d = LiveSelector.document(w, null);
    assertThat(d.blocks()).extracting(Block::text).containsExactly("Notes on Aus bus 7", "Estudiamos Aus bus en Perú.");
    assertThat(d.blocks().get(1).styles()).isEmpty();
    assertThat(LiveSelector.document(work(8, "es", 3, null, "cc-by", "ABSTRACT_ONLY", "10.1/y"), null)).as("no abstract").isNull();
  }

  @Test
  void aPickRecordsTheLicenceAndWhetherItsTextMayBeStored() {
    Fake f = new Fake();
    f.jats.put("10.1/x", "<jats:p>We studied <jats:italic>Aus bus</jats:italic>." + LONG + "</jats:p>");
    LiveSelector s = new LiveSelector(f, "https://garrulus.app", Set.of());
    CuratedSelector.Pick open = s.pick(work(7, "en", 3, "We studied Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/x"));
    assertThat(open.docId()).isEqualTo("garrulus:7");
    assertThat(open.stratum()).isEqualTo(LiveSelector.LIVE_EN);
    assertThat(open.license()).isEqualTo("CC-BY");
    assertThat(open.textRetained()).isTrue();
    assertThat(open.doi()).isEqualTo("10.1/x");
    assertThat(open.source()).isEqualTo("https://garrulus.app/api/works/7");
    assertThat(open.textSha256()).isEqualTo(GoldDocument.textHash(open.document()));
    assertThat(open.document().blocks().get(1).styles()).isNotEmpty();
    CuratedSelector.Pick closed = s.pick(work(9, "fr", 4, "Nous avons étudié Aus bus." + LONG, "cc-by-nc", "FULLTEXT", "10.1/z"));
    assertThat(closed.stratum()).isEqualTo(LiveSelector.LIVE_NON_EN);
    assertThat(closed.license()).as("as the OpenAlex picks label it").isEqualTo("cc-by-nc");
    assertThat(closed.textRetained()).isFalse();
  }

  @Test
  void aSampleTakesOneWorkPerJournalWithAUsableAbstract() {
    Fake f = new Fake();
    f.add(work(1, "es", 10, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/1"));
    f.add(work(2, "es", 10, "Aus bus otra vez." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/2")); // same journal as 1
    f.add(work(3, "es", 11, "Corto.", "cc-by", "ABSTRACT_ONLY", "10.1/3")); // too short
    f.add(work(4, "es", 12, "Aus bus." + LONG, "cc-by", "NO_TEXT", "10.1/4")); // no text
    f.add(work(5, "es", 13, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/5")); // excluded DOI
    f.add(work(6, "es", 14, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/6"));
    f.add(work(7, "pt", 15, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/7")); // other language
    LiveSelector s = new LiveSelector(f, "https://garrulus.app", Set.of("10.1/5"));
    List<CuratedSelector.Pick> picks = s.sample("es", 2, 42);
    assertThat(picks).extracting(CuratedSelector.Pick::docId).containsExactlyInAnyOrder("garrulus:6", "garrulus:" + (picks.stream()
        .anyMatch(p -> p.docId().equals("garrulus:1")) ? 1 : 2));
    assertThat(f.jatsAsked).as("Crossref is asked only for accepted works").hasSize(2);
    assertThat(new LiveSelector(f, "https://garrulus.app", Set.of("10.1/5")).sample("es", 2, 42))
        .as("the same seed gives the same sample").extracting(CuratedSelector.Pick::docId)
        .containsExactlyElementsOf(picks.stream().map(CuratedSelector.Pick::docId).toList());
    assertThat(new LiveSelector(f, "https://garrulus.app", Set.of("10.1/5")).sample("es", 5, 42))
        .as("short, text-less and excluded works never, a journal twice once the language runs out")
        .extracting(CuratedSelector.Pick::docId).containsExactlyInAnyOrder("garrulus:1", "garrulus:2", "garrulus:6");
  }

  @Test
  void englishIsSampledByRandomWorkIdsAndJournalsAreNotReused() {
    Fake f = new Fake();
    for (long i = 1; i <= 40; i++) {
      if (i % 4 == 0) continue; // ids without a work
      f.add(work(i, i % 5 == 0 ? "de" : "en", 100 + i % 8, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/" + i));
    }
    LiveSelector s = new LiveSelector(f, "https://garrulus.app", Set.of());
    List<CuratedSelector.Pick> de = s.sample("de", 2, 1);
    List<CuratedSelector.Pick> en = s.sample("en", 4, 1);
    assertThat(de).hasSize(2);
    // ids divisible by 4 have no work, so journals 100 and 104 are empty: 6 journals, 2 taken by de
    assertThat(en).hasSize(4).allMatch(p -> p.language().equals("en"));
    Set<Long> journals = new java.util.HashSet<>();
    for (var p : de) journals.add(f.work(Long.parseLong(p.docId().substring(9))).path("source").path("id").asLong());
    for (var p : en) {
      assertThat(journals.add(f.work(Long.parseLong(p.docId().substring(9))).path("source").path("id").asLong()))
          .as("journal of %s used once", p.docId()).isTrue();
    }
  }

  @Test
  void aLanguageWithFewJournalsTakesSeveralWorksPerJournalAsEvenlyAsItCan() {
    Fake f = new Fake();
    for (long i = 1; i <= 6; i++) f.add(work(i, "zh", 50, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/" + i));
    f.add(work(7, "zh", 51, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/7"));
    f.add(work(8, "zh", 52, "Aus bus." + LONG, "cc-by", "ABSTRACT_ONLY", "10.1/8"));
    List<CuratedSelector.Pick> picks = new LiveSelector(f, "https://garrulus.app", Set.of()).sample("zh", 5, 3);
    assertThat(picks).hasSize(5);
    assertThat(picks.subList(0, 3)).as("one per journal first").extracting(CuratedSelector.Pick::docId)
        .contains("garrulus:7", "garrulus:8");
    assertThat(picks).extracting(CuratedSelector.Pick::docId).doesNotHaveDuplicates();
  }

  @Test
  void theMainSubjectsAreThoseOfTheProductionIndex() {
    assertThat(LiveSelector.mainSubjects(work(7, "en", 3, "x", "cc-by", "ABSTRACT_ONLY", "10.1/x"))).containsExactly("Aus bus");
  }

  private static Mention m(String id, int s, int e, double score, boolean accepted) {
    return new Mention(id, "b1", s, e, "x", "x", NameKind.UNINOMIAL, null, null, null, score,
        new Evidence(Set.of(Generator.DICTIONARY), null, new JudgeVerdict("t", score, accepted, null)), null, null, Map.of());
  }

  private static FinderResult result(List<Mention> accepted, List<Mention> rejected) {
    return new FinderResult(new FinderInfo("t", "1", "h", null), accepted, List.of(), List.of(), rejected, Map.of());
  }

  @Test
  void uncertaintyCountsGraySpansAndSpansTheJudgesDisagreeOn() {
    FinderResult a = result(List.of(m("1", 0, 3, 0.9, true), m("2", 5, 8, 0.6, true)),
        List.of(m("3", 10, 13, 0.3, false), m("4", 15, 18, 0.05, false)));
    FinderResult b = result(List.of(m("1", 0, 3, 0.95, true), m("4", 15, 18, 0.9, true)),
        List.of(m("2", 5, 8, 0.1, false), m("3", 10, 13, 0.02, false)));
    // gray: 5-8 (a), 10-13 (a); disagreement: 5-8 and 15-18
    assertThat(LiveSelector.uncertainty(List.of(a, b), 0.15, 0.85)).isEqualTo(3);
    assertThat(LiveSelector.uncertainty(List.of(a), 0.15, 0.85)).isEqualTo(2);
  }

  @Test
  void theMostUncertainPoolDocumentsAreChosen() {
    Document d = new Document("x", "en", List.of(), Map.of());
    List<CuratedSelector.Pick> pool = new ArrayList<>();
    for (String id : List.of("a", "b", "c", "d")) {
      pool.add(new CuratedSelector.Pick(id, "LIVE_EN", "", "en", "CC-BY", true, "", "", "", d));
    }
    assertThat(LiveSelector.mostUncertain(pool, Map.of("a", 1, "b", 5, "c", 5, "d", 0), 2))
        .extracting(CuratedSelector.Pick::docId).containsExactly("b", "c");
  }

  @Test
  void flatTextOfTheRebuiltDocumentIsTheRefetchedText() {
    Fake f = new Fake();
    JsonNode w = work(7, "en", 3, "We studied Aus bus." + LONG, "cc-by-nc", "ABSTRACT_ONLY", "10.1/x");
    f.add(w);
    f.jats.put("10.1/x", "<jats:p>We studied <jats:italic>Aus bus</jats:italic>." + LONG + "</jats:p>");
    CuratedSelector.Pick p = new LiveSelector(f, "https://garrulus.app", Set.of()).pick(w);
    GoldDocument stored = new GoldDocument(p.docId(), "curated", "dev", p.license(), true, p.textSha256(), p.document(),
        List.of(), List.of(), List.of(), Set.of()).withoutText();
    assertThat(new org.catalogueoflife.garrulus.eval.corpus.LiveAbstractRefetcher(f).refetch(stored))
        .isEqualTo(FlatText.of(p.document()).text());
  }
}
