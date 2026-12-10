package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

class GroupsTest {

  @Test
  void siblingGroupsSkipEmpty() {
    var doc = Jsoup.parse("<div id=c><h3 class=bje>BJE 1</h3><p> </p><h3>Title one</h3>"
        + "<h3 class=bje>BJE 2</h3><h3>Title two</h3></div>");
    var groups = Groups.siblings(doc.getElementById("c"), e -> e.hasClass("bje"));
    assertThat(groups).hasSize(2);
    assertThat(groups.get(0)).hasSize(2);
    assertThat(groups.get(1)).hasSize(2);
    assertThat(groups.get(0).get(1).text()).isEqualTo("Title one");
    assertThat(groups.get(1).get(0).text()).isEqualTo("BJE 2");
  }

  @Test
  void emptyElementWithLinkIsKept() {
    var doc = Jsoup.parse("<div id=c><h3 class=s>A</h3><p><a href=\"/x\"></a></p></div>");
    var groups = Groups.siblings(doc.getElementById("c"), e -> e.hasClass("s"));
    assertThat(groups).hasSize(1);
    assertThat(groups.get(0)).hasSize(2);
  }

  @Test
  void segmentsSplitAtBr() {
    var doc = Jsoup.parse("<p id=b>First <i>part</i><br>Second <a href=\"/pdf/1.pdf\">PDF</a><br/>Third</p>");
    var segs = Groups.segments(doc.getElementById("b"));
    assertThat(segs).hasSize(3);
    assertThat(Markup.text(segs.get(0))).isEqualTo("First part");
    assertThat(segs.get(1).selectFirst("a[href]").attr("href")).isEqualTo("/pdf/1.pdf");
    assertThat(Markup.italics(segs.get(0))).isEqualTo("First <i>part</i>");
    assertThat(Markup.text(segs.get(2))).isEqualTo("Third");
  }
}
