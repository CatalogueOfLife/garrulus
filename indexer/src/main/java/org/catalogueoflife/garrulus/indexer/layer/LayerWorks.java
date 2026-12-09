package org.catalogueoflife.garrulus.indexer.layer;

import java.util.List;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.jspecify.annotations.Nullable;

/** Finding the stored work of a harvested record, the way the layers that read article pages do. */
public final class LayerWorks {

  private LayerWorks() {
  }

  /**
   * The id of the stored work the identifiers belong to: by a strong identifier (DOI, J-STAGE id, ...) anywhere, else
   * by the weak {@code URL} within the journal {@code sourceId}. Null when no stored work has any of them.
   */
  public static @Nullable Long find(WorkIdentifierMapper identifiers, List<Identifier> ids, long sourceId) {
    List<Identifier> strong = ids.stream().filter(i -> !IdScheme.URL.code().equals(i.scheme())).toList();
    if (!strong.isEmpty()) {
      List<Long> found = identifiers.findWorkIds(strong);
      if (!found.isEmpty()) return found.getFirst();
    }
    List<Identifier> weak = ids.stream().filter(i -> IdScheme.URL.code().equals(i.scheme())).toList();
    if (!weak.isEmpty()) {
      List<Long> found = identifiers.findWorkIdsInSource(weak, sourceId);
      if (!found.isEmpty()) return found.getFirst();
    }
    return null;
  }
}
