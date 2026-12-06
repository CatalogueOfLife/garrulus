package org.catalogueoflife.garrulus.indexer.licence;

import jakarta.annotation.PreDestroy;
import java.util.Map;
import org.catalogueoflife.garrulus.store.licence.LicenceUnmappedMapper;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Writes the {@link LicenceMisses} counts to {@code licence_unmapped} every {@code garrulus.licences.flush-interval}
 * (10 minutes) and at shutdown. A value met for the first time is logged once (INFO) with the record that carried it.
 * An origin keeps at most {@code garrulus.licences.max-per-origin} (2000) values; a write that fails is logged and
 * its counts are lost (they are a diagnostic, never needed for indexing).
 */
@Component
public class LicenceMissFlusher {

  private static final Logger LOG = LoggerFactory.getLogger(LicenceMissFlusher.class);

  private final LicenceUnmappedMapper mapper;
  private final int maxPerOrigin;

  public LicenceMissFlusher(LicenceUnmappedMapper mapper,
      @Value("${garrulus.licences.max-per-origin:2000}") int maxPerOrigin) {
    this.mapper = mapper;
    this.maxPerOrigin = maxPerOrigin;
  }

  @Scheduled(fixedDelayString = "${garrulus.licences.flush-interval:10m}",
      initialDelayString = "${garrulus.licences.flush-interval:10m}")
  public void flush() {
    long dropped = LicenceMisses.dropped();
    if (dropped > 0) LOG.warn("{} unmapped licence values were dropped (too many distinct ones in 10 minutes)", dropped);
    for (Map.Entry<LicenceMisses.Key, Map.Entry<Long, @Nullable String>> e : LicenceMisses.drain().entrySet()) {
      LicenceMisses.Key k = e.getKey();
      try {
        if (mapper.add(k.origin(), k.value(), e.getValue().getKey(), e.getValue().getValue(), maxPerOrigin)) {
          LOG.info("Unmapped licence from {}: \"{}\" (e.g. {})", k.origin(), k.value(), e.getValue().getValue());
        }
      } catch (RuntimeException ex) {
        LOG.warn("Could not record the unmapped licence {} \"{}\": {}", k.origin(), k.value(), ex.toString());
      }
    }
  }

  @PreDestroy
  void shutdown() {
    flush();
  }
}
