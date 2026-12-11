package org.catalogueoflife.garrulus.indexer.service;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * A major external (or local) service of the indexer, see {@link ServiceCatalog}.
 *
 * @param id upper case, used in properties ({@code garrulus.services.<id lower case, _ as ->.hold}) and the API
 * @param name for people
 * @param baseUrl the configured base URL (the first property of the service)
 * @param authorities {@code scheme://host:port}, lower case, the default port filled in ({@link #authority(URI)})
 * @param testUrl the GET request of a test (passive after a hold, or "Test now")
 * @param hold how long the service is held down after it failed
 * @param unknownHostIsOutage a host of the service is one of {@code HarvestOutage.API_HOSTS}: a name that does not
 *     resolve is an outage there (DNS), else a configuration error that marks nothing
 */
public record Service(String id, String name, URI baseUrl, Set<String> authorities, URI testUrl, Duration hold,
    boolean unknownHostIsOutage) {

  public Service {
    authorities = Set.copyOf(authorities);
  }

  /** {@code scheme://host} of an absolute URI with a host, with its port only when it names one. */
  static String origin(URI uri) {
    return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost()
        + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
  }

  /** {@code scheme://host:port} of an absolute http(s) URI, lower case with the default port; null without a host. */
  public static @Nullable String authority(URI uri) {
    String scheme = uri.getScheme();
    String host = uri.getHost();
    if (scheme == null || host == null) return null;
    scheme = scheme.toLowerCase(Locale.ROOT);
    int port = uri.getPort();
    if (port < 0) {
      port = switch (scheme) {
        case "http" -> 80;
        case "https" -> 443;
        default -> -1;
      };
    }
    if (port < 0) return null;
    return scheme + "://" + host.toLowerCase(Locale.ROOT) + ":" + port;
  }
}
