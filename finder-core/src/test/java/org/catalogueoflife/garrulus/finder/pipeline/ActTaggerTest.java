package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.ActPatterns;

import org.catalogueoflife.garrulus.finder.api.ActType;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.catalogueoflife.garrulus.finder.api.NameKind;
import org.catalogueoflife.garrulus.finder.api.ActPatterns.ActMatch;
import org.gbif.nameparser.api.Rank;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class ActTaggerTest {
  private static Block block(String id, BlockType t, String text) {
    return new Block(id, t, 0, text, List.of(), List.of());
  }

  private static Document doc(Block... bs) {
    return new Document("d", "en", List.of(bs), Map.of());
  }

  /** Candidate for the first occurrence of name at or after from in the block text. */
  private static ParsedCandidate pc(Block b, String name, NameKind kind, Rank rank) {
    int s = b.text().indexOf(name);
    return new ParsedCandidate(new MergedCandidate(b.id(), s, s + name.length(), name, name, Set.of(Generator.GNFINDER),
        Map.of(), null, null), name, kind, rank, null);
  }

  private final ActTagger tagger = new ActTagger();

  @Test
  void spNovAttachesToSpeciesNotFamilyChain() {
    Block b = block("b1", BlockType.PARAGRAPH,
        "A new beetle Carabus (Coleoptera: Carabidae), Carabus nigrus sp. nov., is described");
    ParsedCandidate carabus = pc(b, "Carabus", NameKind.UNINOMIAL, Rank.GENUS);
    ParsedCandidate coleoptera = pc(b, "Coleoptera", NameKind.UNINOMIAL, Rank.ORDER);
    ParsedCandidate carabidae = pc(b, "Carabidae", NameKind.UNINOMIAL, Rank.FAMILY);
    ParsedCandidate nigrus = pc(b, "Carabus nigrus", NameKind.BINOMIAL, Rank.SPECIES);
    Map<ParsedCandidate, ActMatch> r = tagger.tag(List.of(carabus, coleoptera, carabidae, nigrus), doc(b));
    assertThat(r).containsOnlyKeys(nigrus);
    assertThat(r.get(nigrus).type()).isEqualTo(ActType.SP_NOV);
  }

  @Test
  void noActsInReferences() {
    // dev: a cited title "Ophelia celtica (Annélide Polychète), nouvelle espèce ..." is no act of this paper
    Block ref = block("r1", BlockType.REFERENCE,
        "Amoureux L (1981) Ophelia celtica (Annélide Polychète), nouvelle espèce. Heterocypris exodonta sp. nov. (Ostracoda)");
    Block p = block("p1", BlockType.PARAGRAPH, "Carabus nigrus sp. nov. is new.");
    ParsedCandidate celtica = pc(ref, "Ophelia celtica", NameKind.BINOMIAL, Rank.SPECIES);
    ParsedCandidate exodonta = pc(ref, "Heterocypris exodonta", NameKind.BINOMIAL, Rank.SPECIES);
    ParsedCandidate nigrus = pc(p, "Carabus nigrus", NameKind.BINOMIAL, Rank.SPECIES);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(celtica, exodonta, nigrus), doc(ref, p));
    assertThat(r.acts()).containsOnlyKeys(nigrus);
    assertThat(r.actsUnattached()).as("reference markers are skipped, not unattached").isZero();
  }

  @Test
  void combNovOnBinomial() {
    Block b = block("b1", BlockType.PARAGRAPH, "Bar baz (Smith, 1900) comb. nov. is moved");
    ParsedCandidate p = pc(b, "Bar baz", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(p), doc(b)).get(p).type()).isEqualTo(ActType.COMB_NOV);
  }

  @Test
  void spanishNuevaEspecie() {
    Block b = block("b1", BlockType.PARAGRAPH, "Describimos Bar baz, nueva especie de Chile");
    ParsedCandidate p = pc(b, "Bar baz", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(p), doc(b)).get(p).type()).isEqualTo(ActType.SP_NOV);
  }

  @Test
  void genNovNeedsGenusRank() {
    Block b = block("b1", BlockType.PARAGRAPH, "Carabidae Foogenus gen. nov. is erected");
    ParsedCandidate fam = pc(b, "Carabidae", NameKind.UNINOMIAL, Rank.FAMILY);
    ParsedCandidate gen = pc(b, "Foogenus", NameKind.UNINOMIAL, Rank.GENUS);
    assertThat(tagger.tag(List.of(fam, gen), doc(b))).containsOnlyKeys(gen);
    Block b2 = block("b2", BlockType.PARAGRAPH, "Carabidae gen. nov.");
    ParsedCandidate fam2 = pc(b2, "Carabidae", NameKind.UNINOMIAL, Rank.FAMILY);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(fam2), doc(b2));
    assertThat(r.acts()).isEmpty();
    assertThat(r.actsUnattached()).isEqualTo(1);
  }

  @Test
  void aLongRunOfCapitalsBeforeANewGenusIsReadAtOnce() {
    // each block took 1.5 s while the pattern tried every split of the run into eight words
    Block[] bs = new Block[10];
    List<ParsedCandidate> names = new ArrayList<>();
    for (int i = 0; i < bs.length; i++) {
      bs[i] = block("b" + i, BlockType.PARAGRAPH, "Foogenus alba VARGASGONZALEZMARTINEZRODRIGUEZSI was gen. nov.");
      names.add(pc(bs[i], "Foogenus alba", NameKind.BINOMIAL, Rank.SPECIES));
    }
    assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertThat(tagger.tag(names, doc(bs))).isEmpty());
  }

  @Test
  void lectotypeDesignation() {
    Block b = block("b1", BlockType.PARAGRAPH, "Bar baz Smith, 1900: lectotype designated here (ZMUC 1)");
    ParsedCandidate p = pc(b, "Bar baz", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(p), doc(b)).get(p).type()).isEqualTo(ActType.TYPE_DESIGNATION);
  }

  @Test
  void markerTooFarIsUnattached() {
    Block b = block("b1", BlockType.PARAGRAPH, "Bar baz was found in a remote valley of the high Andes long ago, sp. nov.");
    ParsedCandidate p = pc(b, "Bar baz", NameKind.BINOMIAL, Rank.SPECIES);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(p), doc(b));
    assertThat(r.acts()).isEmpty();
    assertThat(r.actsUnattached()).isEqualTo(1);
    assertThat(new ActTagger(100).tag(List.of(p), doc(b))).containsOnlyKeys(p);
  }

  @Test
  void headingMarkerAttachesToPrecedingHeading() {
    Block h1 = block("h1", BlockType.HEADING, "Foo bar Smith, 2020");
    Block h2 = block("h2", BlockType.HEADING, "sp. nov.");
    ParsedCandidate p = pc(h1, "Foo bar", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(p), doc(h1, h2)).get(p).type()).isEqualTo(ActType.SP_NOV);
    // not a whole marker: no cross block attachment
    Block h3 = block("h3", BlockType.HEADING, "Description of sp. nov.");
    assertThat(tagger.tag(List.of(p), doc(h1, h3))).isEmpty();
  }

  @Test
  void wholeHeadingCompoundMarkerAttachesToPrecedingHeading() {
    Block h1 = block("h1", BlockType.HEADING, "Foo bar Smith, 2020");
    Block h2 = block("h2", BlockType.HEADING, "gen. et sp. nov.");
    ParsedCandidate p = pc(h1, "Foo bar", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(p), doc(h1, h2)).get(p).type()).isEqualTo(ActType.SP_NOV);
  }

  @Test
  void nearestFittingNameTakenMeansUnattachedNoFallback() {
    Block b = block("b1", BlockType.PARAGRAPH, "Aus bus Smith, 1900 and Cus dus comb. nov., stat. nov.");
    ParsedCandidate aus = pc(b, "Aus bus", NameKind.BINOMIAL, Rank.SPECIES);
    ParsedCandidate cus = pc(b, "Cus dus", NameKind.BINOMIAL, Rank.SPECIES);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(aus, cus), doc(b));
    assertThat(r.acts()).containsOnlyKeys(cus);
    assertThat(r.acts().get(cus).type()).isEqualTo(ActType.COMB_NOV);
    assertThat(r.actsUnattached()).isEqualTo(1);
  }

  @Test
  void compoundInRunningTextTagsLikeClassify() {
    Block b = block("b1", BlockType.PARAGRAPH, "Aus bus comb. et stat. nov. is proposed");
    ParsedCandidate p = pc(b, "Aus bus", NameKind.BINOMIAL, Rank.SPECIES);
    ActMatch m = tagger.tag(List.of(p), doc(b)).get(p);
    assertThat(m.type()).isEqualTo(ActType.COMB_NOV);
    assertThat(m.type()).isEqualTo(ActPatterns.classify("comb. et stat. nov.").orElseThrow());
  }

  @Test
  void distanceFortyAttachesFortyOneDoesNot() {
    // the gap holds one supplementary code point (2 chars) so that code points and chars differ
    String gap40 = " ".repeat(38) + "\ud83d\udc1b" + " ";
    Block b40 = block("b1", BlockType.PARAGRAPH, "Aus bus" + gap40 + "sp. nov.");
    ParsedCandidate p40 = pc(b40, "Aus bus", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(p40), doc(b40))).containsOnlyKeys(p40);
    Block b41 = block("b2", BlockType.PARAGRAPH, "Aus bus" + gap40 + " sp. nov.");
    ParsedCandidate p41 = pc(b41, "Aus bus", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(p41), doc(b41))).isEmpty();
  }

  @Test
  void sspAndVarNovNeedTrinomialFamNovNeedsFamilyGroup() {
    Block b = block("b1", BlockType.PARAGRAPH, "Aus bus cus subsp. nov. and Dus eus var. nov.");
    ParsedCandidate tri = pc(b, "Aus bus cus", NameKind.TRINOMIAL, Rank.SUBSPECIES);
    ParsedCandidate bin = pc(b, "Dus eus", NameKind.BINOMIAL, Rank.SPECIES);
    assertThat(tagger.tag(List.of(tri, bin), doc(b))).containsOnlyKeys(tri);

    Block f = block("b2", BlockType.PARAGRAPH, "Carabidae fam. nov. and Foogenus fam. nov.");
    ParsedCandidate fam = pc(f, "Carabidae", NameKind.UNINOMIAL, Rank.FAMILY);
    ParsedCandidate gen = pc(f, "Foogenus", NameKind.UNINOMIAL, Rank.GENUS);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(fam, gen), doc(f));
    assertThat(r.acts()).containsOnlyKeys(fam);
    assertThat(r.actsUnattached()).isEqualTo(1);
  }

  @Test
  void aNewGenusMarkerAfterASpeciesGoesToItsGenusWordANameOfItsOwn() {
    // garrulus:4458: the work that first describes a genus must be found by the genus (GUIDELINES section 4)
    for (String text : new String[] {"The bradoriid Huoella longispina n. gen. n. sp. is described",
        "The bradoriid Huoella longispina gen. et sp. nov. is described"}) {
      Block b = block("b1", BlockType.PARAGRAPH, text);
      ParsedCandidate sp = pc(b, "Huoella longispina", NameKind.BINOMIAL, Rank.SPECIES);
      ActTagger.Result r = tagger.tagWithDiagnostics(List.of(sp), doc(b));
      assertThat(r.genera()).as(text).hasSize(1);
      ParsedCandidate genus = r.genera().keySet().iterator().next();
      assertThat(r.genera().get(genus)).isEqualTo(sp);
      assertThat(genus.c().start()).isEqualTo(sp.c().start());
      assertThat(genus.c().end()).isEqualTo(sp.c().start() + "Huoella".length());
      assertThat(genus.c().verbatim()).isEqualTo("Huoella");
      assertThat(genus.c().name()).isEqualTo("Huoella");
      assertThat(genus.kind()).isEqualTo(NameKind.UNINOMIAL);
      assertThat(genus.rank()).isEqualTo(Rank.GENUS);
      assertThat(genus.c().generators()).isEqualTo(sp.c().generators());
      assertThat(r.acts().get(genus).type()).isEqualTo(ActType.GEN_NOV);
      assertThat(r.acts().get(sp).type()).isEqualTo(ActType.SP_NOV);
      assertThat(r.actsUnattached()).isZero();
    }
  }

  @Test
  void aNewGenusMarkerGoesToTheGenusWordOnlyRightAfterTheSpeciesAndItsAuthorship() {
    // zookeys.1283.169111: an authorship may stand between the species and the marker
    Block auth = block("b1", BlockType.PARAGRAPH, "Chelitrapezura dennisi (Bowman, 1985), gen. nov. et comb. nov. is");
    ParsedCandidate dennisi = new ParsedCandidate(new MergedCandidate("b1", 0, 22, "Chelitrapezura dennisi", "Chelitrapezura dennisi",
        Set.of(Generator.GNFINDER), Map.of(), "(Bowman, 1985)", null), "Chelitrapezura dennisi", NameKind.BINOMIAL, Rank.SPECIES, null);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(dennisi), doc(auth));
    assertThat(r.genera()).hasSize(1).containsValue(dennisi);
    assertThat(r.acts().get(dennisi).type()).isEqualTo(ActType.COMB_NOV);

    // zookeys.1285.182943 (curated): a bare author the attacher did not take is an authorship too
    Block bare = block("b3", BlockType.PARAGRAPH, "Tree of Azaptilia azapensis Vargas, gen. nov. et sp. nov. (bold)");
    ParsedCandidate azapensis = pc(bare, "Azaptilia azapensis", NameKind.BINOMIAL, Rank.SPECIES);
    ActTagger.Result rb = tagger.tagWithDiagnostics(List.of(azapensis), doc(bare));
    assertThat(rb.genera()).hasSize(1).containsValue(azapensis);

    // phytokeys.242.117481: prose between the name and "new genus" is no introduction of its genus
    Block prose = block("b2", BlockType.PARAGRAPH, "Consequently, Stranvaesia bodinieri was proposed as a new genus, and");
    ParsedCandidate bodinieri = pc(prose, "Stranvaesia bodinieri", NameKind.BINOMIAL, Rank.SPECIES);
    ActTagger.Result rp = tagger.tagWithDiagnostics(List.of(bodinieri), doc(prose));
    assertThat(rp.genera()).isEmpty();
    assertThat(rp.acts()).isEmpty();
    assertThat(rp.actsUnattached()).isEqualTo(1);
  }

  @Test
  void aNewGenusMarkerHeadingAfterASpeciesHeadingGoesToItsGenusWord() {
    Block h1 = block("h1", BlockType.HEADING, "Huoella longispina Smith");
    Block h2 = block("h2", BlockType.HEADING, "gen. et sp. nov.");
    ParsedCandidate sp = pc(h1, "Huoella longispina", NameKind.BINOMIAL, Rank.SPECIES);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(sp), doc(h1, h2));
    assertThat(r.genera()).hasSize(1).containsValue(sp);
    ParsedCandidate genus = r.genera().keySet().iterator().next();
    assertThat(genus.c().verbatim()).isEqualTo("Huoella");
    assertThat(r.acts().get(genus).type()).isEqualTo(ActType.GEN_NOV);
    assertThat(r.acts().get(sp).type()).isEqualTo(ActType.SP_NOV);
  }

  @Test
  void aNewGenusMarkerTakesALoneGenusWhenItIsNearestAndNeverAnAbbreviatedOne() {
    Block lone = block("b1", BlockType.PARAGRAPH, "Type species Huoella longispina. Huoella gen. nov. differs");
    ParsedCandidate sp = pc(lone, "Huoella longispina", NameKind.BINOMIAL, Rank.SPECIES);
    ParsedCandidate genus = new ParsedCandidate(new MergedCandidate("b1", 33, 40, "Huoella", "Huoella", Set.of(Generator.GNFINDER),
        Map.of(), null, null), "Huoella", NameKind.UNINOMIAL, Rank.GENUS, null);
    ActTagger.Result r = tagger.tagWithDiagnostics(List.of(sp, genus), doc(lone));
    assertThat(r.genera()).isEmpty();
    assertThat(r.acts()).containsOnlyKeys(genus);

    Block abbr = block("b2", BlockType.PARAGRAPH, "We describe H. longispina n. gen. n. sp. here");
    ParsedCandidate h = pc(abbr, "H. longispina", NameKind.ABBREVIATED, Rank.SPECIES);
    ActTagger.Result ra = tagger.tagWithDiagnostics(List.of(h), doc(abbr));
    assertThat(ra.genera()).isEmpty();
    assertThat(ra.acts()).containsOnlyKeys(h);
    assertThat(ra.actsUnattached()).isEqualTo(1);
  }
}
