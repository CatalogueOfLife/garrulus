package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.util.regex.Pattern;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

/** Text and the one markup the pipeline keeps (italics) out of a jsoup element. */
public final class Markup {

  private static final Pattern SPACE = Pattern.compile("[\\s\\u00a0\\u2007\\u202f]+");

  private Markup() {}

  /**
   * The element's content as HTML that keeps only {@code <i>} and {@code <em>} (both written {@code <i>}); every other
   * tag is dropped, its text kept. The text is HTML-escaped ({@code &amp;}, {@code &lt;}, {@code &gt;}), so the
   * {@code <i>} tags are the only markup in the result and it can be parsed as HTML again without changing meaning.
   * Whitespace is collapsed and the result trimmed; a {@code <br>} and the edges of block elements are spaces.
   */
  public static String italics(Element e) {
    var sb = new StringBuilder();
    walk(e, sb, false, true);
    return collapse(sb.toString());
  }

  /** The element's text (entities decoded), whitespace collapsed and trimmed; block elements and {@code <br>} separate words. */
  public static String text(Element e) {
    var sb = new StringBuilder();
    walk(e, sb, false, false);
    return collapse(sb.toString());
  }

  private static void walk(Node parent, StringBuilder sb, boolean inItalic, boolean markup) {
    for (Node n : parent.childNodes()) {
      if (n instanceof TextNode t) {
        sb.append(markup ? escape(t.getWholeText()) : t.getWholeText());
      } else if (n instanceof Element c) {
        String tag = c.normalName();
        if (tag.equals("br")) {
          sb.append(' ');
        } else if (markup && (tag.equals("i") || tag.equals("em")) && !inItalic) {
          int mark = sb.length();
          sb.append("<i>");
          walk(c, sb, true, true);
          if (collapse(sb.substring(mark + 3)).isEmpty()) {
            sb.setLength(mark); // empty italics
          } else {
            sb.append("</i>");
          }
        } else if (!tag.equals("script") && !tag.equals("style")) {
          boolean block = c.isBlock();
          if (block) {
            sb.append(' ');
          }
          walk(c, sb, inItalic, markup);
          if (block) {
            sb.append(' ');
          }
        }
      }
    }
  }

  private static String escape(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  static String collapse(String s) {
    return SPACE.matcher(s).replaceAll(" ").strip();
  }
}
