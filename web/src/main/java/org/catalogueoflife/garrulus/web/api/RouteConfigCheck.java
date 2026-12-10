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
  static final Set<String> LAYERS = Set.of("OAI", "MAGTECH", "EUROPEPMC", "FEED", "ZENODO", "DATACITE", "JSTAGE",
      "HTML");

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
    String problem = problem(layer, config);
    if (problem == null && isPublisherFeed(layer, config)) return PUBLISHER_FEED_HAS_NO_JOURNAL;
    return problem;
  }

  /** Why a journal's route cannot be a publisher feed, said where a route is added to a journal. */
  static final String PUBLISHER_FEED_HAS_NO_JOURNAL =
      "a publisher feed belongs to no journal: add it on the Routes tab";

  /**
   * Why this layer and config cannot be stored as a publisher feed (a {@code FEED} route of scope {@code multi} that
   * belongs to no journal), or null: the layer is {@code FEED}, the scope {@code multi} and the config as
   * {@link #problem} accepts it.
   */
  @Nullable String publisherFeedProblem(@Nullable String layer, @Nullable JsonNode config) {
    if (!"FEED".equals(layer)) return "a publisher feed is a FEED route";
    if (config == null || !config.isObject()) return "config must be a JSON object";
    if (!"multi".equals(scope(config))) return "a publisher feed has scope multi";
    return problem(layer, config);
  }

  /** True for a {@code FEED} config whose scope is {@code multi}. */
  static boolean isPublisherFeed(String layer, JsonNode config) {
    return "FEED".equals(layer) && "multi".equals(scope(config));
  }

  /** The stripped {@code scope} of a feed config; null when missing, null or blank (a journal's feed). */
  private static @Nullable String scope(JsonNode config) {
    JsonNode v = config.path("scope");
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.asString().strip();
    return s.isEmpty() ? null : s;
  }

  /** Why the config cannot be stored, or null. */
  @Nullable String problem(String layer, JsonNode config) {
    switch (layer) {
      // no URL in these configs: nothing to resolve, only the rules the indexer's layers apply themselves
      case "ZENODO": return zenodoProblem(config);
      case "DATACITE": return dataciteProblem(config);
      case "JSTAGE": return jstageProblem(config);
      case "HTML": return htmlProblem(config);
      default: break;
    }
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
    // a feed is a journal's own ("journal", also when blank) or a publisher's ("multi"); the indexer's VerifyRouteHandler
    // and FeedLayer read the scope the same way
    if ("FEED".equals(layer)) {
      String scope = scope(config);
      if (scope != null && !"journal".equals(scope) && !"multi".equals(scope)) return "unknown feed scope: " + scope;
    }
    return null;
  }

  // The rules below are the indexer's own (ZenodoClient.validCommunity, DataCiteLayer.problem and DataCiteClient,
  // JStageClient.validCdjournal), so that an accepted route is never broken by VERIFY_ROUTE for its shape.
  private static final Pattern COMMUNITY = Pattern.compile("[a-z0-9_-]+");
  private static final Pattern PREFIX = Pattern.compile("10\\.\\d{4,9}");
  private static final Pattern CLIENT = Pattern.compile("[a-z0-9][a-z0-9.-]{0,99}");
  private static final Pattern HOST = Pattern.compile("[a-z0-9-]+(?:\\.[a-z0-9-]+)+");
  private static final Pattern CDJOURNAL = Pattern.compile("[a-z0-9]{1,64}");
  private static final int MAX_JOURNAL_TITLE = 200;
  /** The ids of the indexer's site adapters, which web cannot know: only their form is checked here. */
  private static final Pattern ADAPTER = Pattern.compile("[a-z0-9][a-z0-9-]{1,39}");

  /** The stripped text of a config value, or null when it is missing, null or blank; a non-text value is its own problem. */
  private static @Nullable String text(JsonNode config, String field) {
    JsonNode v = config.path(field);
    if (v.isMissingNode() || v.isNull()) return null;
    String s = v.isValueNode() ? v.asString().strip() : "\u0000";
    return s.isEmpty() ? null : s;
  }

  private static @Nullable String zenodoProblem(JsonNode config) {
    String community = text(config, "community");
    String title = text(config, "journalTitle");
    if (community == null && title == null) return "config needs community or journalTitle";
    if (community != null && !COMMUNITY.matcher(community).matches()) {
      return "community must be a Zenodo community slug (lower-case letters, digits, - and _)";
    }
    if (title != null && (title.length() > MAX_JOURNAL_TITLE || title.indexOf('\u0000') >= 0)) {
      return "journalTitle must be a journal title of at most " + MAX_JOURNAL_TITLE + " characters";
    }
    return null;
  }

  private static @Nullable String dataciteProblem(JsonNode config) {
    String prefix = text(config, "prefix");
    String client = text(config, "client");
    if (prefix == null && client == null) return "config needs prefix or client";
    if (prefix != null && client != null) return "config needs only one of prefix and client";
    if (prefix != null && !PREFIX.matcher(prefix).matches()) return "prefix must be a DOI prefix such as 10.48716";
    if (client != null && !CLIENT.matcher(client).matches()) {
      return "client must be a DataCite client id such as shf.croaa";
    }
    JsonNode types = config.path("types");
    if (!types.isMissingNode() && !types.isNull()) {
      if (!types.isArray()) return "types must be an array of strings";
      for (JsonNode t : types) if (!t.isString()) return "types must be an array of strings";
    }
    String urlHost = text(config, "urlHost");
    if (urlHost != null && !HOST.matcher(urlHost).matches()) {
      return "urlHost must be a host name such as klapalekiana.cz";
    }
    return null;
  }

  private static @Nullable String jstageProblem(JsonNode config) {
    String code = text(config, "cdjournal");
    if (code == null) return "config needs cdjournal";
    if (!CDJOURNAL.matcher(code).matches()) {
      return "cdjournal must be a J-STAGE journal code (lower-case letters and digits)";
    }
    return null;
  }

  /**
   * An HTML route names its site adapter (the indexer knows the ids; a wrong one fails the route's verification) and
   * may name a {@code base}: the site's address, an http(s) URL of a public host like any other route URL.
   */
  private @Nullable String htmlProblem(JsonNode config) {
    String adapter = text(config, "adapter");
    if (adapter == null) return "config needs adapter";
    if (!ADAPTER.matcher(adapter).matches()) {
      return "adapter must be a site adapter id (lower-case letters, digits and -, 2 to 40 characters)";
    }
    JsonNode base = config.path("base");
    if (base.isMissingNode() || base.isNull()) return null;
    if (!base.isString() || base.asString().isBlank()) return "base must be a URL";
    String problem = urlProblem(base.asString());
    return problem == null ? null : "base " + problem;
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
