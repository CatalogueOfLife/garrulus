package org.catalogueoflife.garrulus.indexer.zobodat;

import java.net.URI;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code garrulus.zobodat.*}: the ZOBODAT route. ZOBODAT (zobodat.at) is an excluded host ({@code
 * garrulus.discovery.feeds.exclude-hosts}) until its consent is settled; this switch lifts the exclusion for that one
 * site and its subdomains, never for another excluded host.
 *
 * @param enabled false (the default) keeps every request to zobodat.at off
 */
@ConfigurationProperties("garrulus.zobodat")
public record ZobodatProperties(@DefaultValue("false") boolean enabled) {

  /** The host the switch is about; its subdomains are covered too. */
  public static final String HOST = "zobodat.at";

  /** The switch off, as without any configuration. */
  public static final ZobodatProperties OFF = new ZobodatProperties(false);

  /** True when {@code uri} is on zobodat.at or a subdomain, whatever the switch. */
  public static boolean isZobodat(@Nullable URI uri) {
    if (uri == null || uri.getHost() == null) return false;
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
    return host.equals(HOST) || host.endsWith("." + HOST);
  }

  /** True when the switch is on and {@code uri} is on zobodat.at or a subdomain: an exclusion does not apply to it. */
  public boolean lifts(@Nullable URI uri) {
    return enabled && isZobodat(uri);
  }
}
