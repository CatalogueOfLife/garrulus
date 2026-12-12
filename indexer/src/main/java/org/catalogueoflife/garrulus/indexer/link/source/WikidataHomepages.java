package org.catalogueoflife.garrulus.indexer.link.source;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.indexer.link.LinkHttp;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Journals' websites from Wikidata (P856 of the item that carries one of the journal's ISSNs, P236 or P7363): one SPARQL
 * request for up to 50 journals. As in {@link WikidataSourceLookup}, a journal whose ISSNs match two items, or an item
 * that matches two journals of the request, gives nothing; of several websites of one item the smallest usable one
 * ({@link WikidataSites#pick}).
 */
@Component
public class WikidataHomepages {

  static final int BATCH = 50;
  private static final String ENTITY = "http://www.wikidata.org/entity/";

  private final PoliteHttp http;
  private final String endpoint;

  public WikidataHomepages(PoliteHttp http,
      @Value("${garrulus.links.wikidata.base-url:https://query.wikidata.org/sparql}") String endpoint) {
    this.http = http;
    this.endpoint = LinkHttp.trimSlash(endpoint);
  }

  /** Source id to its website, for the sources (at most 50, by id with their ISSNs) Wikidata gives one. */
  public Map<Long, String> lookup(Map<Long, List<String>> issnsBySource) {
    if (issnsBySource.size() > BATCH) throw new IllegalArgumentException("at most " + BATCH + " journals");
    Map<String, List<Long>> byIssn = new LinkedHashMap<>();
    issnsBySource.forEach((id, issns) -> issns.stream().map(Issn::normalise).filter(Objects::nonNull).distinct()
        .forEach(i -> byIssn.computeIfAbsent(i, k -> new ArrayList<>()).add(id)));
    if (byIssn.isEmpty()) return Map.of();
    StringBuilder values = new StringBuilder();
    for (String i : byIssn.keySet()) values.append('"').append(i).append("\" ");
    String sparql = "SELECT ?issn ?item ?site WHERE { VALUES ?issn { " + values
        + "} ?item wdt:P236|wdt:P7363 ?issn . OPTIONAL { ?item wdt:P856 ?site } }";
    JsonNode root = LinkHttp.json(http, URI.create(endpoint + "?query=" + LinkHttp.enc(sparql)),
        "application/sparql-results+json", "Wikidata");
    Map<String, Set<String>> sites = new HashMap<>();
    Map<Long, Set<String>> itemsOf = new HashMap<>();
    Map<String, Set<Long>> sourcesOf = new HashMap<>();
    for (JsonNode b : root.path("results").path("bindings")) {
      String issn = Issn.normalise(b.path("issn").path("value").asString(""));
      String item = b.path("item").path("value").asString("");
      if (issn == null || !item.startsWith(ENTITY) || !byIssn.containsKey(issn)) continue;
      String qid = item.substring(ENTITY.length());
      Set<String> s = sites.computeIfAbsent(qid, k -> new LinkedHashSet<>());
      String site = b.path("site").path("value").asString("");
      if (!site.isBlank()) s.add(site);
      for (Long id : byIssn.get(issn)) {
        itemsOf.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(qid);
        sourcesOf.computeIfAbsent(qid, k -> new LinkedHashSet<>()).add(id);
      }
    }
    Map<Long, String> out = new HashMap<>();
    itemsOf.forEach((id, items) -> {
      if (items.size() != 1) return;
      String qid = items.iterator().next();
      if (sourcesOf.get(qid).size() != 1) return;
      String site = WikidataSites.pick(sites.get(qid));
      if (site != null) out.put(id, site);
    });
    return out;
  }
}
