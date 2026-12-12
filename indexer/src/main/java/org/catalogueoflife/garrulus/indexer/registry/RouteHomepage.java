package org.catalogueoflife.garrulus.indexer.registry;

import java.net.URI;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.source.SourceSeeder;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * A journal's homepage read from one of its harvest routes, without a request: a Magtech route's {@code site}, an HTML
 * route's {@code base} (else its adapter's default), the journal of an OJS OAI base ({@code …/index.php/<journal>/oai})
 * or of an OJS feed ({@code …/index.php/<journal>/gateway/plugin/…}). OJS's site-wide context {@code index} is no
 * journal. A BROKEN route gives nothing.
 */
public final class RouteHomepage {

  private static final Pattern OJS_OAI = Pattern.compile("(?i)^(https?://.+/index\\.php/([^/?#]+))/oai/?$");
  private static final Pattern OJS_FEED = Pattern.compile("(?i)^(https?://.+/index\\.php/([^/?#]+))/gateway/plugin/.*$");

  private RouteHomepage() {
  }

  public static @Nullable String of(SourceRoute r, Map<String, URI> adapterBases) {
    if ("BROKEN".equals(r.status())) return null;
    JsonNode c;
    try {
      c = FinderJson.mapper().readTree(r.config() == null ? "{}" : r.config());
    } catch (RuntimeException e) {
      return null;
    }
    return switch (r.layer()) {
      case "MAGTECH" -> SourceSeeder.homepage(text(c, "site"));
      case "HTML" -> {
        String base = text(c, "base");
        URI d = adapterBases.get(text(c, "adapter"));
        yield SourceSeeder.homepage(base != null ? base : d == null ? null : d.toString());
      }
      case "OAI" -> ojs(OJS_OAI, text(c, "base"));
      case "FEED" -> ojs(OJS_FEED, text(c, "url"));
      default -> null;
    };
  }

  private static @Nullable String ojs(Pattern p, @Nullable String url) {
    if (url == null) return null;
    Matcher m = p.matcher(url.strip());
    if (!m.matches() || m.group(2).equalsIgnoreCase("index")) return null;
    return SourceSeeder.homepage(m.group(1));
  }

  private static @Nullable String text(JsonNode c, String field) {
    JsonNode v = c.path(field);
    return v.isString() && !v.asString().isBlank() ? v.asString().strip() : null;
  }
}
