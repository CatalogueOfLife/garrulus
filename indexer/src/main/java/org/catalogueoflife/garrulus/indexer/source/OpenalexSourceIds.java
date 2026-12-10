package org.catalogueoflife.garrulus.indexer.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.source.OpenalexAlias;
import org.catalogueoflife.garrulus.store.source.Source;

/**
 * The OpenAlex source ids that name a journal: its own id and its aliases (the ids of journals merged into it, see
 * {@code MERGE_SOURCE}). Everything that maps an OpenAlex source id to a journal, or fetches a journal's works by its
 * id, reads them through here, so a work of an alias is filed under the kept journal.
 */
public final class OpenalexSourceIds {

  private OpenalexSourceIds() {
  }

  /**
   * The journal's own OpenAlex id (when it has one) followed by its aliases among {@code aliases} (those of other
   * journals are ignored), without duplicates.
   */
  public static List<String> ids(Source s, List<OpenalexAlias> aliases) {
    List<String> out = new ArrayList<>();
    if (s.openalexId() != null) out.add(s.openalexId());
    for (OpenalexAlias a : aliases) {
      if (a.sourceId() == s.id() && !out.contains(a.openalexId())) out.add(a.openalexId());
    }
    return out;
  }

  /** Every OpenAlex id (own and alias) of the sources, in the sources' order, mapped to the source's id. */
  public static Map<String, Long> map(List<Source> sources, List<OpenalexAlias> aliases) {
    Map<Long, List<OpenalexAlias>> bySource = new LinkedHashMap<>();
    for (OpenalexAlias a : aliases) bySource.computeIfAbsent(a.sourceId(), k -> new ArrayList<>()).add(a);
    Map<String, Long> out = new LinkedHashMap<>();
    for (Source s : sources) {
      for (String id : ids(s, bySource.getOrDefault(s.id(), List.of()))) out.putIfAbsent(id, s.id());
    }
    return out;
  }
}
