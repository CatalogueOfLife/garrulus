package org.catalogueoflife.garrulus.web.api.public_;

import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The {@code collection} query parameter of the public filters: a collection's slug, compared as given (slugs are
 * lower case in the database). Blank means no filter; an unknown slug is a 400, as for an unknown {@code level}.
 */
@Component
public class CollectionParam {

  private final CollectionMapper collections;

  public CollectionParam(CollectionMapper collections) {
    this.collections = collections;
  }

  /** The slug to filter by, or null for none; 400 {@code unknown collection <slug>} when no such collection exists. */
  public @Nullable String check(@Nullable String slug) {
    if (slug == null || slug.isBlank()) return null;
    String s = slug.strip();
    if (collections.bySlug(s) == null) {
      throw WorkController.bad("unknown collection " + s);
    }
    return s;
  }
}
