package org.catalogueoflife.garrulus.store.search;

import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Reads the parts of the Elasticsearch work documents from Postgres. A document is built from four batch queries
 * (works, names, identifiers, act types) joined by the caller; only listed works (INDEXED, NOTIFIED) are ever read.
 */
@Mapper
public interface SearchDocMapper {

  /** The listed works among {@code ids}, in id order; others are not returned. */
  List<DocWorkRow> works(@Param("ids") Collection<Long> ids);

  /** The names of the listed works among {@code ids}, references included, by work and name id. */
  List<DocNameRow> names(@Param("ids") Collection<Long> ids);

  /** The identifiers of the listed works among {@code ids}, as {@code SCHEME:value}. */
  List<DocIdRow> identifiers(@Param("ids") Collection<Long> ids);

  /** The distinct, non-null act types of the mentions of the listed works among {@code ids}. */
  List<DocIdRow> actTypes(@Param("ids") Collection<Long> ids);

  /** The ids of up to {@code limit} listed works above {@code afterId}, in id order. */
  List<Long> listedIdsAfter(@Param("afterId") long afterId, @Param("limit") int limit);

  /** The highest id of a listed work, 0 without one. */
  long maxListedId();

  /** Level, subfields, open-access model and country of every followed journal and every journal with a listed work. */
  List<JournalFactRow> journalFacts();
}
