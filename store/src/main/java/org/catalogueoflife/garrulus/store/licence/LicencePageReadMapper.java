package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** {@code licence_page_read}: reads of policy pages asked for in the admin UI. */
@Mapper
public interface LicencePageReadMapper {

  long create(@Param("url") String url, @Param("selector") @Nullable String selector,
      @Param("by") @Nullable String by);

  @Nullable LicencePageRead get(@Param("id") long id);

  int start(@Param("id") long id);

  int finish(@Param("id") long id, @Param("state") String state, @Param("reason") @Nullable String reason,
      @Param("finalUrl") @Nullable String finalUrl, @Param("text") @Nullable String text,
      @Param("hash") @Nullable String hash, @Param("at") Instant at);

  int purgeBefore(@Param("before") Instant before);
}
