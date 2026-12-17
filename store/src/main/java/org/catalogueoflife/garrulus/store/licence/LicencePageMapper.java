package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/** {@code licence_page} and {@code licence_page_event}. */
@Mapper
public interface LicencePageMapper {

  List<LicencePage> all();

  @Nullable LicencePage get(@Param("pageKey") String pageKey);

  /** Inserts or replaces the page (all columns but {@code created}). */
  int upsert(@Param("p") LicencePage p);

  int delete(@Param("pageKey") String pageKey);

  /** Records what a check saw; {@code text} and {@code hash} stay as they were when null. */
  int recordCheck(@Param("pageKey") String pageKey, @Param("at") Instant at, @Param("outcome") String outcome,
      @Param("text") @Nullable String text, @Param("hash") @Nullable String hash,
      @Param("unreachableSince") @Nullable Instant unreachableSince);

  /** Stores the check's text and hash as the baseline (a page moved from the TSV gets its first hash). */
  int setBaseline(@Param("pageKey") String pageKey, @Param("text") String text, @Param("hash") String hash);

  int suspend(@Param("pageKey") String pageKey, @Param("at") Instant at);

  /** The text and hash become the confirmed policy; the page is ACTIVE again. */
  int confirm(@Param("pageKey") String pageKey, @Param("text") String text, @Param("hash") String hash,
      @Param("by") String by, @Param("at") Instant at);

  int addEvent(@Param("e") LicencePageEvent e);

  /** The page's events, oldest first. */
  List<LicencePageEvent> events(@Param("pageKey") String pageKey);
}
