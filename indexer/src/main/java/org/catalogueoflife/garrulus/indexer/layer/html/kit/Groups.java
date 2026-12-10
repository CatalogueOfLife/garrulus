package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.parser.Tag;

/** Grouping of flat markup: sibling runs that belong together and text lines separated by {@code <br>}. */
public final class Groups {

  private Groups() {}

  /**
   * Splits the container's children into groups, each from a start element up to (not including) the next one. Empty
   * elements (no text, no link) are skipped everywhere, so they neither start a group nor sit inside one; children
   * before the first start element belong to no group.
   */
  public static List<List<Element>> siblings(Element container, Predicate<Element> start) {
    List<List<Element>> groups = new ArrayList<>();
    List<Element> current = null;
    for (Element c : container.children()) {
      if (isEmpty(c)) {
        continue;
      }
      if (start.test(c)) {
        current = new ArrayList<>();
        groups.add(current);
      }
      if (current != null) {
        current.add(c);
      }
    }
    return groups;
  }

  /**
   * The block's child nodes split at {@code <br>}; each part is copied into a new {@code <span>} (the page is not
   * changed) so selectors and {@link Markup} work on it. A part with no text and no element is dropped (a trailing or
   * doubled {@code <br>}).
   */
  public static List<Element> segments(Element block) {
    List<Element> out = new ArrayList<>();
    Element span = newSpan(block);
    for (Node n : block.childNodes()) {
      if (n instanceof Element e && e.normalName().equals("br")) {
        flush(span, out);
        span = newSpan(block);
      } else {
        span.appendChild(n.clone());
      }
    }
    flush(span, out);
    return out;
  }

  private static Element newSpan(Element block) {
    return new Element(Tag.valueOf("span"), block.baseUri());
  }

  private static void flush(Element span, List<Element> out) {
    if (!Markup.text(span).isEmpty() || !span.children().isEmpty()) {
      out.add(span);
    }
  }

  private static boolean isEmpty(Element e) {
    return Markup.text(e).isEmpty() && e.selectFirst("a[href]") == null && !e.is("a[href]");
  }
}
