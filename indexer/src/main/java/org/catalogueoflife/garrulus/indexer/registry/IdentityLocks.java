package org.catalogueoflife.garrulus.indexer.registry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.store.registry.IssnLinkMapper;
import org.catalogueoflife.garrulus.store.source.OpenalexAlias;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceAliasMapper;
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
  private final SourceAliasMapper aliases;

  public IdentityLocks(IssnLinkMapper links, SourceAliasMapper aliases) {
    this.links = links;
    this.aliases = aliases;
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

  /**
   * As {@link #lock(List, List)} for a journal's own keys: the ISSNs given, its OpenAlex id and its aliases, plus the
   * OpenAlex id {@code extraOpenalexId} (the one an answer or an offer names; may be null). Every writer that locks the
   * keys of a journal it is about to touch goes through here, so a journal's aliases are locked with it.
   */
  public @Nullable String lockJournal(List<String> issns, Source journal, @Nullable String extraOpenalexId) {
    List<String> keys = openalexKeys(journal);
    if (extraOpenalexId != null && !keys.contains(extraOpenalexId)) keys.add(extraOpenalexId);
    return links.lockIdentity(issns, keys);
  }

  /** As {@link #lockJournal(List, Source, String)} for the journal's own ISSN-L and ISSNs. */
  public @Nullable String lockJournal(Source journal, @Nullable String extraOpenalexId) {
    return lockJournal(JournalCompletion.lookupIssns(journal), journal, extraOpenalexId);
  }

  /** The journals' own OpenAlex ids (those that have one) and all their aliases, without duplicates. */
  public List<String> openalexKeys(Source... journals) {
    Set<String> keys = new LinkedHashSet<>();
    List<Long> ids = new ArrayList<>();
    for (Source journal : journals) {
      if (journal.openalexId() != null) keys.add(journal.openalexId());
      ids.add(journal.id());
    }
    for (OpenalexAlias alias : aliases.forSources(ids)) keys.add(alias.openalexId());
    return new ArrayList<>(keys);
  }
}
