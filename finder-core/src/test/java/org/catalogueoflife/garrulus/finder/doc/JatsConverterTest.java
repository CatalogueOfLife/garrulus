package org.catalogueoflife.garrulus.finder.doc;

import org.catalogueoflife.garrulus.finder.api.*;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JatsConverterTest {
  private static final String FIXTURE = "/jats/zookeys-218447-excerpt.xml";

  private static InputStream fixture() {
    return JatsConverterTest.class.getResourceAsStream(FIXTURE);
  }

  private static Conversion convert(JatsOptions opts) {
    return new JatsConverter().convert(fixture(), "doc1", opts);
  }

  private static Conversion convertXml(String xml) {
    return new JatsConverter().convert(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), "d", JatsOptions.defaults());
  }

  private static String slice(Block b, int start, int end) {
    return CodePoints.slice(b.text(), start, end);
  }

  private static List<String> spans(Block b, Style style) {
    return b.styles().stream().filter(s -> s.style() == style).map(s -> slice(b, s.start(), s.end())).toList();
  }

  private static Block first(Conversion c, BlockType type, String startsWith) {
    return c.document().blocks().stream()
      .filter(b -> b.type() == type && b.text().startsWith(startsWith)).findFirst().orElseThrow();
  }

  @Test void mapsBlockTypes() {
    Conversion c = convert(JatsOptions.defaults());
    List<Block> blocks = c.document().blocks();
    assertThat(c.document().id()).isEqualTo("doc1");
    assertThat(c.document().language()).isEqualTo("en");
    assertThat(c.document().meta()).containsEntry("doi", "10.3897/zookeys.1297.218447");
    assertThat(blocks.get(0).type()).isEqualTo(BlockType.TITLE);
    assertThat(blocks.get(0).text()).startsWith("Ophelia yangi sp. nov. (Annelida, Opheliidae)");
    assertThat(blocks.stream().map(Block::id).toList()).startsWith("b1", "b2", "b3");
    assertThat(blocks.stream().filter(b -> b.type() == BlockType.ABSTRACT)).hasSize(1);
    assertThat(blocks.stream().filter(b -> b.type() == BlockType.CAPTION).map(Block::text))
      .anyMatch(t -> t.startsWith("Ophelia yangi sp. nov., holotype"))
      .anyMatch(t -> t.startsWith("Descriptions of Ophelia limacina"));
    assertThat(blocks.stream().filter(b -> b.type() == BlockType.TABLE_CELL).map(Block::text))
      .contains("Character", "Rathke (1843)");
    assertThat(blocks.stream().filter(b -> b.type() == BlockType.REFERENCE)).hasSize(2);
    Block heading = first(c, BlockType.HEADING, "Introduction");
    assertThat(heading.level()).isEqualTo(1);
    Block para = first(c, BlockType.PARAGRAPH, "In Chinese waters");
    assertThat(para.sectionPath()).containsExactly("Introduction");
    assertThat(blocks).allSatisfy(b -> assertThat(b.text()).isNotBlank().doesNotContain("  ").doesNotStartWith(" ").doesNotEndWith(" "));
  }

  @Test void italicAndTaxonSpansPointAtNames() {
    Conversion c = convert(JatsOptions.defaults());
    Block p = first(c, BlockType.PARAGRAPH, "Ophelia Savigny, 1822");
    assertThat(p.text()).startsWith("Ophelia Savigny, 1822 (Opheliidae Malmgren, 1867)");
    assertThat(spans(p, Style.ITALIC)).containsExactly("Ophelia");
    assertThat(spans(p, Style.TAXON_NAME)).containsExactly("Ophelia", "Opheliidae");
    List<TaxonMarkup> marks = c.taxonMarkup().stream().filter(m -> m.blockId().equals(p.id())).toList();
    assertThat(marks).hasSize(2);
    assertThat(marks.get(0).parts()).containsExactly(new NamePart("genus", "Ophelia", "Ophelia"));
    assertThat(marks.get(1).parts()).containsExactly(new NamePart("family", "Opheliidae", "Opheliidae"));
    assertThat(slice(p, marks.get(1).start(), marks.get(1).end())).isEqualTo("Opheliidae");
  }

  @Test void abbreviatedTaxonMarkupKeepsReg() {
    Conversion c = convert(JatsOptions.defaults());
    Block p = first(c, BlockType.PARAGRAPH, "In Chinese waters");
    TaxonMarkup m = c.taxonMarkup().stream()
      .filter(t -> t.blockId().equals(p.id()) && slice(p, t.start(), t.end()).equals("O. limacina")).findFirst().orElseThrow();
    assertThat(m.parts()).containsExactly(new NamePart("genus", "Ophelia", "O."), new NamePart("species", "limacina", "limacina"));
  }

  @Test void treatmentHeadingAndStatus() {
    Conversion c = convert(JatsOptions.defaults());
    Block h = first(c, BlockType.HEADING, "Ophelia yangi");
    assertThat(h.text()).isEqualTo("Ophelia yangi sp. nov.");
    // section Introduction (1) > taxon-treatment (2) > nomenclature (3)
    assertThat(h.level()).isEqualTo(3);
    assertThat(h.sectionPath()).containsExactly("Introduction");
    assertThat(first(c, BlockType.HEADING, "Material examined").level()).isEqualTo(3);
    assertThat(c.statusMarkup()).hasSize(1);
    StatusMarkup s = c.statusMarkup().get(0);
    assertThat(s.blockId()).isEqualTo(h.id());
    assertThat(s.status()).isEqualTo("sp. nov.");
    assertThat(slice(h, s.start(), s.end())).isEqualTo("sp. nov.");
    TaxonMarkup t = c.taxonMarkup().get(s.taxonMarkupIndex());
    assertThat(t.blockId()).isEqualTo(h.id());
    assertThat(slice(h, t.start(), t.end())).isEqualTo("Ophelia yangi");
    assertThat(t.parts()).extracting(NamePart::reg).containsExactly("Ophelia", "yangi");
  }

  @Test void withoutTaxonMarkupNoTaxonSpans() {
    Conversion c = convert(new JatsOptions(false, true));
    assertThat(c.document().blocks()).allSatisfy(b -> assertThat(spans(b, Style.TAXON_NAME)).isEmpty());
    assertThat(c.document().blocks().stream().flatMap(b -> b.styles().stream())).anyMatch(s -> s.style() == Style.ITALIC);
    assertThat(c.taxonMarkup()).isNotEmpty();
    assertThat(c.statusMarkup()).hasSize(1);
  }

  @Test void referencesCanBeExcluded() {
    Conversion c = convert(new JatsOptions(true, false));
    assertThat(c.document().blocks()).noneMatch(b -> b.type() == BlockType.REFERENCE);
  }

  @Test void spansStayAlignedAfterLigatureAndNbsp() {
    // ligature fi expands to two chars, soft hyphen vanishes, NBSP collapses: the later spans must still slice correctly
    Conversion c = convertXml("<article><body><p>ﬁnd\u00A0the\u00AD\u00A0 <italic>Ophelia</italic> and ﬃx <bold>Ab\u00ADc</bold></p></body></article>");
    Block b = c.document().blocks().get(0);
    assertThat(b.text()).isEqualTo("find the Ophelia and ffix Abc");
    assertThat(spans(b, Style.ITALIC)).containsExactly("Ophelia");
    assertThat(spans(b, Style.BOLD)).containsExactly("Abc");
  }

  @Test void spansUseCodePointsNotChars() {
    Conversion c = convertXml("<article><body><p>🐛 <italic>Ophelia</italic></p></body></article>");
    Block b = c.document().blocks().get(0);
    StyleSpan s = b.styles().get(0);
    assertThat(s.start()).isEqualTo(2);
    assertThat(slice(b, s.start(), s.end())).isEqualTo("Ophelia");
  }

  @Test void unknownEntityBecomesSpace() {
    Conversion c = convertXml("<article><body><p>a&nbsp;b&amp;c</p></body></article>");
    assertThat(c.document().blocks().get(0).text()).isEqualTo("a b&c");
  }

  /** JDK 25's jaxp.properties stops a document after 100,000 characters from entity references, the predefined ones too. */
  @Test void moreThanAHundredThousandEscapedCharactersAreRead() {
    Conversion c = convertXml("<article><body><p>" + "a &lt; b &amp; ".repeat(60_000) + "</p></body></article>");
    assertThat(c.document().blocks().get(0).text()).startsWith("a < b & a < b &").hasSize(60_000 * 8 - 1);
  }

  @Test void doesNotResolveExternalDtd() {
    String xml = "<?xml version=\"1.0\"?><!DOCTYPE article SYSTEM \"http://unresolvable.invalid/x.dtd\">"
      + "<article><body><p>Hello <italic>world</italic></p></body></article>";
    Conversion c = convertXml(xml);
    assertThat(c.document().blocks().get(0).text()).isEqualTo("Hello world");
  }

  @Test void markupStaysAlignedAfterLigatureAndNbsp() {
    Conversion c = convertXml("<article xmlns:tp=\"http://www.plazi.org/taxpub\"><body><sec><title>S</title><tp:taxon-treatment><tp:nomenclature>"
      + "\uFB01nd\u00A0\u00A0the\u00AD <tp:taxon-name><tp:taxon-name-part taxon-name-part-type=\"genus\" reg=\"Ophelia\">Ophe\u00ADlia</tp:taxon-name-part></tp:taxon-name>"
      + " \uFB03x <tp:taxon-status>sp.\u00A0nov.</tp:taxon-status></tp:nomenclature></tp:taxon-treatment></sec></body></article>");
    Block h = first(c, BlockType.HEADING, "find");
    assertThat(h.text()).isEqualTo("find the Ophelia ffix sp. nov.");
    assertThat(c.taxonMarkup()).hasSize(1);
    TaxonMarkup t = c.taxonMarkup().get(0);
    assertThat(slice(h, t.start(), t.end())).isEqualTo("Ophelia");
    assertThat(spans(h, Style.TAXON_NAME)).containsExactly("Ophelia");
    assertThat(c.statusMarkup()).hasSize(1);
    StatusMarkup s = c.statusMarkup().get(0);
    assertThat(slice(h, s.start(), s.end())).isEqualTo("sp. nov.");
    assertThat(s.status()).isEqualTo("sp. nov.");
  }

  @Test void taxonMarkupCoversTextAfterTheLastNamePart() {
    // bdj.12.e132915: the closing parenthesis of the subgenus sits inside tp:taxon-name but outside every name part
    Conversion c = convertXml("<article xmlns:tp=\"http://www.plazi.org/taxpub\"><body><p>revision of the subgenus "
      + "<tp:taxon-name><tp:taxon-name-part taxon-name-part-type=\"genus\" reg=\"Crematogaster\">Crematogaster</tp:taxon-name-part> "
      + "(<tp:taxon-name-part taxon-name-part-type=\"subgenus\" reg=\"Oxygyne\">Oxygyne</tp:taxon-name-part>)</tp:taxon-name>"
      + " in Madagascar</p></body></article>");
    Block b = c.document().blocks().get(0);
    assertThat(b.text()).isEqualTo("revision of the subgenus Crematogaster (Oxygyne) in Madagascar");
    assertThat(c.taxonMarkup()).hasSize(1);
    TaxonMarkup t = c.taxonMarkup().get(0);
    assertThat(slice(b, t.start(), t.end())).isEqualTo("Crematogaster (Oxygyne)");
    assertThat(spans(b, Style.TAXON_NAME)).containsExactly("Crematogaster (Oxygyne)");
  }

  @Test void taxonMarkupCoversTextBeforeTheFirstNamePart() {
    Conversion c = convertXml("<article xmlns:tp=\"http://www.plazi.org/taxpub\"><body><p>the subgenus "
      + "<tp:taxon-name>(<tp:taxon-name-part taxon-name-part-type=\"subgenus\" reg=\"Oxygyne\">Oxygyne</tp:taxon-name-part>)</tp:taxon-name>"
      + " is</p></body></article>");
    Block b = c.document().blocks().get(0);
    TaxonMarkup t = c.taxonMarkup().get(0);
    assertThat(slice(b, t.start(), t.end())).isEqualTo("(Oxygyne)");
  }

  @Test void taxonMarkupExcludesWhitespaceAndSkippedIdsInsideTheName() {
    // mycokeys.128.172807: a nomenclature name wraps object ids and line breaks around its parts
    Conversion c = convertXml("<article xmlns:tp=\"http://www.plazi.org/taxpub\"><body><sec><title>S</title><tp:taxon-treatment>"
      + "<tp:nomenclature>\n  <tp:taxon-name><object-id content-type=\"arpha\">F6CD5733-1CFE-549D-B234-739D39B89D55</object-id>\n\t\t"
      + "<tp:taxon-name-part taxon-name-part-type=\"genus\" reg=\"Hyphodermella\">Hyphodermella</tp:taxon-name-part> "
      + "<tp:taxon-name-part taxon-name-part-type=\"species\" reg=\"ryvardenii\">ryvardenii</tp:taxon-name-part>\n\t\n\t\t"
      + "<object-id content-type=\"mycobank\">MB860665</object-id>\n\t</tp:taxon-name>\n"
      + "  <tp:taxon-status>sp. nov</tp:taxon-status></tp:nomenclature></tp:taxon-treatment></sec></body></article>");
    Block h = first(c, BlockType.HEADING, "Hyphodermella");
    assertThat(h.text()).isEqualTo("Hyphodermella ryvardenii sp. nov");
    TaxonMarkup t = c.taxonMarkup().get(0);
    assertThat(slice(h, t.start(), t.end())).isEqualTo("Hyphodermella ryvardenii");
    assertThat(spans(h, Style.TAXON_NAME)).containsExactly("Hyphodermella ryvardenii");
  }

  @Test void byteOrderMarkAndZeroWidthSpaceLeaveNoTraceAndSpansStayAligned() {
    // Pensoft article titles start with U+FEFF; a zero width space inside a name part must not shift later offsets either
    Conversion c = convertXml("<article xmlns:tp=\"http://www.plazi.org/taxpub\"><front><article-meta><title-group><article-title>"
      + "\uFEFFNomenclature of two <italic><tp:taxon-name><tp:taxon-name-part taxon-name-part-type=\"genus\" reg=\"Cocconeis\">"
      + "Coc\u200Bconeis</tp:taxon-name-part></tp:taxon-name></italic> species from <italic>Lake\u200B</italic> Baikal"
      + "</article-title></title-group></article-meta></front></article>");
    Block t = c.document().blocks().get(0);
    assertThat(t.type()).isEqualTo(BlockType.TITLE);
    assertThat(t.text()).isEqualTo("Nomenclature of two Cocconeis species from Lake Baikal");
    assertThat(spans(t, Style.ITALIC)).containsExactly("Cocconeis", "Lake");
    assertThat(spans(t, Style.TAXON_NAME)).containsExactly("Cocconeis");
    TaxonMarkup m = c.taxonMarkup().get(0);
    assertThat(slice(t, m.start(), m.end())).isEqualTo("Cocconeis");
    assertThat(m.parts()).containsExactly(new NamePart("genus", "Cocconeis", "Cocconeis"));
  }

  @Test void lineBreakBecomesOneSpace() {
    // bdj.13.e154073: a table cell lists "Anura<break/>Family Bufonidae"; without a space the words were glued together
    Conversion c = convertXml("<article xmlns:tp=\"http://www.plazi.org/taxpub\"><body><table-wrap><table><tr><td>"
      + "<tp:taxon-name><tp:taxon-name-part taxon-name-part-type=\"order\">Anura</tp:taxon-name-part></tp:taxon-name><break/>"
      + "Family <tp:taxon-name><tp:taxon-name-part taxon-name-part-type=\"family\">Bufonidae</tp:taxon-name-part></tp:taxon-name>"
      + "</td></tr><tr><td>a <break/> b<break/><break/>c<break/></td></tr></table></table-wrap></body></article>");
    List<Block> cells = c.document().blocks();
    assertThat(cells).extracting(Block::text).containsExactly("Anura Family Bufonidae", "a b c");
    assertThat(c.taxonMarkup()).extracting(t -> slice(cells.get(0), t.start(), t.end())).containsExactly("Anura", "Bufonidae");
  }

  // ---- elements that stand apart, written without whitespace between them

  @Test void tableInsideAParagraphKeepsItsCellsApart() {
    // PMC13814805 (Scientific Reports): "AimagAnimal hostTotal number of samplesCCHFV"
    Block p = paragraph("<p>See the table.<table-wrap><label>Table 1</label><table><tr><th>Species</th><th>n</th></tr>"
      + "<tr><td><italic>Carabus nigrus</italic></td><td>12</td></tr><tr><td><italic>Abax ater</italic></td><td>3</td></tr>"
      + "</table></table-wrap>More text.</p>");
    assertThat(p.text()).isEqualTo("See the table. Table 1 Species n Carabus nigrus 12 Abax ater 3 More text.");
    assertThat(spans(p, Style.ITALIC)).containsExactly("Carabus nigrus", "Abax ater");
  }

  @Test void listsAndNotesInsideAParagraphAreApart() {
    assertThat(paragraph("<p>Found:<list><list-item><label>1</label><p>Carabus nigrus</p></list-item><list-item><label>2</label>"
      + "<p>Abax ater</p></list-item></list></p>").text()).isEqualTo("Found: 1 Carabus nigrus 2 Abax ater");
    assertThat(paragraph("<p>As Carabus nigrus<fn><label>1</label><p>Now Abax ater</p></fn> before</p>").text())
      .isEqualTo("As Carabus nigrus 1 Now Abax ater before");
    assertThat(paragraph("<p>Museums<def-list><def-item><term>MCZ</term><def><p>Harvard</p></def></def-item></def-list></p>").text())
      .isEqualTo("Museums MCZ Harvard");
  }

  @Test void fieldsOfAStructuredReferenceAreApart() {
    // PMC13858256 (Animals): "DolbeerR.A. ... with civil aircraftJ. Wildl. Manag.2006701345"
    Block r = reference("<label>2.</label><element-citation><person-group><name><surname>Dolbeer</surname><given-names>R.A.</given-names>"
      + "</name></person-group><article-title>Distribution of <italic>Abax ater</italic></article-title><source><italic>J. Wildl. Manag."
      + "</italic></source><year>2006</year><volume>70</volume><fpage>1345</fpage></element-citation>");
    assertThat(r.text()).isEqualTo("2. Dolbeer R.A. Distribution of Abax ater J. Wildl. Manag. 2006 70 1345");
    assertThat(spans(r, Style.ITALIC)).containsExactly("Abax ater", "J. Wildl. Manag.");
  }

  @Test void aMixedReferenceKeepsItsPunctuation() {
    Block r = reference("<label>3.</label><mixed-citation><name><surname>McKinney</surname><given-names>M.L.</given-names></name> Homogenization of"
      + " H<sub>2</sub>O. <source>Biol. Conserv.</source> <year>2006</year>;<volume>127</volume>:<fpage>247</fpage>–<lpage>260</lpage>."
      + "</mixed-citation>");
    assertThat(r.text()).isEqualTo("3. McKinney M.L. Homogenization of H2O. Biol. Conserv. 2006;127:247–260.");
  }

  private static Block paragraph(String xml) {
    return first(convertXml("<article><body><sec><title>S</title>" + xml + "</sec></body></article>"), BlockType.PARAGRAPH, "");
  }

  private static Block reference(String xml) {
    return first(convertXml("<article><back><ref-list><ref>" + xml + "</ref></ref-list></back></article>"), BlockType.REFERENCE, "");
  }

  // ---- words glued at a taxon-name or taxon-status boundary (the XML has no whitespace between the elements)

  private static final String TP = "<article xmlns:tp=\"http://www.plazi.org/taxpub\">";

  private static String name(String genus, String species) {
    return "<tp:taxon-name><tp:taxon-name-part taxon-name-part-type=\"genus\" reg=\"" + genus + "\">" + genus + "</tp:taxon-name-part> "
      + "<tp:taxon-name-part taxon-name-part-type=\"species\" reg=\"" + species + "\">" + species + "</tp:taxon-name-part></tp:taxon-name>";
  }

  @Test void statusGluedToTheNameInANomenclatureHeading() {
    Conversion c = convertXml(TP + "<body><sec><title>S</title><tp:taxon-treatment><tp:nomenclature>"
      + name("Microdochium", "baishamenense") + "<tp:taxon-status>sp. nov.</tp:taxon-status>"
      + "</tp:nomenclature></tp:taxon-treatment></sec></body></article>");
    Block h = first(c, BlockType.HEADING, "Microdochium");
    assertThat(h.text()).isEqualTo("Microdochium baishamenense sp. nov.");
    TaxonMarkup t = c.taxonMarkup().get(0);
    assertThat(slice(h, t.start(), t.end())).isEqualTo("Microdochium baishamenense");
    assertThat(spans(h, Style.TAXON_NAME)).containsExactly("Microdochium baishamenense");
    StatusMarkup s = c.statusMarkup().get(0);
    assertThat(slice(h, s.start(), s.end())).isEqualTo("sp. nov.");
    assertThat(s.status()).isEqualTo("sp. nov.");
  }

  @Test void statusGluedToTheAuthority() {
    Conversion c = convertXml(TP + "<body><sec><title>S</title><tp:taxon-treatment><tp:nomenclature>"
      + name("Microdochium", "bambusina") + " <tp:taxon-authority>Smith, 2025</tp:taxon-authority><tp:taxon-status>sp. nov.</tp:taxon-status>"
      + "</tp:nomenclature></tp:taxon-treatment></sec></body></article>");
    Block h = first(c, BlockType.HEADING, "Microdochium");
    assertThat(h.text()).isEqualTo("Microdochium bambusina Smith, 2025 sp. nov.");
    StatusMarkup s = c.statusMarkup().get(0);
    assertThat(slice(h, s.start(), s.end())).isEqualTo("sp. nov.");
  }

  @Test void boldStatusGluedToAnItalicNameInAnAbstract() {
    // mycokeys.126.170451: "<italic><tp:taxon-name>M. baishamenense</tp:taxon-name></italic><bold>sp. nov.</bold>"
    Conversion c = convertXml(TP + "<front><article-meta><abstract><p>We propose <italic>"
      + "<tp:taxon-name><tp:taxon-name-part taxon-name-part-type=\"genus\" reg=\"Microdochium\">M.</tp:taxon-name-part> "
      + "<tp:taxon-name-part taxon-name-part-type=\"species\" reg=\"baishamenense\">baishamenense</tp:taxon-name-part></tp:taxon-name>"
      + "</italic><bold>sp. nov.</bold>, <italic>" + name("Microdochium", "bambusina") + "</italic>, and more.</p></abstract>"
      + "</article-meta></front></article>");
    Block a = c.document().blocks().get(0);
    assertThat(a.type()).isEqualTo(BlockType.ABSTRACT);
    assertThat(a.text()).isEqualTo("We propose M. baishamenense sp. nov., Microdochium bambusina, and more.");
    assertThat(spans(a, Style.ITALIC)).containsExactly("M. baishamenense", "Microdochium bambusina");
    assertThat(spans(a, Style.BOLD)).containsExactly("sp. nov.");
    assertThat(spans(a, Style.TAXON_NAME)).containsExactly("M. baishamenense", "Microdochium bambusina");
    assertThat(c.taxonMarkup()).extracting(t -> slice(a, t.start(), t.end())).containsExactly("M. baishamenense", "Microdochium bambusina");
  }

  @Test void captionPanelLettersGluedToNames() {
    // phytokeys.251.135126 "Primulina xingyiensisA plant", zookeys.1238.124514 "A–FAsarum heterotropoides"
    Conversion c = convertXml(TP + "<body><fig><label>Figure 2.</label><caption><p><italic>" + name("Primulina", "xingyiensis")
      + "</italic><bold>A</bold> plant <bold>B</bold> leaves. Host plants <bold>A–F</bold><italic>" + name("Asarum", "heterotropoides")
      + "</italic> at Samani</p></caption></fig></body></article>");
    Block cap = first(c, BlockType.CAPTION, "Primulina");
    assertThat(cap.text()).isEqualTo("Primulina xingyiensis A plant B leaves. Host plants A–F Asarum heterotropoides at Samani");
    assertThat(spans(cap, Style.ITALIC)).containsExactly("Primulina xingyiensis", "Asarum heterotropoides");
    assertThat(spans(cap, Style.BOLD)).containsExactly("A", "B", "A–F");
    assertThat(c.taxonMarkup()).extracting(t -> slice(cap, t.start(), t.end()))
      .containsExactly("Primulina xingyiensis", "Asarum heterotropoides");
  }

  @Test void punctuationAtANameBoundaryGetsNoSpace() {
    Conversion c = convertXml(TP + "<body><p>(" + name("Aus", "bus") + "), " + name("Aus", "cus") + "-like and "
      + name("Aus", "dus") + "</p></body></article>");
    Block b = c.document().blocks().get(0);
    assertThat(b.text()).isEqualTo("(Aus bus), Aus cus-like and Aus dus");
  }

  @Test void internalSubsetEntitiesAreNeverExpanded() {
    // an internal DTD subset declaring an external (XXE) and an internal entity: neither may be resolved or expanded
    String xml = "<?xml version=\"1.0\"?><!DOCTYPE article [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">"
      + "<!ENTITY secret \"expanded\">]><article><body><p>a &xxe; b &secret; c</p></body></article>";
    Conversion c = convertXml(xml);
    String text = c.document().blocks().get(0).text();
    assertThat(text).isEqualTo("a b c").doesNotContain("root").doesNotContain("expanded");
  }

  @Test void entityLookalikeInCdataSurvives() {
    Conversion c = convertXml("<article><body><p>a <![CDATA[x &foo; y]]> b &nbsp; c</p></body></article>");
    assertThat(c.document().blocks().get(0).text()).isEqualTo("a x &foo; y b c");
  }

  @Test void utf16InputIsRejected() {
    byte[] be = "\uFEFF<article><body><p>x</p></body></article>".getBytes(StandardCharsets.UTF_16BE);
    byte[] le = "\uFEFF<article><body><p>x</p></body></article>".getBytes(StandardCharsets.UTF_16LE);
    assertThatThrownBy(() -> new JatsConverter().convert(new ByteArrayInputStream(be), "d", JatsOptions.defaults()))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("UTF-16");
    assertThatThrownBy(() -> new JatsConverter().convert(new ByteArrayInputStream(le), "d", JatsOptions.defaults()))
      .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("UTF-16");
  }
}
