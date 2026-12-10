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
   * tag is dropped, its text kept. Entities are decoded (so a literal {@code <} or {@code &} in the text comes out
   * as is), whitespace collapsed and the result trimmed. A {@code <br>} is a space.
   */
  public static String italics(Element e) {
    var sb = new StringBuilder();
    walk(e, sb, false);
    return collapse(sb.toString());
  }

  /** The element's text, whitespace collapsed and trimmed. */
  public static String text(Element e) {
    return collapse(e.wholeText());
  }

  private static void walk(Node parent, StringBuilder sb, boolean inItalic) {
    for (Node n : parent.childNodes()) {
      if (n instanceof TextNode t) {
        sb.append(t.getWholeText());
      } else if (n instanceof Element c) {
        String tag = c.normalName();
        if (tag.equals("br")) {
          sb.append(' ');
        } else if ((tag.equals("i") || tag.equals("em")) && !inItalic) {
          int mark = sb.length();
          sb.append("<i>");
          walk(c, sb, true);
          if (collapse(sb.substring(mark + 3)).isEmpty()) {
            sb.setLength(mark); // empty italics
          } else {
            sb.append("</i>");
          }
        } else if (!tag.equals("script") && !tag.equals("style")) {
          walk(c, sb, inItalic);
        }
      }
    }
  }

  static String collapse(String s) {
    return SPACE.matcher(s).replaceAll(" ").strip();
  }
}
