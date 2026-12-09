package org.catalogueoflife.garrulus.indexer.lookup;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Hosts nothing is fetched from by the site lookup, feed discovery and its templates
 * ({@code garrulus.discovery.feeds.exclude-hosts}, comma-separated, default {@code zobodat.at}): a listed host and its
 * subdomains.
 */
@Component
public class ExcludedHosts {

  private final List<String> hosts;

  @Autowired
  public ExcludedHosts(@Value("${garrulus.discovery.feeds.exclude-hosts:zobodat.at}") String hosts) {
    this.hosts = Arrays.stream(hosts.split(","))
        .map(h -> h.strip().toLowerCase(Locale.ROOT))
        .map(h -> h.startsWith(".") ? h.substring(1) : h)
        .filter(h -> !h.isEmpty())
        .toList();
  }

  public static ExcludedHosts of(String... hosts) {
    return new ExcludedHosts(String.join(",", hosts));
  }

  /** True when the URL's host is a listed host or a subdomain of one; false for a URL without a host. */
  public boolean excluded(@Nullable URI uri) {
    if (uri == null || uri.getHost() == null) return false;
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
    for (String h : hosts) {
      if (host.equals(h) || host.endsWith("." + h)) return true;
    }
    return false;
  }

  public List<String> hosts() {
    return hosts;
  }
}
