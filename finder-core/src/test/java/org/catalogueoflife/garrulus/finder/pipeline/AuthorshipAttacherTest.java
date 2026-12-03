package org.catalogueoflife.garrulus.finder.pipeline;

import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Generator;
import org.gbif.nameparser.rust.NameParserRust;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorshipAttacherTest {
  private static final AuthorshipAttacher ATT = new AuthorshipAttacher(new NameParserRust());

  /** A merged candidate for the first occurrence of name in text. */
  private static MergedCandidate cand(String text, String name) {
    int s = CodePoints.toCodePoint(text, text.indexOf(name));
    int e = s + CodePoints.length(name);
    return new MergedCandidate("b1", s, e, name, name, Set.of(Generator.GNFINDER), Map.of(), null, null);
  }

  private static Block block(String text) {
    return new Block("b1", BlockType.PARAGRAPH, 0, text, null, null);
  }

  private static MergedCandidate attach(String text, String name) {
    return ATT.attach(cand(text, name), block(text));
  }

  @Test
  void authorshipWithParentheses() {
    var r = attach("We found Panthera leo (Linnaeus, 1758) in the park.", "Panthera leo");
    assertThat(r.authorship()).isEqualTo("(Linnaeus, 1758)");
    assertThat(r.end()).isEqualTo(cand("We found Panthera leo (Linnaeus, 1758) in the park.", "Panthera leo").end());
    assertThat(r.verbatim()).isEqualTo("Panthera leo");
  }

  @Test
  void authorshipPlainZoological() {
    assertThat(attach("Ophelia Savigny, 1822 is a polychaete.", "Ophelia").authorship()).isEqualTo("Savigny, 1822");
  }

  @Test
  void twoAuthorsWithYear() {
    assertThat(attach("Carabus nigrus Smith & Jones, 1999 was seen.", "Carabus nigrus").authorship())
        .isEqualTo("Smith & Jones, 1999");
  }

  @Test
  void botanicalAuthorship() {
    assertThat(attach("The wild Rosa canina L. grows here.", "Rosa canina").authorship()).isEqualTo("L.");
    assertThat(attach("Rosa canina L.", "Rosa canina").authorship()).isEqualTo("L.");
    assertThat(attach("Lonicera x Benth. and more", "Lonicera").authorship()).isNull();
    assertThat(attach("Ranunculus acris Hook.f. is", "Ranunculus acris").authorship()).isEqualTo("Hook.f.");
  }

  @Test
  void initialsAndSurname() {
    assertThat(attach("Carabus nigrus A. Smith was", "Carabus nigrus").authorship()).isEqualTo("A. Smith");
  }

  @Test
  void ordinaryWordIsNotAuthorship() {
    assertThat(attach("Rosa canina grows here.", "Rosa canina").authorship()).isNull();
    assertThat(attach("Rosa canina. The plant is tall.", "Rosa canina").authorship()).isNull();
    assertThat(attach("Rosa canina", "Rosa canina").authorship()).isNull();
  }

  @Test
  void everyInterposedQualifierOfTheGrammarIsRemovedFromTheName() {
    var gr = attach("Solenopsis gr. pygmaea Forel", "Solenopsis gr. pygmaea");
    assertThat(gr.name()).isEqualTo("Solenopsis pygmaea");
    assertThat(gr.qualifier()).isEqualTo("gr.");
    var dotless = attach("Trimeresurus cf stejnegeri was found", "Trimeresurus cf stejnegeri");
    assertThat(dotless.name()).isEqualTo("Trimeresurus stejnegeri");
    assertThat(dotless.qualifier()).isEqualTo("cf.");
    var aff = attach("Alpheus aff crassimanus was found", "Alpheus aff crassimanus");
    assertThat(aff.name()).isEqualTo("Alpheus crassimanus");
    assertThat(aff.qualifier()).isEqualTo("aff.");
  }

  @Test
  void cfQualifierRemovedFromName() {
    var r = attach("Carabus cf. nigrus was found.", "Carabus cf. nigrus");
    assertThat(r.name()).isEqualTo("Carabus nigrus");
    assertThat(r.qualifier()).isEqualTo("cf.");
    assertThat(r.verbatim()).isEqualTo("Carabus cf. nigrus");
    assertThat(r.start()).isEqualTo(0);
    assertThat(r.end()).isEqualTo(18);
  }

  @Test
  void spQualifierOnGenus() {
    var inSpan = attach("Carabus sp. was found.", "Carabus sp.");
    assertThat(inSpan.name()).isEqualTo("Carabus");
    assertThat(inSpan.qualifier()).isEqualTo("sp.");
    var inTail = attach("Carabus sp. was found.", "Carabus");
    assertThat(inTail.name()).isEqualTo("Carabus");
    assertThat(inTail.qualifier()).isEqualTo("sp.");
    assertThat(inTail.end()).isEqualTo(7);
  }

  @Test
  void spNovIsNotAQualifier() {
    assertThat(attach("Carabus sp. nov. is described", "Carabus").qualifier()).isNull();
    assertThat(attach("Carabus sp. nov. is described", "Carabus sp. nov.").qualifier()).isNull();
    assertThat(attach("Carabus sp. n. is described", "Carabus").qualifier()).isNull();
  }

  @Test
  void figureReferenceIsNotAuthorship() {
    assertThat(attach("Rosa canina Fig. 2 shows the plant.", "Rosa canina").authorship()).isNull();
    assertThat(attach("Rosa canina Tab. 3 shows the plant.", "Rosa canina").authorship()).isNull();
  }

  @Test
  void otherQualifiers() {
    var aff = attach("Carabus aff. nigrus was found.", "Carabus aff. nigrus");
    assertThat(aff.name()).isEqualTo("Carabus nigrus");
    assertThat(aff.qualifier()).isEqualTo("aff.");
    var nr = attach("Carabus nr. nigrus was found.", "Carabus nr. nigrus");
    assertThat(nr.name()).isEqualTo("Carabus nigrus");
    assertThat(nr.qualifier()).isEqualTo("nr.");
    var spp = attach("Carabus spp. were found.", "Carabus");
    assertThat(spp.name()).isEqualTo("Carabus");
    assertThat(spp.qualifier()).isEqualTo("spp.");
    var sl = attach("Carabus nigrus s.l. was found.", "Carabus nigrus s.l.");
    assertThat(sl.name()).isEqualTo("Carabus nigrus");
    assertThat(sl.qualifier()).isEqualTo("s.l.");
    var sstr = attach("Carabus nigrus s.str. was found.", "Carabus nigrus");
    assertThat(sstr.name()).isEqualTo("Carabus nigrus");
    assertThat(sstr.qualifier()).isEqualTo("s.str.");
  }

  @Test
  void anAutonymPrintedWithTheSpeciesAuthorshipIsOneSpanWithoutTheAuthorshipInItsName() {
    // garrulus:111534: an autonym has no author of its own, so the species' authorship stands before "var."
    String text = "Records of F. intumescens (Lehm. & Linden.) Lehm. & Lindenb. var. intumescens from Peru.";
    String whole = "F. intumescens (Lehm. & Linden.) Lehm. & Lindenb. var. intumescens";
    var r = attach(text, "F. intumescens");
    assertThat(r.verbatim()).isEqualTo(whole);
    assertThat(r.start()).isEqualTo(text.indexOf(whole));
    assertThat(r.end()).isEqualTo(text.indexOf(whole) + whole.length());
    assertThat(r.name()).isEqualTo("F. intumescens var. intumescens");
    assertThat(r.authorship()).isEqualTo("(Lehm. & Linden.) Lehm. & Lindenb.");
  }

  @Test
  void anAutonymTakesABareHyphenatedOrFiliusSpeciesAuthorship() {
    // phytokeys.267.159218 and phytokeys.259.153345
    var bare = attach("Peponium hirtellum Keraudren var. hirtellum and others", "Peponium hirtellum");
    assertThat(bare.verbatim()).isEqualTo("Peponium hirtellum Keraudren var. hirtellum");
    assertThat(bare.name()).isEqualTo("Peponium hirtellum var. hirtellum");
    assertThat(bare.authorship()).isEqualTo("Keraudren");
    var hyphen = attach("Paraphlomis albida Hand.-Mazz. var. albida, P. gracilis", "Paraphlomis albida");
    assertThat(hyphen.verbatim()).isEqualTo("Paraphlomis albida Hand.-Mazz. var. albida");
    assertThat(hyphen.authorship()).isEqualTo("Hand.-Mazz.");
    var forma = attach("Thunbergia alata Bojer ex Sims f. alata grows", "Thunbergia alata");
    assertThat(forma.name()).isEqualTo("Thunbergia alata f. alata");
    assertThat(forma.authorship()).isEqualTo("Bojer ex Sims");
  }

  @Test
  void anotherInfraspecificNameAfterTheSpeciesAuthorshipNeedsAKnownEpithetAndKeepsItsOwnAuthorship() {
    String text = "Arabis alpina L. subsp. caucasica (Willd.) Briq. was common.";
    var known = new AuthorshipAttacher(new NameParserRust(), w -> w.equals("caucasica")).attach(cand(text, "Arabis alpina"), block(text));
    assertThat(known.verbatim()).isEqualTo("Arabis alpina L. subsp. caucasica");
    assertThat(known.name()).isEqualTo("Arabis alpina subsp. caucasica");
    assertThat(known.authorship()).isEqualTo("(Willd.) Briq.");
    var unknown = attach(text, "Arabis alpina");
    assertThat(unknown.verbatim()).as("no known epithet").isEqualTo("Arabis alpina");
    assertThat(unknown.authorship()).isEqualTo("L.");
  }

  @Test
  void onlyASpeciesNameContinuesOverItsAuthorship() {
    var trinomial = attach("Rosa canina var. alba L. var. alba is", "Rosa canina var. alba");
    assertThat(trinomial.verbatim()).isEqualTo("Rosa canina var. alba");
    assertThat(trinomial.authorship()).isEqualTo("L.");
    var genus = attach("Viola L. var. viola is", "Viola");
    assertThat(genus.verbatim()).isEqualTo("Viola");
    var sentence = attach("Rosa canina L. f. was found", "Rosa canina");
    assertThat(sentence.verbatim()).as("a stop word is no epithet").isEqualTo("Rosa canina");
  }

  @Test
  void aTaggedNameSplitsOffTheSpeciesAuthorshipBeforeItsRankMarker() {
    assertThat(AuthorshipAttacher.speciesAuthorshipInside("F. intumescens (Lehm. & Linden.) Lehm. & Lindenb. var. intumescens"))
        .contains(new AuthorshipAttacher.InnerAuthorship("F. intumescens var. intumescens", "(Lehm. & Linden.) Lehm. & Lindenb."));
    assertThat(AuthorshipAttacher.speciesAuthorshipInside("Silene vulgaris (Moench) Garcke subsp. maritima"))
        .contains(new AuthorshipAttacher.InnerAuthorship("Silene vulgaris subsp. maritima", "(Moench) Garcke"));
    assertThat(AuthorshipAttacher.speciesAuthorshipInside("Peponium  hirtellum\nKeraudren var. hirtellum"))
        .contains(new AuthorshipAttacher.InnerAuthorship("Peponium hirtellum var. hirtellum", "Keraudren"));
    for (String plain : new String[] {"Rosa canina var. glandulosa", "Carabus (Tachypus) auratus", "Mentha × piperita",
        "Carabus auratus", "Carabus", "Aus bus subsp. cus var. dus"}) {
      assertThat(AuthorshipAttacher.speciesAuthorshipInside(plain)).as(plain).isEmpty();
    }
  }
}
