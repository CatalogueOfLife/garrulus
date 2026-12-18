package org.catalogueoflife.garrulus.indexer.collection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.store.collection.SourceHost;
import org.catalogueoflife.garrulus.store.task.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code REBUILD_COLLECTIONS}, payload {@code {}}: the members of the collections that fill themselves
 * ({@code docs/superpowers/specs/2026-12-18-collections-design.md}, "Automatic collections by website domain" and "Rules
 * on curated collections"). Enqueued by {@code REBUILD_STATS} (dedup {@code collections:rebuild:<date>}) and by the
 * admin API.
 *
 * <ul>
 *   <li>A domain with at least {@value #MIN_PUBLIC_JOURNALS} public journals (active, FOLLOWED) that has no DOMAIN
 *       collection gets one: slug the domain with dots as hyphens ({@code -domain} appended when another collection
 *       has that slug), title the domain, description "Journals whose website is on &lt;domain&gt;". The title and
 *       description of an existing one are kept; a title not set by an admin is restored to the domain.
 *   <li>Every DOMAIN collection's members of origin {@code DOMAIN} become all journals of its domain, public or not,
 *       also when that is none: a DOMAIN collection is never deleted.
 *   <li>Every CURATED collection with rules gets the journals of its rule domains as members of origin {@code RULE}
 *       (a journal matches a rule domain when its host is that domain or below it); members of other origins stay.
 *   <li>A journal a collection excludes is never added ({@code replaceMembers}).
 * </ul>
 *
 * The whole rebuild is one transaction under a transaction-level advisory lock, so two tasks claimed at once by two
 * workers run one after the other (the second finds the first's result and changes nothing). A domain whose slug is
 * too long or not a slug is skipped with a warning. Idempotent.
 */
@Component
public class RebuildCollectionsHandler implements TaskHandler {

  public static final String TYPE = "REBUILD_COLLECTIONS";

  /** Public journals a domain needs before it gets a collection. */
  public static final int MIN_PUBLIC_JOURNALS = 3;

  private static final Logger LOG = LoggerFactory.getLogger(RebuildCollectionsHandler.class);
  private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
  private static final int MAX_SLUG = 40;
  private static final String DOMAIN_SUFFIX = "-domain";

  private final CollectionMapper collections;
  private final TransactionTemplate tx;

  public RebuildCollectionsHandler(CollectionMapper collections, TransactionTemplate tx) {
    this.collections = collections;
    this.tx = tx;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    tx.executeWithoutResult(s -> rebuild());
  }

  private void rebuild() {
    collections.lockRebuild();
    List<SourceHost> sources = collections.sourceHosts();

    Map<String, List<Long>> byDomain = new TreeMap<>();
    Map<String, Integer> publicByDomain = new HashMap<>();
    for (SourceHost s : sources) {
      String d = Domains.of(s.host());
      if (d == null) continue;
      byDomain.computeIfAbsent(d, k -> new ArrayList<>()).add(s.id());
      if (s.publicJournal()) publicByDomain.merge(d, 1, Integer::sum);
    }

    Map<String, Collection> existing = new LinkedHashMap<>();
    for (Collection c : collections.list("DOMAIN")) existing.put(c.domain(), c);

    int created = 0;
    for (Map.Entry<String, Integer> e : publicByDomain.entrySet()) {
      if (e.getValue() < MIN_PUBLIC_JOURNALS || existing.containsKey(e.getKey())) continue;
      Collection c = create(e.getKey());
      if (c != null) {
        existing.put(c.domain(), c);
        created++;
      }
    }

    for (Collection c : existing.values()) {
      if (!c.titleSetByAdmin() && !c.domain().equals(c.title())) {
        collections.update(new Collection(c.id(), c.slug(), c.kind(), c.domain(), c.domain(), c.description(),
            c.homepage(), false));
      }
      collections.replaceMembers(c.id(), "DOMAIN", byDomain.getOrDefault(c.domain(), List.of()));
    }

    int ruled = 0;
    for (Collection c : collections.list("CURATED")) {
      List<String> rules = collections.rules(c.id());
      if (rules.isEmpty()) continue;
      List<Long> ids = new ArrayList<>();
      for (SourceHost s : sources) {
        if (matches(s.host(), rules)) ids.add(s.id());
      }
      collections.replaceMembers(c.id(), "RULE", ids);
      ruled++;
    }
    LOG.info("Rebuilt {} domain collections ({} created) and {} rule collections from {} journals with a website",
        existing.size(), created, ruled, sources.size());
  }

  /** Creates the DOMAIN collection of the domain; null (and a warning) when no valid slug is free. */
  private Collection create(String domain) {
    String slug = domain.replace('.', '-');
    if (collections.bySlug(slug) != null) slug = slug + DOMAIN_SUFFIX;
    if (slug.length() > MAX_SLUG || !SLUG.matcher(slug).matches() || collections.bySlug(slug) != null) {
      LOG.warn("No collection for the domain {}: the slug {} is too long, no slug or taken", domain, slug);
      return null;
    }
    Collection c = new Collection(0, slug, "DOMAIN", domain, domain, "Journals whose website is on " + domain, null, false);
    long id = collections.insert(c);
    return new Collection(id, c.slug(), c.kind(), c.domain(), c.title(), c.description(), c.homepage(), false);
  }

  /** Whether the host is one of the rule domains or below one ({@code www.} ignored); rules are lower case already. */
  static boolean matches(String host, List<String> rules) {
    String h = host.strip().toLowerCase(Locale.ROOT);
    if (h.startsWith("www.")) h = h.substring(4);
    for (String r : rules) {
      if (h.equals(r) || h.endsWith("." + r)) return true;
    }
    return false;
  }
}
