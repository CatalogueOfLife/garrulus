package org.catalogueoflife.garrulus.indexer.layer.html;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/** The site adapters of the application by id. Two adapters with one id fail the start. */
@Component
public class SiteAdapters {

  private final Map<String, SiteAdapter> byId = new LinkedHashMap<>();

  public SiteAdapters(List<SiteAdapter> adapters) {
    for (SiteAdapter a : adapters) {
      SiteAdapter before = byId.put(a.id(), a);
      if (before != null) {
        throw new IllegalStateException("two site adapters with the id " + a.id() + ": "
            + before.getClass().getName() + " and " + a.getClass().getName());
      }
    }
  }

  public @Nullable SiteAdapter get(String id) {
    return byId.get(id);
  }

  public Set<String> ids() {
    return Set.copyOf(byId.keySet());
  }
}
