package org.catalogueoflife.garrulus.store.source;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * OpenAlex source ids that are aliases of a kept journal ({@code source_openalex_alias}, V19). An id is never both an
 * alias and a {@code source.openalex_id}: writers find the holder through {@link SourceMapper#findByOpenalexId}.
 */
@Mapper
public interface SourceAliasMapper {

  /** Makes the OpenAlex id an alias of the journal; an id that already is one is pointed at this journal. Returns 1. */
  int add(@Param("openalexId") String openalexId, @Param("sourceId") long sourceId);

  /** The journal's aliases, sorted. */
  List<String> forSource(@Param("sourceId") long sourceId);

  /** The aliases of the journals, ordered by journal and id. */
  List<OpenalexAlias> forSources(@Param("ids") List<Long> ids);

  /** Every alias, ordered by id. */
  List<OpenalexAlias> all();

  /** Points the aliases of {@code from} at {@code to} (a merge, a fold). Returns the number moved. */
  int moveAll(@Param("from") long from, @Param("to") long to);
}
