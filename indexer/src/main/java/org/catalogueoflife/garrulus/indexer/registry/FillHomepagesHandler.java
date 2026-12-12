package org.catalogueoflife.garrulus.indexer.registry;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.layer.html.SiteAdapter;
import org.catalogueoflife.garrulus.indexer.link.source.WikidataHomepages;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClassifications;
import org.catalogueoflife.garrulus.indexer.openalex.OpenAlexClient;
import org.catalogueoflife.garrulus.indexer.source.SourceSeeder;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.route.SourceRoute;
import org.catalogueoflife.garrulus.store.route.SourceRouteMapper;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.catalogueoflife.garrulus.store.task.TaskQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code FILL_HOMEPAGES}, payload {@code {"afterId":0,"batch":200}} (both optional; batch at most 1000): fills the homepage
 * of every journal (any tier and state) that has none and none an admin set or emptied, in id order and one batch per
 * task. Per journal the first that answers: OpenAlex's {@code homepage_url} (by the journal's own OpenAlex id, 50 per
 * list call through the budget), Wikidata's official website (by its ISSNs, 50 journals per query, {@link
 * WikidataHomepages}), then its routes ({@link RouteHomepage}, no request). Written with {@code setHomepageIfUnset}, so
 * an admin's homepage, or one written meanwhile, is never replaced. A spent budget, an outage or a held-down service
 * defers the task through the dispatcher and the batch runs again (idempotent); a Wikidata answer other than 429 or 5xx
 * skips Wikidata for the batch (WARN). A full batch enqueues the continuation {@code fill-homepages:<lastId>} at this
 * task's priority and run_after. Started by hand through the admin task endpoint.
 */
@Component
public class FillHomepagesHandler implements TaskHandler {

  public static final String TYPE = "FILL_HOMEPAGES";
  static final int DEFAULT_BATCH = 200;
  static final int MAX_BATCH = 1000;
  private static final int CHUNK = 50;
  private static final Logger LOG = LoggerFactory.getLogger(FillHomepagesHandler.class);

  private final SourceMapper sources;
  private final SourceRouteMapper routes;
  private final OpenAlexClient openalex;
  private final WikidataHomepages wikidata;
  private final Map<String, URI> adapterBases;
  private final TaskQueue queue;

  public FillHomepagesHandler(SourceMapper sources, SourceRouteMapper routes, OpenAlexClient openalex,
      WikidataHomepages wikidata, List<SiteAdapter> adapters, TaskQueue queue) {
    this.sources = sources;
    this.routes = routes;
    this.openalex = openalex;
    this.wikidata = wikidata;
    this.adapterBases = adapters.stream().collect(Collectors.toMap(SiteAdapter::id, SiteAdapter::defaultBase, (a, b) -> a));
    this.queue = queue;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) throws Exception {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    long afterId = p.path("afterId").asLong(0);
    int batch = Math.max(1, Math.min(MAX_BATCH, p.path("batch").asInt(DEFAULT_BATCH)));
    List<Source> list = sources.listWithoutHomepage(afterId, batch);
    Map<Long, Source> open = new LinkedHashMap<>();
    for (Source s : list) open.put(s.id(), s);

    int fromOpenalex = openalex(open);
    int fromWikidata = wikidata(open);
    int fromRoutes = routes(open);
    LOG.info("Homepages after source id {}: {} of {} journals filled ({} OpenAlex, {} Wikidata, {} routes), {} without",
        afterId, fromOpenalex + fromWikidata + fromRoutes, list.size(), fromOpenalex, fromWikidata, fromRoutes, open.size());
    if (list.size() == batch) {
      long last = list.get(list.size() - 1).id();
      queue.enqueue(TYPE, "{\"afterId\":" + last + ",\"batch\":" + batch + "}", task.priority(), "fill-homepages:" + last,
          task.runAfter());
    }
  }

  private int openalex(Map<Long, Source> open) {
    Map<String, Long> byId = new LinkedHashMap<>();
    open.values().stream().filter(s -> s.openalexId() != null).forEach(s -> byId.put(s.openalexId(), s.id()));
    List<String> ids = new ArrayList<>(byId.keySet());
    int n = 0;
    for (int i = 0; i < ids.size(); i += CHUNK) {
      for (JsonNode r : openalex.sourceHomepages(ids.subList(i, Math.min(ids.size(), i + CHUNK)))) {
        Long id = byId.get(OpenAlexClassifications.bareId(r.path("id").asString("")));
        if (id != null && write(id, SourceSeeder.homepage(r.path("homepage_url").asString(null)), open)) n++;
      }
    }
    return n;
  }

  private int wikidata(Map<Long, Source> open) {
    List<Source> withIssn = open.values().stream().filter(s -> s.issns() != null && !s.issns().isEmpty()).toList();
    int n = 0;
    for (int i = 0; i < withIssn.size(); i += CHUNK) {
      Map<Long, List<String>> chunk = withIssn.subList(i, Math.min(withIssn.size(), i + CHUNK)).stream()
          .collect(Collectors.toMap(Source::id, Source::issns, (a, b) -> a, LinkedHashMap::new));
      Map<Long, String> sites;
      try {
        sites = wikidata.lookup(chunk);
      } catch (HttpProblem e) {
        if (e.retryable()) throw e;
        LOG.warn("Wikidata refused the homepages of {} sources from id {}: {}", chunk.size(),
            chunk.keySet().iterator().next(), e.getMessage());
        continue;
      }
      for (Map.Entry<Long, String> e : sites.entrySet()) if (write(e.getKey(), e.getValue(), open)) n++;
    }
    return n;
  }

  private int routes(Map<Long, Source> open) {
    int n = 0;
    for (Long id : new ArrayList<>(open.keySet())) {
      List<SourceRoute> rs = new ArrayList<>(routes.forSource(id));
      rs.sort(java.util.Comparator.comparingInt(r -> switch (r.status()) {
        case "ACTIVE" -> 0;
        case "VERIFIED" -> 1;
        default -> 2;
      }));
      for (SourceRoute r : rs) {
        if (write(id, RouteHomepage.of(r, adapterBases), open)) {
          n++;
          break;
        }
      }
    }
    return n;
  }

  /** Writes the homepage when the journal still has none; true when written (the journal leaves {@code open}). */
  private boolean write(long id, String url, Map<Long, Source> open) {
    if (url == null || !open.containsKey(id)) return false;
    open.remove(id);
    return sources.setHomepageIfUnset(id, url) > 0;
  }
}
