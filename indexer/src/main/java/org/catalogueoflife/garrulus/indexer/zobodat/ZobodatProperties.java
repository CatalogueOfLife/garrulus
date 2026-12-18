package org.catalogueoflife.garrulus.indexer.zobodat;

import java.net.URI;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code garrulus.zobodat.*}: the ZOBODAT route. ZOBODAT (zobodat.at) is an excluded host ({@code
 * garrulus.discovery.feeds.exclude-hosts}) until its consent is settled; this switch lifts the exclusion for that one
 * site and its subdomains, never for another excluded host.
 *
 * @param enabled false (the default) keeps every request to zobodat.at off
 * @param baseUrl the site's address (tests point it at a stub); the series index and the series pages are read below it
 * @param seriesCron the weekly {@code ZOBODAT_SERIES} job (UTC, behind {@code garrulus.harvest.enabled} and the switch);
 *     {@code -} turns the cron off
 */
@ConfigurationProperties("garrulus.zobodat")
public record ZobodatProperties(boolean enabled, String baseUrl, String seriesCron) {

  public static final String DEFAULT_BASE_URL = "https://www.zobodat.at/";
  public static final String DEFAULT_SERIES_CRON = "0 0 3 * * SUN";

  @ConstructorBinding
  public ZobodatProperties(@DefaultValue("false") boolean enabled,
      @DefaultValue(DEFAULT_BASE_URL) String baseUrl, @DefaultValue(DEFAULT_SERIES_CRON) String seriesCron) {
    this.enabled = enabled;
    this.baseUrl = baseUrl;
    this.seriesCron = seriesCron;
  }

  /** The switch alone, the other values as without configuration. */
  public ZobodatProperties(boolean enabled) {
    this(enabled, DEFAULT_BASE_URL, DEFAULT_SERIES_CRON);
  }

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
