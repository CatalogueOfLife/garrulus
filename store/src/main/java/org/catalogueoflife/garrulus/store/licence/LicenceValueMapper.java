package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** {@code licence_value}: each distinct raw licence value once. */
@Mapper
public interface LicenceValueMapper {

  /** The value's id, inserting it when new (not yet read). */
  default int idFor(String value) {
    return idForRead(value, null, null, null);
  }

  /**
   * The value's id, inserting it when new with the code it reads as now, its licence page and when it was read (so a
   * later reading of it is compared with the one the harvest used); a known value keeps its row as it is.
   */
  int idForRead(@Param("value") String value, @Param("code") @Nullable String code,
      @Param("pageKey") @Nullable String pageKey, @Param("at") @Nullable Instant at);

  List<LicenceValue> all();

  /** The values of a licence page. */
  List<LicenceValue> byPage(@Param("pageKey") String pageKey);

  /** Records the code applied to the value's works and its page; returns the rows changed. */
  int setCode(@Param("id") int id, @Param("code") @Nullable String code, @Param("pageKey") @Nullable String pageKey,
      @Param("at") Instant at);
}
