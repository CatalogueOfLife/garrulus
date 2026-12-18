package org.catalogueoflife.garrulus.indexer.hits;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.catalogueoflife.garrulus.indexer.match.TaxGroups;
import org.catalogueoflife.garrulus.store.account.Subscription;

/** Which names of a work a subscription matches, by target and options (window, filters and pause are not here). */
public final class SubscriptionMatcher {

  /** {@code names} are the matching names, the content of the hit snapshot. */
  public record Match(boolean matches, List<WorkNameView> names) {}

  private static final Match NO = new Match(false, List.of());

  private SubscriptionMatcher() {}

  public static Match match(Subscription s, WorkInfo work, List<WorkNameView> names) {
    if (!s.includeAbstractOnly() && !"FULLTEXT".equals(work.textLevel())) return NO;
    // SOURCE and COLLECTION follow a journal or a group of them: membership of the work's journal, not names
    boolean membership = "SOURCE".equals(s.type()) || "COLLECTION".equals(s.type());
    if (membership && !isMember(s, work)) return NO;
    List<WorkNameView> hits = names.stream()
        .filter(n -> membership || targetMatches(s, n))
        .filter(n -> s.includeReferences() || !n.onlyReference())
        // like the search, a part never counts for a name that only occurs in references
        .filter(n -> s.mentionedIn().isEmpty() || (!n.onlyReference() && n.mentionedIn(s.mentionedIn())))
        .filter(n -> !s.mainSubjectOnly() || n.mainSubject())
        .filter(n -> !s.newNamesOnly() || n.actTypes().length > 0)
        .toList();
    if (membership && !s.mainSubjectOnly() && !s.newNamesOnly() && s.mentionedIn().isEmpty()) return new Match(true, hits);
    return hits.isEmpty() ? NO : new Match(true, hits);
  }

  private static boolean isMember(Subscription s, WorkInfo work) {
    if (work.sourceId() == null) return false;
    return "COLLECTION".equals(s.type()) ? work.collections().contains(s.target())
        : s.target().equals(work.sourceId().toString());
  }

  private static boolean targetMatches(Subscription s, WorkNameView n) {
    return switch (s.type()) {
      case "TAXON" -> Arrays.asList(n.taxonPath()).contains(s.target());
      case "NAME" -> s.target().equals(String.valueOf(n.nameStringId()));
      // a taxgroup counts main subjects only, whatever the follow's mainSubjectOnly (as work.taxgroups in the search and feed)
      case "TAXGROUP" -> n.mainSubject() && n.taxgroup() != null && TaxGroups.withAncestors(n.taxgroup()).contains(s.target());
      default -> false;
    };
  }
}
