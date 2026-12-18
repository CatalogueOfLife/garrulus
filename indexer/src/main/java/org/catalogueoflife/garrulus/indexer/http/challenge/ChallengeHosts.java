package org.catalogueoflife.garrulus.indexer.http.challenge;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The hosts whose owner has agreed in writing that Garrulus answers their bot challenge ({@code
 * garrulus.http.challenge-hosts}, empty by default): each entry covers the host and its subdomains. Only these hosts
 * ever get the solver or a cookie; the challenge page of any other host stays a refusal (ADR-0014, amendment).
 */
public final class ChallengeHosts {

  public static final ChallengeHosts NONE = new ChallengeHosts(Set.of());

  private final Set<String> hosts;

  private ChallengeHosts(Set<String> hosts) {
    this.hosts = hosts;
  }

  /** {@code host,host,...}; blank entries skipped, case and a leading {@code .} or {@code *.} ignored. */
  public static ChallengeHosts parse(@Nullable String spec) {
    if (spec == null || spec.isBlank()) return NONE;
    Set<String> hosts = new LinkedHashSet<>();
    for (String entry : spec.split(",")) {
      String h = entry.strip().toLowerCase(Locale.ROOT);
      if (h.startsWith("*.")) h = h.substring(2);
      if (h.startsWith(".")) h = h.substring(1);
      if (!h.isEmpty()) hosts.add(h);
    }
    return hosts.isEmpty() ? NONE : new ChallengeHosts(Set.copyOf(hosts));
  }

  public boolean isEmpty() {
    return hosts.isEmpty();
  }

  /** True when the URL's host is a listed host or a subdomain of one. */
  public boolean consented(@Nullable URI uri) {
    return entryFor(uri) != null;
  }

  /** The listed host that covers the URL's host (the key of its cookies), or null. */
  public @Nullable String entryFor(@Nullable URI uri) {
    if (uri == null || uri.getHost() == null || hosts.isEmpty()) return null;
    String h = uri.getHost().toLowerCase(Locale.ROOT);
    String best = null;
    for (String e : hosts) {
      if ((h.equals(e) || h.endsWith("." + e)) && (best == null || e.length() > best.length())) best = e;
    }
    return best;
  }

  @Override
  public String toString() {
    return String.join(",", hosts);
  }
}
