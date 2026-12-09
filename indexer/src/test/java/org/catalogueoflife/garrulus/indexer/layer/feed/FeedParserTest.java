package org.catalogueoflife.garrulus.indexer.layer.feed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.layer.NotAFeedException;
import org.junit.jupiter.api.Test;

class FeedParserTest {

  static final URI FEED = URI.create("https://feeds.example.org/rss/journal.xml?af=R");

  static byte[] fixture(String name) throws IOException {
    try (var in = FeedParserTest.class.getResourceAsStream("/feed/" + name)) {
      return in.readAllBytes();
    }
  }

  static Feed parse(String name) throws IOException {
    return FeedParser.parse(fixture(name), FEED);
  }

  static Feed parseXml(String xml) {
    return FeedParser.parse(xml.getBytes(StandardCharsets.UTF_8), FEED);
  }

  static FeedItem oneItem(String itemXml) {
    return parseXml("<rss version=\"2.0\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" "
        + "xmlns:prism=\"http://prismstandard.org/namespaces/basic/2.0/\" "
        + "xmlns:cc=\"http://web.resource.org/cc/\" xmlns:atom=\"http://www.w3.org/2005/Atom\" "
        + "xmlns:content=\"http://purl.org/rss/1.0/modules/content/\"><channel><title>T</title>"
        + "<item>" + itemXml + "</item></channel></rss>").items().get(0);
  }

  // ---- real CC BY feeds (Pensoft, MDPI) ----

  @Test
  void pensoftRss2() throws IOException {
    Feed f = parse("pensoft-rss2.xml");
    assertThat(f.kind()).isEqualTo(Feed.Kind.RSS2);
    assertThat(f.title()).isEqualTo("Latest Articles from ZooKeys");
    assertThat(f.items()).hasSize(3);
    FeedItem i = f.items().get(0);
    assertThat(i.title()).isEqualTo(
        "A new species of Plagiopholis Boulenger, 1893 (Serpentes, Pseudoxenodontidae) from southern Yunnan, China");
    assertThat(i.link()).isEqualTo(URI.create("https://zookeys.pensoft.net/article/217759/"));
    assertThat(i.doi()).isEqualTo("10.3897/zookeys.1299.217759"); // "DOI: …" in the description
    assertThat(i.date()).isEqualTo("Tue, 8 Dec 2026 18:51:34 +0000");
    assertThat(i.categories()).containsExactly("Research Article");
    assertThat(i.abstractHtml()).contains("A new species of the genus Plagiopholis is described");
    assertThat(i.pdfLinks()).containsExactly(URI.create("https://zookeys.pensoft.net/article/217759/download/pdf/"));
    assertThat(i.authors()).isEmpty(); // only in the description text
    assertThat(i.issns()).isEmpty();
    assertThat(f.items().get(2).link()).isEqualTo(URI.create("https://zookeys.pensoft.net/article/214758/"));
  }

  @Test
  void mdpiRss1() throws IOException {
    Feed f = parse("mdpi-rss1.xml");
    assertThat(f.kind()).isEqualTo(Feed.Kind.RSS1);
    assertThat(f.title()).isEqualTo("Diversity");
    assertThat(f.items()).hasSize(3);
    FeedItem i = f.items().get(0);
    assertThat(i.title()).startsWith("Diversity, Vol. 18, Pages 777: Beyond the Amniote Dichotomy");
    assertThat(i.link()).isEqualTo(URI.create("https://www.mdpi.com/1424-2818/18/12/777"));
    assertThat(i.guid()).isEqualTo("https://www.mdpi.com/1424-2818/18/12/777"); // rdf:about
    assertThat(i.doi()).isEqualTo("10.3390/d18120777"); // prism:doi
    assertThat(i.authors()).hasSize(9).startsWith("Cecilia M. Krmpotic", "Alejo C. Scarano").endsWith("Claudio G. Barbeito");
    assertThat(i.date()).isEqualTo("2026-12-09");
    assertThat(i.journal()).isEqualTo("Diversity");
    assertThat(i.volume()).isEqualTo("18");
    assertThat(i.issue()).isEqualTo("12");
    assertThat(i.firstPage()).isEqualTo("777");
    assertThat(i.lastPage()).isNull();
    assertThat(i.rights()).containsExactly("CC BY 4.0");
    // content:encoded (title, doi, authors, abstract) is longer than the plain description and is the one chosen
    assertThat(i.abstractHtml()).startsWith("<p><b>Diversity, Vol. 18").contains("osteoderm");
    // MDPI double-escapes entities in some titles and descriptions: they stay as the feed has them (TitleText cleans)
    assertThat(f.items().get(1).title()).contains("Yucat&aacute;n");
  }

  // ---- synthetic fixtures with the element structure of other publishers ----

  @Test
  void ojsRss1KeepsMarkupInTitleAndAbstract() throws IOException {
    Feed f = parse("ojs-rss1.xml");
    assertThat(f.kind()).isEqualTo(Feed.Kind.RSS1);
    assertThat(f.title()).isEqualTo("Examplea Taxonomica");
    assertThat(f.items()).hasSize(3);
    FeedItem i = f.items().get(0);
    assertThat(i.title()).startsWith("<strong>Notes on <em>Examplea</em> Fictus, 1901")
        .endsWith("(Coleoptera: Exampleidae)</strong>");
    assertThat(i.link()).isEqualTo(URI.create("https://journal.example.org/ez/article/view/ez.12.3.1"));
    assertThat(i.abstractHtml()).startsWith("<p><em>Examplea nowherensis</em> <strong>sp. nov.</strong> comes from");
    assertThat(i.authors()).containsExactly("JANE Q. EXAMPLE", "JOHN R. SAMPLE", "ALICE T. PLACEHOLDER");
    assertThat(i.rights()).containsExactly("Copyright (c) 2026 Example Press"); // the empty cc:license is left out
    assertThat(i.issns()).containsExactly("1175-5326"); // the channel's prism:issn
    assertThat(i.journal()).isEqualTo("Examplea Taxonomica");
    assertThat(i.doi()).isEqualTo("10.5555/ez.12.3.1");
    assertThat(i.date()).isEqualTo("2026-12-09");
    assertThat(i.volume()).isEqualTo("12");
    assertThat(i.issue()).isEqualTo("3");
    assertThat(i.firstPage()).isEqualTo("151");
    assertThat(i.lastPage()).isEqualTo("173");
    FeedItem editorial = f.items().get(2);
    assertThat(editorial.doi()).isNull();
    assertThat(editorial.abstractHtml()).isNull(); // an empty description is no abstract
  }

  @Test
  void wileyRss2ContentEncoded() throws IOException {
    Feed f = parse("wiley-rss2.xml");
    assertThat(f.kind()).isEqualTo(Feed.Kind.RSS2);
    assertThat(f.title()).isEqualTo("Journal of Fictional Entomology: latest articles");
    assertThat(f.items()).hasSize(3);
    FeedItem i = f.items().get(0);
    assertThat(i.link()).isEqualTo(URI.create("https://fictional.example.com/doi/10.5555/jfe.70085?af=R"));
    assertThat(i.guid()).isEqualTo("10.5555/jfe.70085");
    assertThat(i.doi()).isEqualTo("10.5555/jfe.70085");
    // prism:coverDate (the issue date) comes last: dc:date first
    assertThat(i.date()).isEqualTo("2026-12-07T10:23:41-08:00");
    // the description is the issue line; content:encoded is the longest
    assertThat(i.abstractHtml()).contains("<h2>Abstract</h2>").contains("<i>E. fictus</i>");
    // one dc:creator element holding a comma-separated list stays one entry, whitespace collapsed
    assertThat(i.authors()).containsExactly("Jane Example, Loukia Sample, Joan Carles Placeholder, Dean C. Fictus");
    assertThat(i.journal()).isEqualTo("Journal of Fictional Entomology");
    assertThat(i.pdfLinks()).containsExactly(URI.create("https://fictional.example.com/cms/attachment/jfe70085.pdf"));
    FeedItem second = f.items().get(1);
    assertThat(second.doi()).isEqualTo("10.5555/jfe.70086"); // from the link
    assertThat(second.abstractHtml()).startsWith("<p>A short invented abstract about <i>Placeholderia</i>");
    assertThat(second.authors()).containsExactly("Maria Sample", "Pedro Exemplo");
    assertThat(second.journal()).isEqualTo("Journal of Fictional Entomology"); // the channel's
    assertThat(second.date()).isEqualTo("2026-12-07T08:00:00-08:00");
    FeedItem third = f.items().get(2);
    assertThat(third.abstractHtml()).startsWith("Journal of Fictional Entomology, Volume 51"); // all there is
    assertThat(third.date()).isEqualTo("Sun, 06 Dec 2026 12:00:00 -0800");
  }

  @Test
  void tandfRss1Fields() throws IOException {
    Feed f = parse("tandf-rss1.xml");
    assertThat(f.kind()).isEqualTo(Feed.Kind.RSS1);
    assertThat(f.items()).hasSize(3);
    FeedItem i = f.items().get(0);
    assertThat(i.doi()).isEqualTo("10.5555/sn.2026.0001");
    assertThat(i.journal()).isEqualTo("Systematics of Nowhere");
    assertThat(i.volume()).isEqualTo("24");
    assertThat(i.issue()).isEqualTo("2");
    assertThat(i.date()).isEqualTo("2026-06-18T01:57:26Z"); // dc:date before prism:coverDate
    assertThat(i.rights()).isEmpty(); // <prism:copyright/> is empty
    assertThat(i.abstractHtml()).contains("<a href=\"/toc/tsab20/24/2\">Volume 24, Issue 2</a>");
    assertThat(f.items().get(2).journal()).isEqualTo("Systematics of Nowhere"); // dc:source
    assertThat(f.items().get(2).doi()).isEqualTo("10.5555/sn.2026.0003"); // from the relative rdf:about, no other source
  }

  /** Review focus 3: relative item links are resolved against the feed URL ({@code af=R} is dropped later, in Task 8). */
  @Test
  void tandfRelativeLinkResolved() throws IOException {
    Feed f = parse("tandf-rss1.xml");
    // an absolute <link> stays; the relative rdf:about (the guid) is resolved against the feed URL
    assertThat(f.items().get(0).link()).isEqualTo(URI.create("https://tandf.example.com/doi/full/10.5555/sn.2026.0001?af=R"));
    assertThat(f.items().get(0).guid()).isEqualTo("https://feeds.example.org/doi/full/10.5555/sn.2026.0001?af=R");
    // a relative <link>
    assertThat(f.items().get(1).link()).isEqualTo(URI.create("https://feeds.example.org/doi/full/10.5555/sn.2026.0002?af=R"));
    // no link at all: the relative rdf:about, resolved
    assertThat(f.items().get(2).link()).isEqualTo(URI.create("https://feeds.example.org/doi/full/10.5555/sn.2026.0003?af=R"));
    assertThat(f.items().get(2).guid()).isEqualTo("https://feeds.example.org/doi/full/10.5555/sn.2026.0003?af=R");
  }

  @Test
  void bloggerAtomResolvesAgainstXmlBase() throws IOException {
    Feed f = parse("blogger-atom.xml");
    assertThat(f.kind()).isEqualTo(Feed.Kind.ATOM);
    assertThat(f.title()).isEqualTo("Journal of Examples official blog");
    assertThat(f.items()).hasSize(3);
    FeedItem i = f.items().get(0);
    assertThat(i.title()).isEqualTo("New issue: a new species of Examplea from Nowhere");
    assertThat(i.guid()).isEqualTo("tag:blogger.com,1999:blog-1000000000000000001.post-1");
    assertThat(i.link()).isEqualTo(URI.create("https://blog.example.org/journal/2026/02/new-issue.html")); // xml:base
    assertThat(i.authors()).containsExactly("Journal of Examples"); // the e-mail is not taken
    assertThat(i.date()).isEqualTo("2026-02-18T16:39:00.002+01:00"); // published before updated
    assertThat(i.categories()).containsExactly("new species", "issue");
    assertThat(i.rights()).containsExactly("Creative Commons Attribution 4.0");
    assertThat(i.doi()).isEqualTo("10.5555/ez.12.3.1");
    assertThat(i.abstractHtml()).startsWith("<p>The new issue includes <i>Examplea nowherensis</i>");
    assertThat(i.pdfLinks()).containsExactlyInAnyOrder(
        URI.create("https://blog.example.org/journal/files/ez-12-3-full.pdf"), // enclosure link, xml:base
        URI.create("https://blog.example.org/files/ez-12-3.pdf")); // anchor in the HTML
    FeedItem second = f.items().get(1);
    assertThat(second.link()).isEqualTo(URI.create("https://blog.example.org/2026/03/call.html"));
    assertThat(second.abstractHtml()).isEqualTo(
        "<div><p>Please submit your <em>invented</em> manuscripts before the deadline.</p></div>"); // xhtml, longest
    assertThat(second.rights()).containsExactly("https://creativecommons.org/licenses/by/4.0/"); // link rel=license
    FeedItem third = f.items().get(2);
    assertThat(third.date()).isEqualTo("2026-04-01T12:00:00.000+02:00"); // only updated
    assertThat(third.link()).isEqualTo(URI.create("https://blog.example.org/2026/04/obituary.html")); // not rel=replies
    assertThat(third.abstractHtml()).isNull();
  }

  @Test
  void wordpressRss2() throws IOException {
    Feed f = parse("wordpress-rss2.xml");
    assertThat(f.kind()).isEqualTo(Feed.Kind.RSS2);
    assertThat(f.title()).isEqualTo("Publications – Journal of Examples");
    assertThat(f.items()).hasSize(3);
    FeedItem i = f.items().get(0);
    assertThat(i.authors()).containsExactly("Michel Example");
    assertThat(i.categories()).containsExactly("conservation", "new species", "nouvelle espèce");
    assertThat(i.guid()).isEqualTo("https://wp.example.org/?post_type=publication&p=2490");
    assertThat(i.abstractHtml()).contains("<em>Examplea fictus</em> sp. n.");
    assertThat(i.pdfLinks()).containsExactly(URI.create("https://wp.example.org/wp-content/uploads/2026/12/examplea-fictus.pdf"));
    FeedItem second = f.items().get(1);
    assertThat(second.title()).isEqualTo("Les Éphémères d’un torrent inventé (Hautes-Alpes, France) : diversité et enjeux");
    assertThat(second.authors()).containsExactly("Michel Example", "Anne Exemple");
    assertThat(second.pdfLinks()).containsExactly(URI.create("https://wp.example.org/wp-content/uploads/2026/11/torrent.pdf"));
    assertThat(second.abstractHtml()).contains("&eacute;"); // inside CDATA: as written
    assertThat(f.items().get(2).guid()).isEqualTo("https://wp.example.org/publication/obituary/");
  }

  // ---- not a feed, XML safety ----

  @Test
  void htmlPageIsNotAFeed() throws IOException {
    assertThatThrownBy(() -> parse("html-error-page.html"))
        .isInstanceOf(NotAFeedException.class)
        .hasMessageContaining("HTML page")
        .satisfies(e -> assertThat(((NotAFeedException) e).feed()).isEqualTo(FEED));
    byte[] withBom = ("﻿  \n<html><body>Not found</body></html>").getBytes(StandardCharsets.UTF_8);
    assertThatThrownBy(() -> FeedParser.parse(withBom, FEED)).isInstanceOf(NotAFeedException.class)
        .hasMessageContaining("HTML page");
  }

  @Test
  void otherRootIsNotAFeed() {
    assertThatThrownBy(() -> parseXml("<?xml version=\"1.0\"?><OAI-PMH><x/></OAI-PMH>"))
        .isInstanceOf(NotAFeedException.class).hasMessageContaining("root <OAI-PMH>");
  }

  @Test
  void emptyAndMalformedBodiesAreNotFeeds() {
    assertThatThrownBy(() -> parseXml("")).isInstanceOf(NotAFeedException.class);
    assertThatThrownBy(() -> parseXml("   \n")).isInstanceOf(NotAFeedException.class);
    assertThatThrownBy(() -> parseXml("{\"json\": true}")).isInstanceOf(NotAFeedException.class);
    assertThatThrownBy(() -> parseXml("<rss version=\"2.0\"><channel><title>x</title><item><title>cut"))
        .isInstanceOf(NotAFeedException.class).hasMessageContaining("not well-formed");
  }

  /**
   * An external entity is never resolved. The first read fails (the entity is not declared for a parser without DTD
   * support), the retry leaves every named entity it does not know as literal text, so the feed still parses and no
   * file content reaches an item.
   */
  @Test
  void externalEntityRefused() throws IOException {
    Feed f = parse("doctype-rss2.xml");
    assertThat(f.items()).hasSize(1);
    FeedItem i = f.items().get(0);
    assertThat(i.title()).isEqualTo("A new species of Examplea &xxe; from Nowhere");
    assertThat(i.abstractHtml()).isEqualTo("Abstract &xxe; and &local; text.");
    assertThat(f.title()).isEqualTo("Journal of Doctypes");
    String all = f.toString();
    assertThat(all).doesNotContain("root:").doesNotContain("/bin/");
  }

  @Test
  void doctypeWithoutEntitiesIsAccepted() {
    Feed f = parseXml("<!DOCTYPE rss PUBLIC \"-//Netscape Communications//DTD RSS 0.91//EN\" "
        + "\"http://my.netscape.com/publish/formats/rss-0.91.dtd\"><rss version=\"0.91\"><channel><title>Old</title>"
        + "<item><title>X</title><link>https://old.example.org/x</link></item></channel></rss>");
    assertThat(f.kind()).isEqualTo(Feed.Kind.RSS2);
    assertThat(f.items()).hasSize(1);
  }

  /** Review focus 1: an HTML named entity outside CDATA is not XML; one retry replaces it. */
  @Test
  void htmlEntityOutsideCdataRetried() throws IOException {
    Feed f = parse("entities-rss2.xml");
    assertThat(f.title()).isEqualTo("Journal of Entities – latest"); // nbsp collapsed in the feed title
    assertThat(f.items()).hasSize(2);
    FeedItem i = f.items().get(0);
    assertThat(i.title()).isEqualTo("Café fauna of the Galápagos… a new species of Examplea (AT&T 2026)");
    assertThat(i.abstractHtml()).isEqualTo(
        "Abstract with spaces and a <b>bold</b> word — & an ampersand. Café é. Unknown &foo; entity.");
    // CDATA is not touched by the retry
    assertThat(f.items().get(1).abstractHtml()).isEqualTo("<p>Raw&nbsp;html &eacute; stays as written</p>");
  }

  @Test
  void invalidUtf8IsReadWithReplacement() {
    byte[] head = "<rss version=\"2.0\"><channel><title>T</title><item><title>Caf".getBytes(StandardCharsets.UTF_8);
    byte[] tail = " bar</title></item></channel></rss>".getBytes(StandardCharsets.UTF_8);
    byte[] body = new byte[head.length + 1 + tail.length];
    System.arraycopy(head, 0, body, 0, head.length);
    body[head.length] = (byte) 0xE9; // Latin-1 e acute in a UTF-8 document
    System.arraycopy(tail, 0, body, head.length + 1, tail.length);
    Feed f = FeedParser.parse(body, FEED);
    assertThat(f.items().get(0).title()).startsWith("Caf").endsWith(" bar");
  }

  @Test
  void declaredLatin1IsHonouredOnRetry() {
    byte[] body = ("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?><rss version=\"2.0\"><channel><title>T</title>"
        + "<item><title>Café&nbsp;bar</title></item></channel></rss>").getBytes(StandardCharsets.ISO_8859_1);
    assertThat(FeedParser.parse(body, FEED).items().get(0).title()).isEqualTo("Café bar");
  }

  @Test
  void atMost500ItemsAreParsed() {
    StringBuilder sb = new StringBuilder("<rss version=\"2.0\"><channel><title>Big</title>");
    for (int n = 0; n < 600; n++) sb.append("<item><title>Item ").append(n).append("</title></item>");
    sb.append("</channel></rss>");
    Feed f = parseXml(sb.toString());
    assertThat(f.items()).hasSize(FeedParser.MAX_ITEMS).hasSize(500);
    assertThat(f.items().get(499).title()).isEqualTo("Item 499");
  }

  // ---- field rules ----

  @Test
  void dateOrder() {
    assertThat(oneItem("<pubDate>P</pubDate><dc:date>D</dc:date><prism:coverDate>C</prism:coverDate>"
        + "<prism:publicationDate>U</prism:publicationDate>").date()).isEqualTo("U");
    assertThat(oneItem("<pubDate>P</pubDate><dc:date>D</dc:date><prism:coverDate>C</prism:coverDate>").date()).isEqualTo("D");
    assertThat(oneItem("<pubDate>P</pubDate><prism:coverDate>C</prism:coverDate>").date()).isEqualTo("P");
    assertThat(oneItem("<prism:coverDate>C</prism:coverDate>").date()).isEqualTo("C"); // the cover date only as a last resort
    assertThat(oneItem("<pubDate>P</pubDate><dc:date>D</dc:date>").date()).isEqualTo("D");
    assertThat(oneItem("<pubDate> P </pubDate>").date()).isEqualTo("P");
    assertThat(oneItem("<title>x</title>").date()).isNull();
  }

  @Test
  void authorsFromRssAuthorWithoutEmail() {
    assertThat(oneItem("<author>jane@example.org (Jane Example)</author>").authors()).containsExactly("Jane Example");
    assertThat(oneItem("<author>Jane Example &lt;jane@example.org&gt;</author>").authors()).containsExactly("Jane Example");
    assertThat(oneItem("<author>jane@example.org</author>").authors()).isEmpty();
    assertThat(oneItem("<dc:creator>A; B</dc:creator><dc:creator>  </dc:creator>").authors()).containsExactly("A; B");
  }

  @Test
  void rightsSources() {
    FeedItem i = oneItem("<dc:rights> CC BY </dc:rights><prism:copyright>(c) Press</prism:copyright>"
        + "<cc:license rdf:resource=\"https://creativecommons.org/licenses/by/4.0/\" "
        + "xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"/>"
        + "<atom:link rel=\"license\" href=\"https://example.org/terms\"/><atom:link rel=\"self\" href=\"https://x/y\"/>");
    assertThat(i.rights()).containsExactly("CC BY", "(c) Press", "https://creativecommons.org/licenses/by/4.0/",
        "https://example.org/terms");
    assertThat(oneItem("<cc:license>by-nc</cc:license>").rights()).containsExactly("by-nc");
  }

  @Test
  void doiRules() {
    assertThat(oneItem("<dc:identifier>https://doi.org/10.5555/ABC.1</dc:identifier>").doi()).isEqualTo("10.5555/abc.1");
    assertThat(oneItem("<dc:identifier>info:x</dc:identifier><prism:doi>doi:10.5555/x.2</prism:doi>").doi()).isEqualTo("10.5555/x.2");
    assertThat(oneItem("<link>https://pub.example.org/doi/full/10.5555/x.3/full?af=R</link>").doi()).isEqualTo("10.5555/x.3");
    assertThat(oneItem("<guid isPermaLink=\"false\">10.5555/x.4</guid>").doi()).isEqualTo("10.5555/x.4");
    // a DOI in the text counts only when labelled: an unlabelled one is as likely a cited reference
    assertThat(oneItem("<description>See also 10.5555/cited.5 for details</description>").doi()).isNull();
    assertThat(oneItem("<description>DOI: 10.5555/own.6.</description>").doi()).isEqualTo("10.5555/own.6");
    assertThat(oneItem("<description>&lt;a href=\"https://doi.org/10.5555/own.7\"&gt;x&lt;/a&gt;</description>").doi())
        .isEqualTo("10.5555/own.7");
  }

  @Test
  void issnsFromItemWinOverChannel() {
    FeedItem i = oneItem("<prism:issn>1175-5326</prism:issn><prism:eIssn>1175-5334</prism:eIssn>"
        + "<prism:issn>1175-5326</prism:issn><prism:issn>1234-5678</prism:issn>");
    assertThat(i.issns()).containsExactly("1175-5326", "1175-5334"); // 1234-5678 has a wrong check digit
  }

  @Test
  void pageRangeSplit() {
    FeedItem i = oneItem("<prism:pageRange>193-206</prism:pageRange><prism:issueIdentifier>7</prism:issueIdentifier>");
    assertThat(i.firstPage()).isEqualTo("193");
    assertThat(i.lastPage()).isEqualTo("206");
    assertThat(i.issue()).isEqualTo("7");
  }

  @Test
  void itemWithoutTitleIsStillReturned() {
    FeedItem i = oneItem("<link>https://x.example.org/a</link>");
    assertThat(i.title()).isEmpty();
    assertThat(i.link()).isEqualTo(URI.create("https://x.example.org/a"));
  }

  @Test
  void linksThatAreNotHttpAreDropped() {
    assertThat(oneItem("<link>mailto:x@example.org</link>").link()).isNull();
    assertThat(oneItem("<link>https://x.example.org/a b</link>").link()).isEqualTo(URI.create("https://x.example.org/a%20b"));
    assertThat(oneItem("<link>//cdn.example.org/a</link>").link()).isEqualTo(URI.create("https://cdn.example.org/a"));
  }

  @Test
  void pdfLinksFromEnclosureAndAnchors() {
    FeedItem i = oneItem("<link>https://pub.example.org/a/1/</link>"
        + "<enclosure url=\"/files/a.pdf\" type=\"application/pdf\" length=\"1\"/>"
        + "<enclosure url=\"https://pub.example.org/a.jpg\" type=\"image/jpeg\"/>"
        + "<description>&lt;a href='https://pub.example.org/a/1/download/pdf/'&gt;PDF&lt;/a&gt; "
        + "&lt;a href=\"x.PDF?dl=1\"&gt;again&lt;/a&gt; &lt;a href=\"/other.html\"&gt;no&lt;/a&gt;</description>");
    // an enclosure is relative to the feed, anchors in the text to the item's page
    assertThat(i.pdfLinks()).containsExactly(URI.create("https://feeds.example.org/files/a.pdf"),
        URI.create("https://pub.example.org/a/1/download/pdf/"), URI.create("https://pub.example.org/a/1/x.PDF?dl=1"));
  }

  /** Item text that is garbage for the anchor, DOI and entity scans must not make the parse quadratic. */
  @Test
  void hostileItemTextParsesInLinearTime() {
    for (String unit : List.of("&lt;a ", "&lt;a href=&quot;", "DOI ", "&amp;", "<![CDATA[", ",;", "....")) {
      String hostile = unit.repeat(200_000 / unit.length());
      String cdata = unit.equals("<![CDATA[") ? "<description>" + hostile + "</description>"
          : "<description>" + hostile + "</description><dc:creator>" + hostile + "</dc:creator>"
              + "<link>https://x.example.org/" + hostile.replace("&", "") + "</link><prism:pageRange>"
              + hostile + "</prism:pageRange>";
      assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
        try {
          oneItem(cdata);
        } catch (NotAFeedException expected) {
          // an unterminated CDATA is not well-formed: refused, but quickly
        }
      }, "unit " + unit);
    }
  }

  /** Only a reader error is retried and reported as "not well-formed"; a mapping bug propagates (see FeedParser.parse). */
  @Test
  void malformedXmlIsNotAFeedAndCleanXmlIsNotRetried() {
    assertThatThrownBy(() -> parseXml("<rss><channel><item></channel></rss>")).isInstanceOf(NotAFeedException.class)
        .hasMessageContaining("not well-formed");
    assertThat(parseXml("<rss><channel><title>T</title></channel></rss>").items()).isEmpty();
  }

  @Test
  void undeclaredKnownPrefixesAreDeclaredOnRetry() {
    Feed f = parseXml("<?xml version=\"1.0\"?>\n<!-- hand made -->\n<rss version=\"2.0\"><channel><title>Old CMS</title>"
        + "<item><title>A new species of Examplea</title><link>https://old.example.org/a</link>"
        + "<dc:creator>Jane Example</dc:creator><dc:date>2026-12-01</dc:date>"
        + "<content:encoded><![CDATA[<p>Body text of the abstract.</p>]]></content:encoded>"
        + "<prism:doi>10.5555/old.1</prism:doi><cc:license rdf:resource=\"https://creativecommons.org/licenses/by/4.0/\"/>"
        + "</item></channel></rss>");
    FeedItem i = f.items().get(0);
    assertThat(i.authors()).containsExactly("Jane Example");
    assertThat(i.date()).isEqualTo("2026-12-01");
    assertThat(i.doi()).isEqualTo("10.5555/old.1");
    assertThat(i.abstractHtml()).isEqualTo("<p>Body text of the abstract.</p>");
    assertThat(i.rights()).containsExactly("https://creativecommons.org/licenses/by/4.0/");
    // a root that is empty-element style and one that already declares some of them
    Feed g = parseXml("<rss version=\"2.0\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"><channel><title>T</title>"
        + "<item><dc:creator>A</dc:creator><atom:link rel=\"license\" href=\"https://example.org/l\"/></item></channel></rss>");
    assertThat(g.items().get(0).authors()).containsExactly("A");
    assertThat(g.items().get(0).rights()).containsExactly("https://example.org/l");
    // an unknown prefix stays an error
    assertThatThrownBy(() -> parseXml("<rss><channel><item><zzz:x>1</zzz:x></item></channel></rss>"))
        .isInstanceOf(NotAFeedException.class);
  }

  @Test
  void markupInsideElementsIsKept() {
    FeedItem i = oneItem("<title>A <i>new</i> species of <em>Examplea</em> &amp; friends</title>"
        + "<description><p>x <b>y</b> z</p></description>");
    assertThat(i.title()).isEqualTo("A <i>new</i> species of <em>Examplea</em> &amp; friends");
    assertThat(i.abstractHtml()).isEqualTo("<p>x <b>y</b> z</p>");
  }

  @Test
  void entityTableIsComplete() {
    assertThat(FeedParser.HTML_ENTITIES.get("nbsp")).isEqualTo(160);
    assertThat(FeedParser.HTML_ENTITIES.get("yuml")).isEqualTo(255);
    assertThat(FeedParser.HTML_ENTITIES.get("eacute")).isEqualTo(233);
    assertThat(FeedParser.HTML_ENTITIES.get("ndash")).isEqualTo(8211);
    assertThat(FeedParser.HTML_ENTITIES.get("hellip")).isEqualTo(8230);
    assertThat(FeedParser.HTML_ENTITIES).doesNotContainKeys("amp", "lt", "gt", "quot", "apos");
    assertThat(List.of("nbsp", "ndash", "mdash", "hellip", "lsquo", "rsquo", "ldquo", "rdquo", "eacute", "egrave",
        "aacute", "oacute", "uuml", "ouml", "auml", "szlig", "ccedil", "copy", "reg", "trade", "deg", "micro", "times"))
        .allSatisfy(n -> assertThat(FeedParser.HTML_ENTITIES).containsKey(n));
  }

  @Test
  void channelLinkIsTheSiteNeverTheFeedItself() throws IOException {
    assertThat(parse("pensoft-rss2.xml").link()).hasToString("https://zookeys.pensoft.net/");
    assertThat(parse("ojs-rss1.xml").link()).hasToString("https://journal.example.org/ez");
    // Atom: the alternate link, not self or the feed link (relative to xml:base)
    assertThat(parse("blogger-atom.xml").link()).hasToString("https://blog.example.org/");
    assertThat(parseXml("<rss version=\"2.0\"><channel><title>No link</title></channel></rss>").link()).isNull();
  }
}
