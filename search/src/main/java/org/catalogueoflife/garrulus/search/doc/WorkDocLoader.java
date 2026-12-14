package org.catalogueoflife.garrulus.search.doc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.search.DocIdRow;
import org.catalogueoflife.garrulus.store.search.DocNameRow;
import org.catalogueoflife.garrulus.store.search.DocWorkRow;
import org.catalogueoflife.garrulus.store.search.SearchDocMapper;
import org.springframework.stereotype.Component;

/** Builds the documents of listed works from Postgres: four queries per batch, joined here. */
@Component
public class WorkDocLoader {

  private final SearchDocMapper mapper;

  public WorkDocLoader(SearchDocMapper mapper) {
    this.mapper = mapper;
  }

  /** The documents of the listed works among {@code ids}; an id that is not in the map is not listed (or gone). */
  public Map<Long, WorkDoc> load(Collection<Long> ids) {
    if (ids.isEmpty()) return Map.of();
    List<DocWorkRow> works = mapper.works(ids);
    Map<Long, List<DocNameRow>> names = new HashMap<>();
    for (DocNameRow n : mapper.names(ids)) names.computeIfAbsent(n.workId(), k -> new ArrayList<>()).add(n);
    Map<Long, List<String>> identifiers = values(mapper.identifiers(ids));
    Map<Long, List<String>> actTypes = values(mapper.actTypes(ids));

    Map<Long, WorkDoc> docs = new LinkedHashMap<>();
    for (DocWorkRow w : works) {
      List<WorkDocNames> inText = new ArrayList<>();
      List<String> refNames = new ArrayList<>();
      for (DocNameRow n : names.getOrDefault(w.id(), List.of())) {
        String id = Long.toString(n.nameStringId());
        if (n.onlyReference()) {
          refNames.add(id);
        } else {
          inText.add(new WorkDocNames(id, n.taxonPath(), n.taxgroup(), n.mainSubject(), n.inTitle(), n.inAbstract(),
              n.body(), n.species(), n.actTypes()));
        }
      }
      docs.put(w.id(), new WorkDoc(w.id(), w.sourceId(), w.year(), w.listDate(), w.feedDate(), w.publicationDate(),
          w.firstSeen(), w.codes(), w.taxgroups(), w.hasActs(), w.hasNames(), w.language(),
          identifiers.getOrDefault(w.id(), List.of()), actTypes.getOrDefault(w.id(), List.of()), w.text(), inText,
          refNames));
    }
    return docs;
  }

  private static Map<Long, List<String>> values(List<DocIdRow> rows) {
    Map<Long, List<String>> map = new HashMap<>();
    for (DocIdRow r : rows) map.computeIfAbsent(r.workId(), k -> new ArrayList<>()).add(r.value());
    return map;
  }
}
