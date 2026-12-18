package org.catalogueoflife.garrulus.web.api.public_;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionCount;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.catalogueoflife.garrulus.web.api.public_.dto.CollectionDetail;
import org.catalogueoflife.garrulus.web.api.public_.dto.CollectionItem;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Collections of journals. Only public journals (active, FOLLOWED) are counted and listed, as on
 * {@code /api/sources}. The list holds every curated collection and the domain collections that have public journals
 * ({@code kind} narrows it); a collection answers on its own address whether it has public journals or not.
 */
@RestController
public class CollectionController {

  private static final Set<String> KINDS = Set.of("CURATED", "DOMAIN");

  private final CollectionMapper collections;

  public CollectionController(CollectionMapper collections) {
    this.collections = collections;
  }

  @GetMapping("/api/collections")
  public List<CollectionItem> list(@RequestParam(required = false) @Nullable String kind) {
    WorkController.requireOneOf("kind", kind, KINDS);
    Map<Long, Integer> counts = collections.publicMemberCounts().stream()
        .collect(Collectors.toMap(CollectionCount::collectionId, CollectionCount::journals));
    return collections.list(kind).stream()
        .map(c -> new CollectionItem(c.slug(), c.kind(), c.domain(), c.title(), c.description(), c.homepage(),
            counts.getOrDefault(c.id(), 0)))
        // a domain collection is listed only while it has public journals
        .filter(c -> c.journals() > 0 || "CURATED".equals(c.kind()))
        .toList();
  }

  @GetMapping("/api/collections/{slug}")
  public CollectionDetail get(@PathVariable String slug) {
    Collection c = collections.bySlug(slug);
    if (c == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no collection " + slug);
    }
    List<Long> ids = collections.publicMemberIds(c.id());
    return new CollectionDetail(c.slug(), c.kind(), c.domain(), c.title(), c.description(), c.homepage(), ids.size(), ids);
  }
}
