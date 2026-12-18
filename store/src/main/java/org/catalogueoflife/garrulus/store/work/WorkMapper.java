package org.catalogueoflife.garrulus.store.work;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.jspecify.annotations.Nullable;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkMapper {

  /** Inserts the row (the id of the argument is ignored) and returns the generated id. */
  long insert(@Param("o") Work o);

  Work get(@Param("id") long id);

  /** Updates all columns of the row with the argument's id and bumps modified. */
  int update(@Param("o") Work o);

  Work findByDoi(@Param("doi") String doi);

  Work findByOpenalexId(@Param("id") String id);

  int setState(@Param("id") long id, @Param("state") String state, @Param("textLevel") @Nullable String textLevel);

  /**
   * Sets the text level, and the state to CONTENT_RESOLVED only when it is still DISCOVERED; a later state is never
   * moved backwards.
   */
  int resolveContent(@Param("id") long id, @Param("textLevel") String textLevel);

  /** Works that never came through OpenAlex and have not been checked there in the last 7 days. */
  List<Work> listCrossrefOnly(@Param("limit") int limit);

  /** Stamps the time the work was last looked up in OpenAlex (found or not). */
  int setOpenalexChecked(@Param("id") long id, @Param("at") Instant at);

  /** Stores the PMCID only when the work has none yet. Returns 1 when written, 0 when one was already there. */
  int setPmcid(@Param("id") long id, @Param("pmcid") String pmcid);

  /**
   * Insert for the upsert: ON CONFLICT DO NOTHING on either unique key. Returns the new id, or null when a row with
   * the same openalex_id or doi already exists.
   */
  @Nullable Long insertIfAbsent(@Param("o") Work o);

  /** Merge rule update, see {@link WorkUpsert}. Never touches origin, first_seen_at, state or text_level. */
  int merge(@Param("id") long id, @Param("o") Work o);

  /** The row, locked FOR UPDATE until the caller's transaction ends; null when there is none. */
  @Nullable Work findForUpdate(@Param("id") long id);

  /**
   * Writes the mergeable columns of a {@link WorkMerger} result and bumps modified: everything but origin, state,
   * text_level, codes, taxgroups, has_acts and first_seen_at. A doi or openalex_id that another row holds is not
   * written (the unique columns; that row is a duplicate for MERGE_WORKS).
   */
  int updateMerged(@Param("o") Work o);

  /** A work in the title-match candidate set: id, DOI, title and the authors JSON. */
  record TitleCandidate(long id, @Nullable String doi, @Nullable String title, @Nullable String authors) {
  }

  /**
   * Candidates for a title match, in id order: works of the source and year with a title containing {@code word}
   * (case-insensitive; a word of the title key, to keep the set small); only works without a DOI when
   * {@code doiLessOnly} (the incoming record has a DOI that matched nothing).
   */
  List<TitleCandidate> findByTitleMatch(@Param("sourceId") long sourceId, @Param("year") short year,
      @Param("doiLessOnly") boolean doiLessOnly, @Param("word") String word);

  /** A work in the volume and first page candidate set: id, the authors JSON and the issue. */
  record VolumePageCandidate(long id, @Nullable String authors, @Nullable String issue) {
  }

  /**
   * Candidates for the volume and first page match, in id order: works of the source and year whose volume starts with
   * the number {@code volume} and whose pages start with the number {@code page} (digits only, no leading zeros; the
   * value after the number is not a digit). Served by {@code work_source_year_idx}.
   */
  List<VolumePageCandidate> findByVolumePage(@Param("sourceId") long sourceId, @Param("year") short year,
      @Param("volume") String volume, @Param("page") String page);

  /**
   * The titles of the journal's newest {@code limit} works by publication date (undated ones last, then by id),
   * skipping works without a title. Not by id: the snapshot backfill gave old papers higher ids than current ones.
   */
  List<String> recentTitles(@Param("sourceId") long sourceId, @Param("limit") int limit);

  /** Takes the transaction-level advisory lock of the key (released at commit or rollback; at once without one). */
  int lockTitle(@Param("key") String key);

  /** Up to {@code limit} works with an id above {@code afterId}, in id order. */
  List<Work> listAfter(@Param("afterId") long afterId, @Param("limit") int limit);

  /**
   * Up to {@code limit} works with an id above {@code afterId} whose language was never decided ({@code
   * language_source} null, the legacy rows) or is UNDECIDED, in id order.
   */
  List<Work> listUndecidedAfter(@Param("afterId") long afterId, @Param("limit") int limit);

  /** Sets the title and bumps modified; nothing else changes. */
  int setTitle(@Param("id") long id, @Param("title") @Nullable String title);

  /** Sets the work's licence alone (a licence value read anew); the other access fields stay. */
  int setLicense(@Param("id") long id, @Param("license") @Nullable String license);

  /**
   * Sets {@code title_lang} and {@code abstract_lang}, the language a layer gave the work's own title and abstract
   * when it is not the article's (Magtech's English feed). A null argument leaves the stored value as it is. Returns
   * the rows changed (0 when nothing differs).
   */
  int setTextLangs(@Param("id") long id, @Param("titleLang") @Nullable String titleLang,
      @Param("abstractLang") @Nullable String abstractLang);

  /**
   * Stores the first abstract of a work that has none ({@code abstract}, {@code abstract_jats} both null), or whose
   * only abstract is a feed's ({@code abstract_jats_source} FEED, replaced): the plain text and/or the JATS, with their
   * sources ({@code abstract_source} for the text, {@code abstract_jats_source} for the JATS). Returns 1 when written,
   * 0 when the work already has another abstract or does not exist.
   */
  int fillAbstract(@Param("id") long id, @Param("text") @Nullable String text, @Param("jats") @Nullable String jats,
      @Param("source") String source);

  /** Deletes the work; mentions, identifiers, sightings, content and hits cascade. Returns the rows deleted. */
  int deleteWork(@Param("id") long id);

  /** The number of works of the journal, counted up to {@code cap} (a journal with many works costs no more). */
  int countWorksUpTo(@Param("sourceId") long sourceId, @Param("cap") int cap);

  /** The newest publication date of the journal's works, dates more than 7 days ahead left out; null without any. */
  @Nullable LocalDate newestPublicationDate(@Param("sourceId") long sourceId);

  /** Rows {@code source_id}, {@code n}: how many of the works with these DOIs each journal holds (works without a journal left out). */
  List<Map<String, Object>> sourcesByDois(@Param("dois") List<String> dois);

  /** Rows state, text_level (may be null), n. */
  List<Map<String, Object>> countByStateAndTextLevel();
}
