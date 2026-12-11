package org.catalogueoflife.garrulus.indexer.link.work;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.cost.BudgetExhaustedException;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.http.ResponseTooLarge;
import org.catalogueoflife.garrulus.indexer.link.IdentifierLookup;
import org.catalogueoflife.garrulus.indexer.link.LinkHttp;
import org.catalogueoflife.garrulus.indexer.link.LinkProperties;
import org.catalogueoflife.garrulus.indexer.link.LinkTarget;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.usage.ApiUsageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Whether Biodiversity PMC (SIBiLS) has the work: {@code /api/fetch?ids=…&col=pmc} for the PMCIDs, then
 * {@code col=medline} for the PMIDs of the works that stayed without. The value is {@code pmc/PMC<n>} (preferred) or
 * {@code medline/<n>}. A full text answer is large (about 1 MB a document) and the API cannot be asked for less, so the
 * lookup is only for works that can have a treatment (acts, or a Plazi/BLR journal), asks small batches and stops at
 * {@code garrulus.links.biodiversitypmc.max-requests-per-day} (default 200, counted in {@code api_usage}): the task
 * is then deferred to the next UTC day without using an attempt. A batch whose answer passes the response cap (one
 * document of more than 50 MB) is asked again one id at a time; those requests are counted as they are sent, even past
 * the cap, and an id whose answer alone passes it is taken as found (an id the collection lacks answers a few bytes).
 */
@Component
public class BiodiversityPmcLookup implements IdentifierLookup {

  public static final String NAME = "biodiversitypmc";
  /** The {@code api_usage} service of the daily request count. */
  static final String SERVICE = "biodiversitypmc";
  private static final Logger LOG = LoggerFactory.getLogger(BiodiversityPmcLookup.class);

  private final PoliteHttp http;
  private final LinkProperties props;
  private final String base;
  private final ApiUsageMapper usage;
  private final Clock clock;
  private final int maxRequestsPerDay;

  public BiodiversityPmcLookup(PoliteHttp http, LinkProperties props, ApiUsageMapper usage, Clock clock,
      @Value("${garrulus.links.biodiversitypmc.base-url:https://biodiversitypmc.sibils.org}") String baseUrl,
      @Value("${garrulus.links.biodiversitypmc.max-requests-per-day:200}") int maxRequestsPerDay) {
    this.http = http;
    this.props = props;
    this.usage = usage;
    this.clock = clock;
    this.maxRequestsPerDay = maxRequestsPerDay;
    this.base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
  }

  @Override public String name() { return NAME; }
  @Override public List<String> schemes() { return List.of(IdScheme.BIODIVERSITY_PMC.code()); }
  @Override public IdScheme.Entity appliesTo() { return IdScheme.Entity.WORK; }
  @Override public boolean enabled() { return props.enabled(NAME); }
  @Override public int order() { return 40; }
  /** Fewer than the 50 a plain id list would allow: PMC documents come with their full text. */
  @Override public int batchSize() { return 10; }

  @Override
  public boolean applies(LinkTarget t) {
    return !t.has(IdScheme.BIODIVERSITY_PMC.code()) && (t.hasActs() || t.plaziOrBlrJournal())
        && (t.has(IdScheme.PMCID.code()) || t.has(IdScheme.PMID.code()));
  }

  @Override
  public Map<Long, List<Identifier>> lookup(List<LinkTarget> batch) {
    List<LinkTarget> withPmc = batch.stream().filter(t -> t.has(IdScheme.PMCID.code())).toList();
    boolean anyPmid = batch.stream().anyMatch(t -> t.has(IdScheme.PMID.code()));
    // the requests this batch may send are reserved before the first one: a cap reached half way would discard what
    // was downloaded already. Reserved requests that are not sent are given back.
    int reserved = (withPmc.isEmpty() ? 0 : 1) + (anyPmid ? 1 : 0);
    LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
    if (reserved == 0) return Map.of();
    if (usage.reserve(SERVICE, today, reserved) > maxRequestsPerDay) {
      usage.reserve(SERVICE, today, -reserved);
      Instant retry = today.plusDays(1).atTime(LocalTime.of(0, 5)).toInstant(ZoneOffset.UTC);
      throw new BudgetExhaustedException(SERVICE, retry);
    }
    int unsent = reserved;
    try {
      Map<Long, List<Identifier>> out = new HashMap<>();
      Set<String> pmc = Set.of();
      if (!withPmc.isEmpty()) {
        unsent--; // counted from the send on, whether it succeeds or not
        pmc = fetch("pmc", today, withPmc.stream().map(t -> t.first(IdScheme.PMCID.code())).toList());
      }
      for (LinkTarget t : withPmc) {
        String id = t.first(IdScheme.PMCID.code()).toUpperCase(Locale.ROOT);
        if (pmc.contains(id)) out.put(t.id(), List.of(new Identifier(IdScheme.BIODIVERSITY_PMC.code(), "pmc/" + id)));
      }
      List<LinkTarget> withPmid = batch.stream().filter(t -> !out.containsKey(t.id()) && t.has(IdScheme.PMID.code()))
          .toList();
      if (!withPmid.isEmpty()) {
        unsent--;
        Set<String> medline = fetch("medline", today, withPmid.stream().map(t -> t.first(IdScheme.PMID.code())).toList());
        for (LinkTarget t : withPmid) {
          String id = t.first(IdScheme.PMID.code());
          if (medline.contains(id)) out.put(t.id(), List.of(new Identifier(IdScheme.BIODIVERSITY_PMC.code(), "medline/" + id)));
        }
      }
      return out;
    } finally {
      if (unsent > 0) usage.reserve(SERVICE, today, -unsent);
    }
  }

  /**
   * The {@code _id}s of the documents the collection has among the ids. An answer over the response cap is asked again
   * one id at a time (each request counted as it is sent); a single id's answer over the cap holds that document.
   */
  private Set<String> fetch(String collection, LocalDate today, List<String> ids) {
    try {
      return fetch(collection, ids);
    } catch (ResponseTooLarge e) {
      if (ids.size() == 1) return oversized(collection, ids.getFirst());
      LOG.info("Biodiversity PMC {} answered more than the response cap for {} ids: asking one at a time", collection,
          ids.size());
      Set<String> found = new HashSet<>();
      for (String id : ids) {
        usage.reserve(SERVICE, today, 1);
        try {
          found.addAll(fetch(collection, List.of(id)));
        } catch (ResponseTooLarge single) {
          found.addAll(oversized(collection, id));
        }
      }
      return found;
    }
  }

  private static Set<String> oversized(String collection, String id) {
    LOG.warn("Biodiversity PMC {} answered more than the response cap for {} alone: taken as found", collection, id);
    return Set.of(normalised(collection, id));
  }

  private static String normalised(String collection, String id) {
    String upper = id.toUpperCase(Locale.ROOT);
    return !collection.equals("pmc") ? id : upper.startsWith("PMC") ? upper : "PMC" + id;
  }

  private Set<String> fetch(String collection, List<String> ids) {
    Set<String> found = new HashSet<>();
    if (ids.isEmpty()) return found;
    URI uri = URI.create(base + "/api/fetch?ids=" + String.join(",", ids.stream().map(LinkHttp::enc).toList())
        + "&col=" + collection);
    JsonNode root = LinkHttp.json(http, uri, "application/json", "Biodiversity PMC");
    if (!root.path("success").asBoolean(true)) {
      LOG.warn("Biodiversity PMC {} answered an error: {}", collection, root.path("error").asString(""));
      return found;
    }
    for (JsonNode a : root.path("sibils_article_set")) {
      String id = a.path("_id").asString("").strip();
      if (id.isEmpty()) continue;
      found.add(normalised(collection, id));
    }
    return found;
  }
}
