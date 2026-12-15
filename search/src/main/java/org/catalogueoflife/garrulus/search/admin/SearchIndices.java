package org.catalogueoflife.garrulus.search.admin;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Bytes;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.HealthStatus;
import co.elastic.clients.elasticsearch.cat.allocation.AllocationRecord;
import co.elastic.clients.elasticsearch.cluster.GetClusterSettingsResponse;
import co.elastic.clients.elasticsearch.indices.GetAliasResponse;
import co.elastic.clients.elasticsearch.indices.GetIndexResponse;
import co.elastic.clients.elasticsearch.indices.stats.IndicesStats;
import co.elastic.clients.json.JsonData;
import java.io.IOException;
import java.io.StringReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchSchema;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Administration of the works indices under one prefix: create, list, delete, move the alias, settings, health,
 * sizes, and the disk figures of the data nodes. Not a Spring bean: the indexer builds it on its {@code bulkClient}
 * (long socket timeout), web on the {@code searchClient}.
 *
 * <p>Every method refuses a name outside the prefix ({@link SearchSchema#ours}, so never {@code clbprod} and never a
 * wildcard) with an {@link IllegalArgumentException} before it sends anything. Elasticsearch failing (unreachable, a
 * timeout, a 5xx) is a {@link SearchUnavailableException}; a request Elasticsearch rejects (4xx) stays the client's
 * {@link ElasticsearchException}.
 */
public class SearchIndices {

  /** One cluster-health wait; below any socket timeout the clients are built with. */
  static final Duration HEALTH_WAIT = Duration.ofSeconds(20);

  private static final String LOW_WATERMARK = "cluster.routing.allocation.disk.watermark.low";
  private static final String DEFAULT_LOW_WATERMARK = "85%";

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final ElasticsearchClient client;
  private final String prefix;

  /** @throws IllegalArgumentException for a blank prefix or one that is not a plain name */
  public SearchIndices(ElasticsearchClient client, String prefix) {
    if (!SearchSchema.plainPrefix(prefix)) throw new IllegalArgumentException("not a plain index prefix: " + prefix);
    this.client = client;
    this.prefix = prefix;
  }

  /** Elasticsearch work that may fail with an IO error. */
  @FunctionalInterface
  private interface Call<T> {
    T run() throws IOException;
  }

  private <T> T call(String what, Call<T> call) {
    try {
      return call.run();
    } catch (ElasticsearchException e) {
      if (e.status() >= 500) throw new SearchUnavailableException(what + " failed: " + e.getMessage(), e);
      throw e;
    } catch (IOException e) {
      throw new SearchUnavailableException(what + " failed: " + e.getMessage(), e);
    }
  }

  private String checked(String name) {
    if (!SearchSchema.ours(prefix, name)) {
      throw new IllegalArgumentException("not an index or alias of this installation (prefix " + prefix + "-): " + name);
    }
    return name;
  }

  /**
   * Creates an index from {@code works-index.json} with {@code shards} primaries, no replicas and refresh off (the
   * state a bulk build wants), then applies {@code settingsOverride} on top; its keys are setting names such as {@code
   * index.mapping.nested_objects.limit}.
   */
  public void create(String name, int shards, Map<String, Object> settingsOverride) {
    checked(name);
    String body = definition(shards, settingsOverride);
    call("creating " + name, () -> client.indices().create(c -> c.index(name).withJson(new StringReader(body))));
  }

  static String definition(int shards, Map<String, Object> settingsOverride) {
    ObjectNode root;
    try (var in = SearchSchema.indexDefinition()) {
      root = (ObjectNode) JSON.readTree(in);
    } catch (IOException e) {
      throw new IllegalStateException("works-index.json cannot be read", e);
    }
    ObjectNode settings = object(root, "settings");
    ObjectNode index = object(settings, "index");
    index.put("number_of_shards", shards);
    index.put("number_of_replicas", 0);
    index.put("refresh_interval", "-1");
    for (var e : settingsOverride.entrySet()) {
      String[] path = e.getKey().split("\\.");
      ObjectNode at = settings;
      for (int i = 0; i < path.length - 1; i++) at = object(at, path[i]);
      at.set(path[path.length - 1], JSON.valueToTree(e.getValue()));
    }
    return root.toString();
  }

  private static ObjectNode object(ObjectNode parent, String field) {
    JsonNode existing = parent.get(field);
    if (existing instanceof ObjectNode o) return o;
    return parent.putObject(field);
  }

  /** Deletes an index; one that is already gone is no error. */
  public void delete(String name) {
    checked(name);
    call("deleting " + name, () -> client.indices().delete(d -> d.index(name).ignoreUnavailable(true)));
  }

  /** The indices under the prefix (an alias is not one), sorted by name. */
  public List<String> list() {
    GetIndexResponse found = call("listing the indices", () -> client.indices()
        .get(g -> g.index(prefix + "-*").ignoreUnavailable(true).allowNoIndices(true)));
    List<String> names = new ArrayList<>();
    for (String name : found.indices().keySet()) {
      if (SearchSchema.ours(prefix, name)) names.add(name);
    }
    names.sort(null);
    return names;
  }

  /** The index an alias points to, null when the alias does not exist. */
  public @Nullable String aliasTarget(String alias) {
    checked(alias);
    GetAliasResponse found;
    try {
      found = call("reading the alias " + alias, () -> client.indices().getAlias(g -> g.name(alias)));
    } catch (ElasticsearchException e) {
      if (e.status() == 404) return null;
      throw e;
    }
    List<String> targets = new ArrayList<>(found.aliases().keySet());
    if (targets.isEmpty()) return null;
    if (targets.size() > 1) {
      targets.sort(null);
      throw new IllegalStateException("alias " + alias + " points to several indices: " + targets);
    }
    return targets.getFirst();
  }

  /**
   * Points {@code alias} to {@code to} (and away from {@code from}, when given) in one {@code _aliases} request, so a
   * reader sees the alias on the old index or on the new one, never on none or on both.
   */
  public void moveAlias(String alias, @Nullable String from, String to) {
    checked(alias);
    if (from != null) checked(from);
    checked(to);
    call("moving the alias " + alias, () -> client.indices().updateAliases(u -> {
      if (from != null) u.actions(a -> a.remove(r -> r.index(from).alias(alias)));
      u.actions(a -> a.add(r -> r.index(to).alias(alias)));
      return u;
    }));
  }

  public void setReplicas(String name, int replicas) {
    checked(name);
    call("setting the replicas of " + name, () -> client.indices()
        .putSettings(s -> s.index(name).settings(i -> i.numberOfReplicas(Integer.toString(replicas)))));
  }

  /** The refresh interval, {@code "1s"} or {@code "-1"} (off). */
  public void setRefresh(String name, String interval) {
    checked(name);
    call("setting the refresh of " + name, () -> client.indices()
        .putSettings(s -> s.index(name).settings(i -> i.refreshInterval(t -> t.time(interval)))));
  }

  public void refresh(String name) {
    checked(name);
    call("refreshing " + name, () -> client.indices().refresh(r -> r.index(name)));
  }

  /**
   * Waits until the index is green (all primaries and replicas allocated). Loops waits of at most 20 s, so no single
   * call outlasts the client's socket timeout.
   *
   * @throws SearchUnavailableException when the index is not green by the deadline: Elasticsearch could not get it
   *     there, which the caller treats like any other outage and retries later
   */
  public void waitGreen(String name, Duration timeout) {
    checked(name);
    long deadline = System.nanoTime() + timeout.toNanos();
    while (true) {
      long left = deadline - System.nanoTime();
      long wait = Math.max(1, Math.min(HEALTH_WAIT.toMillis(), left / 1_000_000));
      var health = call("waiting for " + name, () -> client.cluster()
          .health(h -> h.index(name).waitForStatus(HealthStatus.Green).timeout(t -> t.time(wait + "ms"))));
      if (!health.timedOut() && health.status() == HealthStatus.Green) return;
      if (System.nanoTime() >= deadline) {
        throw new SearchUnavailableException("index " + name + " is not green after " + timeout.toSeconds() + " s ("
            + health.status() + ", " + health.unassignedShards() + " unassigned, " + health.initializingShards()
            + " initializing)");
      }
    }
  }

  public IndexStats stats(String name) {
    checked(name);
    IndicesStats all = call("reading the stats of " + name, () -> client.indices().stats(s -> s.index(name)).all());
    return new IndexStats(all.primaries().docs() == null ? 0 : all.primaries().docs().count(),
        all.primaries().store() == null ? 0 : all.primaries().store().sizeInBytes(),
        all.total().store() == null ? 0 : all.total().store().sizeInBytes());
  }

  /** The number of documents of the index: for the works index its works (nested name documents are not counted). */
  public long count(String name) {
    checked(name);
    return call("counting " + name, () -> client.count(c -> c.index(name)).count());
  }

  /** The disks of the nodes that hold shards, in bytes. */
  public List<NodeDisk> nodeDisks() {
    List<AllocationRecord> records = call("reading the node disks", () -> client.cat()
        .allocation(a -> a.bytes(Bytes.Bytes)).allocations());
    List<NodeDisk> disks = new ArrayList<>();
    for (AllocationRecord r : records) {
      // the UNASSIGNED row has no disk; a node without shards is no data node of ours
      if (r.node() == null || r.diskTotal() == null || r.diskUsed() == null || r.diskAvail() == null) continue;
      int shards = r.shards() == null ? 0 : Integer.parseInt(r.shards().trim());
      if (shards == 0) continue;
      disks.add(new NodeDisk(r.node(), Long.parseLong(r.diskTotal().trim()), Long.parseLong(r.diskUsed().trim()),
          Long.parseLong(r.diskAvail().trim()), shards));
    }
    return disks;
  }

  /** The cluster's low disk watermark: a transient or persistent setting, else the default, else {@code 85%}. */
  public String lowWatermark() {
    GetClusterSettingsResponse settings = call("reading the cluster settings", () -> client.cluster()
        .getSettings(g -> g.includeDefaults(true).flatSettings(true)));
    for (Map<String, JsonData> level : List.of(settings.transient_(), settings.persistent(), settings.defaults())) {
      JsonData value = level.get(LOW_WATERMARK);
      if (value != null) return value.to(String.class);
    }
    return DEFAULT_LOW_WATERMARK;
  }
}
