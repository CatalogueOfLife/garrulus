package org.catalogueoflife.garrulus.store.layer;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface LayerUnmatchedTitleMapper {

  /**
   * Notes an item of a journal no source holds; {@code itemKey} (the item's DOI, else its normalised URL) is noted
   * once, the first note wins. Returns 1 when new, 0 when the item was noted before.
   */
  int record(@Param("layer") String layer, @Param("itemKey") String itemKey, @Param("titleKey") String titleKey,
      @Param("journal") String journal, @Param("issn") @Nullable String issn);

  /**
   * The items first seen since {@code since}, grouped by title key and ordered by it: the commonest spelling of the
   * journal, the first ISSN, the item count, the newest sighting and the smallest item key.
   */
  List<UnmatchedTitle> byJournal(@Param("layer") String layer, @Param("since") Instant since);

  /** Deletes the items of the layer first seen before {@code before}; returns the count. */
  int purgeBefore(@Param("layer") String layer, @Param("before") Instant before);
}
