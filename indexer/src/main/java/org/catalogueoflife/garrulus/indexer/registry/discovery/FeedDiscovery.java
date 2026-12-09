package org.catalogueoflife.garrulus.indexer.registry.discovery;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.registry.Candidate;
import org.catalogueoflife.garrulus.indexer.registry.CandidateRegistry;
import org.catalogueoflife.garrulus.store.layer.LayerUnmatchedTitleMapper;
import org.catalogueoflife.garrulus.store.layer.UnmatchedTitle;
import org.catalogueoflife.garrulus.store.registry.DiscoveryTitleMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Discovery from publisher feeds: the journals whose items a {@code multi} feed carried but that no source holds
 * ({@code layer_unmatched_title}, one row per item, so a feed polled every 3 hours counts each item once). Phase 1
 * (payload {@code {}}) groups the items first seen in the last 12 months by journal and keeps the groups with at least
 * {@code garrulus.discovery.feed.min-items} (2) items. A group with an ISSN is offered at once (signal key empty,
 * detail {@code {"items","lastSeen","example"}} where {@code lastSeen} is the newest first sighting); one without goes
 * to {@code discovery_title} (refs = items, the same detail) and phase 2 ({@code {"resolve":true,"after":key}})
 * resolves it through Crossref as for Plazi. Rows of {@code discovery_title} that left the groups are deleted, and
 * items first seen more than 13 months ago are purged. A journal the registry already follows only gets the signal.
 */
@Component
public class FeedDiscovery implements DiscoverySource {

  public static final String ORIGIN = "FEED";
  static final int MONTHS = 12;
  static final int PURGE_MONTHS = 13;
  private static final Logger LOG = LoggerFactory.getLogger(FeedDiscovery.class);

  private final LayerUnmatchedTitleMapper unmatched;
  private final CandidateRegistry registry;
  private final DiscoveryTitleMapper titles;
  private final TitleResolver resolver;
  private final Clock clock;
  private final int minItems;

  public FeedDiscovery(LayerUnmatchedTitleMapper unmatched, CandidateRegistry registry, DiscoveryTitleMapper titles,
      TitleResolver resolver, Clock clock, @Value("${garrulus.discovery.feed.min-items:2}") int minItems) {
    this.unmatched = unmatched;
    this.registry = registry;
    this.titles = titles;
    this.resolver = resolver;
    this.clock = clock;
    this.minItems = minItems;
  }

  @Override
  public String origin() {
    return ORIGIN;
  }

  @Override
  public @Nullable String page(JsonNode payload) {
    if (payload.path("resolve").asBoolean(false)) return TitleDiscovery.resolveStep(ORIGIN, payload, resolver);
    var now = clock.instant().atOffset(ZoneOffset.UTC);
    int purged = unmatched.purgeBefore(ORIGIN, now.minusMonths(PURGE_MONTHS).toInstant());
    Offers offers = new Offers(registry);
    List<String> keep = new ArrayList<>();
    int groups = 0;
    for (UnmatchedTitle u : unmatched.byJournal(ORIGIN, now.minusMonths(MONTHS).toInstant())) {
      groups++;
      if (u.items() < minItems) continue;
      String detail = FinderJson.mapper().createObjectNode().put("items", u.items())
          .put("lastSeen", u.lastSeen().toString()).put("example", u.example()).toString();
      if (u.issn() != null) {
        // an item with an ISSN and no name has the ISSN as its name: no title, the registry names it by the ISSN
        String title = u.journal().equals(u.issn()) ? null : u.journal();
        offers.offer(new Candidate(ORIGIN, "", List.of(u.issn()), title, null, null, null, detail, List.of(), null));
      } else {
        titles.upsert(ORIGIN, u.titleKey(), u.journal(), null, u.items(), null, detail);
        keep.add(u.titleKey());
      }
    }
    titles.deleteExcept(ORIGIN, keep);
    LOG.info("Feed discovery: {} journals in {} months, {} title groups to resolve, {} old items purged; {}", groups,
        MONTHS, keep.size(), purged, offers.summary());
    return keep.isEmpty() ? null : TitleDiscovery.resolveStart(ORIGIN);
  }
}
