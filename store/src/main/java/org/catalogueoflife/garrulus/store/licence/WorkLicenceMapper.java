package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** {@code work_licence}: the raw licence values of a work, per layer and in the layer's order. */
@Mapper
public interface WorkLicenceMapper {

  /** The work's values, by layer and order. */
  List<WorkLicence> forWork(@Param("workId") long workId);

  /** Deletes the layer's values of the work; returns the rows deleted. */
  int deleteLayer(@Param("workId") long workId, @Param("layer") String layer);

  /** Inserts one value of the layer. */
  int insert(@Param("workId") long workId, @Param("layer") String layer, @Param("ord") int ord,
      @Param("valueId") int valueId, @Param("seen") Instant seen);

  /**
   * Replaces the layer's values of the work by {@code valueIds} (in order) when they differ from the stored ones;
   * returns the rows written (deleted plus inserted), 0 when nothing changed.
   */
  default int replace(long workId, String layer, List<Integer> valueIds, Instant seen) {
    List<Integer> stored = forWork(workId).stream().filter(r -> r.layer().equals(layer)).map(WorkLicence::valueId)
        .toList();
    if (stored.equals(valueIds)) return 0;
    int n = deleteLayer(workId, layer);
    for (int i = 0; i < valueIds.size(); i++) n += insert(workId, layer, i, valueIds.get(i), seen);
    return n;
  }

  /** Ids of the works carrying the value, above {@code afterWorkId}, ascending, at most {@code limit}. */
  List<Long> worksWithValue(@Param("valueId") int valueId, @Param("afterWorkId") long afterWorkId,
      @Param("limit") int limit);

  /** Moves the values of layers the target lacks from one work to the other and deletes the rest. */
  int moveWork(@Param("fromWork") long fromWork, @Param("toWork") long toWork);
}
