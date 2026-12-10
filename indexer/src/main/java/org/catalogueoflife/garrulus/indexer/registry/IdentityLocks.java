package org.catalogueoflife.garrulus.indexer.registry;

import java.util.List;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The advisory locks that serialise every write of a journal's identity (an offer, its completion, a fold): one
 * transaction-level lock per identity key, so two writers that share any ISSN, ISSN-L or OpenAlex id cannot create or
 * keep two sources of one journal.
 */
@Component
public class IdentityLocks {

  private final IssnLinkMapper links;

  public IdentityLocks(IssnLinkMapper links) {
    this.links = links;
  }

  /**
   * Takes the locks of every key (each normalised ISSN, each ISSN-L the table knows, the OpenAlex id) in sorted order.
   * Call inside a transaction; the locks are released at its end. Returns the first ISSN-L the table knows, or null.
   */
  public @Nullable String lock(List<String> issns, @Nullable String openalexId) {
    return links.lockIdentity(issns, openalexId);
  }

  /**
   * As {@link #lock(List, String)} for several OpenAlex ids: a journal's own id and its aliases (the identity locks of a
   * journal include its aliases), or the ids of two journals about to be merged.
   */
  public @Nullable String lock(List<String> issns, List<String> openalexIds) {
    return links.lockIdentity(issns, openalexIds);
  }
}
