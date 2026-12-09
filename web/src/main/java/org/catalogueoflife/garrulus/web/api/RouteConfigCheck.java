package org.catalogueoflife.garrulus.web.api;

import java.net.URI;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.catalogueoflife.garrulus.store.net.PublicHost;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Checks the URL of an admin route config before it is stored, because the indexer fetches it: {@code base} of an OAI
 * route, {@code site} of a Magtech route and {@code url} of a feed route must be http(s) URLs of a public host ({@link PublicHost}: no local,
 * internal, loopback, link-local or private host, a name must resolve). A name is resolved once, here (an admin-only,
 * synchronous lookup: the only outbound request of the web app). The indexer resolves the name again when it fetches,
 * so a name that changes its address afterwards is not caught.
 */
final class RouteConfigCheck {

  /** The layers an admin may add a route of (the one list; the route and the journal controllers both check it). */
  static final Set<String> LAYERS = Set.of("OAI", "MAGTECH", "EUROPEPMC", "FEED");

  private final PublicHost hosts;

  RouteConfigCheck(PublicHost.Resolver resolver) {
    this.hosts = new PublicHost(resolver);
  }

  /**
   * Why a route of this layer and config cannot be stored, or null: the layer is one of {@link #LAYERS}, the config a
   * JSON object that {@link #problem} accepts. The one validation of {@code POST /api/admin/sources/{id}/routes} and of
   * a route given with a new journal.
   */
  @Nullable String routeProblem(@Nullable String layer, @Nullable JsonNode config) {
    if (layer == null || !LAYERS.contains(layer)) return "layer must be one of " + LAYERS;
    if (config == null || !config.isObject()) return "config must be a JSON object";
    return problem(layer, config);
  }

  /** Why the config cannot be stored, or null. */
  @Nullable String problem(String layer, JsonNode config) {
    String field = switch (layer) {
      case "OAI" -> "base";
      case "MAGTECH" -> "site";
      case "FEED" -> "url";
      default -> null;
    };
    if (field == null) return null;
    JsonNode v = config.path(field);
    if (!v.isString() || v.asString().isBlank()) return "config needs " + field;
    String problem = urlProblem(v.asString());
    if (problem != null) return field + " " + problem;
    if ("OAI".equals(layer) && config.has("sourceFilter") && !config.path("sourceFilter").isNull()) {
      JsonNode f = config.path("sourceFilter");
      String regex = f.isString() ? f.asString().strip() : "";
      if (regex.isEmpty()) return "sourceFilter must be a regular expression";
      if (regex.length() > 200) return "sourceFilter is longer than 200 characters";
      try {
        Pattern.compile(regex);
      } catch (PatternSyntaxException e) {
        return "sourceFilter is not a valid regular expression";
      }
      // JATS records carry no dc:source: the filter would drop every record
      if (config.path("prefix").isString() && "jats".equals(config.path("prefix").asString().strip())) {
        return "sourceFilter needs prefix oai_dc";
      }
    }
    // a feed is the journal's own; "publisher" routes (one feed for many journals) come later
    if ("FEED".equals(layer) && config.has("scope") && !config.path("scope").isNull()
        && !"journal".equals(config.path("scope").asString())) {
      return "publisher-wide feeds come later";
    }
    return null;
  }

  /**
   * Why this URL (a homepage, a route's base) cannot be stored, or null: it must be an http(s) URL of a public host.
   * The wording continues a field name ("is not a URL", "must be an http or https URL", "does not resolve (...)").
   */
  @Nullable String urlProblem(String url) {
    URI uri;
    try {
      uri = new URI(url.strip());
    } catch (Exception e) {
      return "is not a URL";
    }
    return hosts.problem(uri);
  }
}
