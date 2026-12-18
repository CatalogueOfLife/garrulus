package org.catalogueoflife.garrulus.web.api;

import org.catalogueoflife.garrulus.store.collection.Collection;
import org.catalogueoflife.garrulus.store.collection.CollectionMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * The admin's hand edits of a curated collection's members, shared by the collection endpoints and the journal list's
 * bulk action. A DOMAIN collection's members are rebuilt from the journals' websites and never edited (409). An
 * admin's addition is an {@code ADMIN} member and lifts the journal's exclusion (adding a member the rule or the ZOBODAT
 * job put there makes it the admin's, so neither the rule's rebuild nor the job takes it away); removing a member the nightly rule or
 * the ZOBODAT job put there also excludes it, so that job never adds it again.
 */
@Component
class CollectionMembership {

  private final CollectionMapper collections;

  CollectionMembership(CollectionMapper collections) {
    this.collections = collections;
  }

  /**
   * Adds the journal as an ADMIN member; a RULE or ZOBODAT member becomes ADMIN. False when it is an ADMIN member
   * already. 409 for a DOMAIN collection.
   */
  boolean add(Collection c, long sourceId) {
    curated(c);
    collections.unexclude(c.id(), sourceId);
    String origin = collections.memberOrigin(c.id(), sourceId);
    if ("ADMIN".equals(origin)) return false;
    if (origin != null) {
      collections.setMemberOrigin(c.id(), sourceId, "ADMIN");
      return true;
    }
    collections.addMember(c.id(), sourceId, "ADMIN");
    return true;
  }

  /** Removes the journal; false when it is no member. 409 for a DOMAIN collection. */
  boolean remove(Collection c, long sourceId) {
    curated(c);
    String origin = collections.memberOrigin(c.id(), sourceId);
    if (origin == null) return false;
    collections.removeMember(c.id(), sourceId);
    if (!"ADMIN".equals(origin)) collections.exclude(c.id(), sourceId);
    return true;
  }

  static void curated(Collection c) {
    if (!"CURATED".equals(c.kind())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "the members of the domain collection " + c.slug() + " follow the journals' websites and are not edited");
    }
  }
}
