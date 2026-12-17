package org.catalogueoflife.garrulus.indexer.licence;

import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.Map;
import org.catalogueoflife.garrulus.indexer.content.LicencePolicy;
import org.catalogueoflife.garrulus.store.licence.LicencePage;
import org.catalogueoflife.garrulus.store.licence.LicencePageMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps {@link LicencePolicy}'s snapshot of licence pages in step with {@code licence_page}: at start, every minute
 * (admins change pages in {@code web}) and right after a licence task of this process changed one.
 */
@Component
public class LicencePages {

  private static final Logger LOG = LoggerFactory.getLogger(LicencePages.class);

  private final LicencePageMapper mapper;

  public LicencePages(LicencePageMapper mapper) {
    this.mapper = mapper;
  }

  @PostConstruct
  @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
  public void reload() {
    try {
      Map<String, LicencePolicy.PageState> snapshot = new HashMap<>();
      for (LicencePage p : mapper.all()) {
        snapshot.put(p.pageKey(), new LicencePolicy.PageState(p.code(), p.suspended()));
      }
      LicencePolicy.setPages(snapshot);
    } catch (RuntimeException e) {
      LOG.warn("Licence pages not reloaded, the last snapshot stays: {}", e.toString());
    }
  }
}
