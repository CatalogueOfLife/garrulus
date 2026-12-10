package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Pulls a JSON value that a page assigns in an inline script. */
public final class InlineJson {

  private InlineJson() {}

  /** Group 1 of the pattern's first match parsed as JSON; null when the pattern does not match or the text is no JSON. */
  public static @Nullable JsonNode find(@Nullable String html, Pattern p) {
    if (html == null) {
      return null;
    }
    Matcher m = p.matcher(html);
    if (!m.find()) {
      return null;
    }
    try {
      JsonNode n = FinderJson.mapper().readTree(m.group(1));
      return n == null || n.isMissingNode() ? null : n;
    } catch (JacksonException e) {
      return null;
    }
  }
}
