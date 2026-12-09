package org.catalogueoflife.garrulus.indexer.registry;

import java.time.Clock;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.harvest.HarvestOutage;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.lookup.FeedDiscoveryTrigger;
import org.catalogueoflife.garrulus.indexer.task.ServiceOutageException;
import org.catalogueoflife.garrulus.indexer.task.TaskHandler;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.source.SourceMapper;
import org.catalogueoflife.garrulus.store.task.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code IDENTIFY_SOURCE}, payload {@code {"sourceId":n}}: completes a source, usually a new candidate, through
 * {@link JournalCompletion} (Crossref, OpenAlex, DOAJ, the PKP Beacon and a Europe PMC probe). A CEASED or unknown
 * (folded) source is skipped. Payload {@code {"registrationId":n}}: identifies a user's registration
 * ({@link RegistrationIdentifier}). Any service that is down defers the whole task without using an attempt, and a lost
 * database deadlock defers it for a minute; the steps already written are upserts, so the repeat changes nothing.
 * At the end, a followed journal (the source that holds it after any fold) is given feed discovery
 * ({@link FeedDiscoveryTrigger}: an automatic {@code DISCOVER_FEEDS}, only with {@code garrulus.discovery.feeds.enabled}).
 */
@Component
public class IdentifySourceHandler implements TaskHandler {

  public static final String TYPE = CandidateRegistry.IDENTIFY_TYPE;
  private static final Logger LOG = LoggerFactory.getLogger(IdentifySourceHandler.class);

  private final JournalCompletion completion;
  private final RegistrationIdentifier registrations;
  private final SourceMapper sources;
  private final HarvestOutage outage;
  private final Clock clock;
  private final FeedDiscoveryTrigger feedDiscovery;

  public IdentifySourceHandler(JournalCompletion completion, RegistrationIdentifier registrations,
      SourceMapper sources, HarvestOutage outage, Clock clock, FeedDiscoveryTrigger feedDiscovery) {
    this.feedDiscovery = feedDiscovery;
    this.completion = completion;
    this.registrations = registrations;
    this.sources = sources;
    this.outage = outage;
    this.clock = clock;
  }

  @Override
  public String type() {
    return TYPE;
  }

  @Override
  public void handle(Task task) {
    JsonNode p = FinderJson.mapper().readTree(task.payload());
    if (p.hasNonNull("registrationId")) {
      long rid = p.path("registrationId").asLong();
      guarded(() -> registrations.identify(rid));
      return;
    }
    if (!p.hasNonNull("sourceId")) {
      throw new IllegalArgumentException("IDENTIFY_SOURCE needs a sourceId or registrationId: " + task.payload());
    }
    long id = p.path("sourceId").asLong();
    Source s = sources.get(id);
    if (s == null) {
      LOG.info("IDENTIFY_SOURCE: source {} no longer exists (folded or deleted)", id);
      return;
    }
    if ("CEASED".equals(s.publicationStatus())) {
      LOG.info("IDENTIFY_SOURCE: source {} ({}) has ceased publication, skipped", id, s.title());
      return;
    }
    long[] holder = {0};
    guarded(() -> holder[0] = completion.complete(id, task.priority()));
    if (holder[0] != 0) feedDiscovery.followed(sources.get(holder[0]));
  }

  /** A lost deadlock defers shortly, a service that is down defers until the outage delay; both use no attempt. */
  private void guarded(Runnable step) {
    try {
      step.run();
    } catch (RuntimeException e) {
      if (Deadlock.is(e)) throw Deadlock.defer(e, clock);
      HttpProblem down = HarvestOutage.retryable(e);
      if (down == null) throw e;
      throw new ServiceOutageException(down.uri() == null ? "journal services" : down.uri().getHost(),
          outage.retryAt(), e);
    }
  }
}
