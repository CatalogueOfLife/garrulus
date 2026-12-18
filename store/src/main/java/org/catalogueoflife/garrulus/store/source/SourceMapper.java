package org.catalogueoflife.garrulus.store.source;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface SourceMapper {

  /** Inserts the row (the id of the argument is ignored) and returns the generated id. */
  long insert(@Param("o") Source o);

  Source get(@Param("id") long id);

  /** {@link #get} with a row lock ({@code FOR UPDATE}) to the end of the transaction: a concurrent fold waits. */
  Source getForUpdate(@Param("id") long id);

  /** Updates all columns of the row with the argument's id and bumps modified. */
  int update(@Param("o") Source o);

  Source findByOpenalexId(@Param("id") String id);

  /**
   * Sources with the ISSN as linking or other ISSN, ordered by id. The argument is upper-cased; stored ISSNs are upper
   * case (normalised on write), so the lookup uses {@code source_issn_l_idx} and {@code source_issns_idx}.
   */
  List<Source> findByIssn(@Param("issn") String issn);

  /** ACTIVE (not ceased), active FOLLOWED sources that have been onboarded, ordered by id. */
  List<Source> listHarvestable();

  /**
   * Active FOLLOWED sources, onboarded or not, ordered by id: the journals the backfill imports. Includes ceased
   * journals: the snapshot backfill reads a file, not the journal.
   */
  List<Source> listBackfillable();

  /** ACTIVE (not ceased), active FOLLOWED sources not yet onboarded, ordered by id. */
  List<Source> listToOnboard();

  int setOnboarded(@Param("id") long id, @Param("at") Instant at);

  /** Records that the source's Crossref history ran to its end. */
  int setCrossrefHistoryDone(@Param("id") long id, @Param("at") Instant at);

  /** When the source's Crossref history last ran to its end; null when never. */
  @Nullable Instant crossrefHistoryDone(@Param("id") long id);

  int setLastHarvested(@Param("id") long id, @Param("at") Instant at);

  int setTier(@Param("id") long id, @Param("tier") String tier, @Param("active") boolean active,
      @Param("tierSetBy") String tierSetBy);

  /**
   * Inserts, or on an openalex_id conflict refreshes only the metadata columns. Never touches tier, active, origin,
   * tier_set_by or onboarded_at, nor a title an admin set ({@link #setTitleByAdmin}). Returns the id of the row.
   */
  long upsertSeed(@Param("o") Source o);

  /**
   * Sets the homepage only while the source has none and no admin ever set it (also not to empty); a null url writes
   * nothing. Returns 0 when nothing was written.
   */
  int setHomepageIfUnset(@Param("id") long id, @Param("url") String url);

  /**
   * Sources of any tier and state with an id above {@code afterId} that have no homepage and none an admin set (or
   * emptied), in id order: what {@code FILL_HOMEPAGES} reads.
   */
  List<Source> listWithoutHomepage(@Param("afterId") long afterId, @Param("limit") int limit);

  /** An admin's homepage (null empties it): written with {@code homepage_set_by} ADMIN, which the seeding then leaves alone. */
  int setHomepageByAdmin(@Param("id") long id, @Param("url") @Nullable String url);

  /**
   * An admin adds ISSNs to the source: upper-cased, unioned with the existing ones, sorted, and recorded in
   * {@code issns_added_by_admin} (and taken out of {@code issns_removed_by_admin}), so seeding, identification and folds
   * keep them. Writes only on a change; returns 0 for an unchanged row. Does not look at other sources.
   */
  int addIssns(@Param("id") long id, @Param("issns") List<String> issns);

  /**
   * An admin removes ISSNs (upper-cased before comparing) from the source's {@code issns}, clears {@code issn_l} when it
   * is one of them and records them in {@code issns_removed_by_admin} (taking them out of {@code issns_added_by_admin}),
   * so no other write brings them back; writes only on a change.
   */
  int removeIssns(@Param("id") long id, @Param("issns") List<String> issns);

  /** An admin's title: written with {@code title_set_by} ADMIN, which the seeding then leaves alone. */
  int setTitleByAdmin(@Param("id") long id, @Param("title") String title);

  /** ADMIN when an admin set the title, else null (also for an unknown id). */
  @Nullable String titleSetBy(@Param("id") long id);

  /**
   * An admin pins the level ({@code TAXONOMIC}, {@code SPECIES}, {@code BROAD} or {@code NONE}): written with
   * {@code level_set_by} ADMIN, which the measurement then leaves alone.
   */
  int setLevelByAdmin(@Param("id") long id, @Param("level") String level);

  /** Gives the level back to the measurement: {@code level_set_by} MEASURED, the level itself stays until the next one. */
  int releaseLevel(@Param("id") long id);

  /** The admin list: filtered and sorted as the query says, one page. */
  List<Source> adminList(@Param("f") AdminSourceQuery f, @Param("limit") int limit, @Param("offset") int offset);

  /** The number of rows {@link #adminList} would list without paging. */
  long adminCount(@Param("f") AdminSourceQuery f);

  /** The {@link AdminSourceFlags} of these sources, by id (an unknown id has no entry). */
  default List<AdminSourceFlags> adminFlags(List<Long> ids) {
    if (ids.isEmpty()) return List.of();
    return flagRows(ids).stream().map(r -> {
      List<String> origins = r.get("signal_origins") == null ? List.of()
          : List.of(((String) r.get("signal_origins")).split(","));
      Map<String, Long> routes = new java.util.LinkedHashMap<>();
      if (r.get("routes") != null) {
        for (String e : ((String) r.get("routes")).split(",")) {
          int c = e.indexOf(':');
          routes.put(e.substring(0, c), Long.parseLong(e.substring(c + 1)));
        }
      }
      return new AdminSourceFlags(((Number) r.get("id")).longValue(), (String) r.get("proposal"),
          Boolean.TRUE.equals(r.get("dormant")), Boolean.TRUE.equals(r.get("revival")),
          ((Number) r.get("registrations")).intValue(), origins, routes);
    }).toList();
  }

  List<Map<String, Object>> flagRows(@Param("ids") List<Long> ids);

  /** The active, not ceased candidate and followed journals by proposal (FOLLOW, EXCLUDE, UNFOLLOW, CEASE; none left out). */
  default Map<String, Long> proposalCounts() {
    Map<String, Long> out = new java.util.LinkedHashMap<>();
    for (Map<String, Object> r : proposalRows()) {
      out.put((String) r.get("proposal"), ((Number) r.get("n")).longValue());
    }
    return out;
  }

  List<Map<String, Object>> proposalRows();

  /**
   * An admin's override of the disciplines: {@code codes} (the first is the primary one; may be empty) with
   * discipline_set_by and discipline_source ADMIN.
   */
  int setDisciplinesByAdmin(@Param("id") long id, @Param("codes") List<String> codes);

  /** Gives the disciplines back to the derivation (the next {@code CATEGORISE_SOURCES} writes them). */
  int releaseDisciplines(@Param("id") long id);

  /**
   * Public listing: active FOLLOWED sources only (ceased ones too), optional exact levels (OR-ed; {@code ''} selects
   * journals without a level), publication status, title substring and collection slug (its member journals); by title.
   */
  List<Source> listPublic(@Param("q") @Nullable String q,
      @Param("levels") @Nullable List<String> levels, @Param("publicationStatus") @Nullable String publicationStatus,
      @Param("collection") @Nullable String collection, @Param("limit") int limit, @Param("offset") int offset);

  long countPublic(@Param("q") @Nullable String q,
      @Param("levels") @Nullable List<String> levels, @Param("publicationStatus") @Nullable String publicationStatus,
      @Param("collection") @Nullable String collection);

  /** Rows tier, n. */
  List<Map<String, Object>> countByTier();

  /**
   * Per source with at least {@code minWorks} indexed (INDEXED or NOTIFIED) works of year {@code fromYear} or later:
   * rows source_id and works (of any tier).
   */
  List<Map<String, Object>> categorisationBase(@Param("fromYear") int fromYear, @Param("minWorks") int minWorks);

  /**
   * Rows source_id, grp, n: the main-subject non-reference work_name rows of the recent indexed works per source and
   * per taxgroup ({@code byCode} false) or per code ({@code byCode} true); null groups and codes are left out.
   */
  List<Map<String, Object>> categorisationCounts(@Param("fromYear") int fromYear, @Param("byCode") boolean byCode);

  /**
   * Inserts a journal an admin adds without ISSN and OpenAlex id, from the argument's title, homepage and tier: origin
   * MANUAL, active, with {@code title_set_by}, {@code homepage_set_by} and {@code tier_set_by} ADMIN. Returns the id.
   */
  long insertManual(@Param("o") Source s);

  /** The ids of the sources whose title equals this one, case ignored (at most 20, by id). */
  List<Long> idsByTitle(@Param("title") String title);

  /** Sources whose homepage has this host (as {@link HomepageHost#of}: lower case, no {@code www.}), by id. */
  List<Source> listByHomepageHost(@Param("host") String host);

  /**
   * The journal with this title key ({@link JournalTitleKey#of}) whose homepage has this host: the identity of a
   * journal added without ISSN. Null when there is none or either argument is null.
   */
  default @Nullable Source findByTitleKeyAndHost(@Nullable String titleKey, @Nullable String host) {
    if (titleKey == null || host == null) return null;
    for (Source s : listByHomepageHost(host)) {
      if (titleKey.equals(JournalTitleKey.of(s.title()))) return s;
    }
    return null;
  }

  /** Sets the derived taxonomic focus columns (taxgroups, their shares and codes) and bumps modified. */
  int updateCategorisation(@Param("id") long id, @Param("taxgroups") String[] taxgroups,
      @Param("taxgroupSharesJson") String taxgroupSharesJson, @Param("codes") String[] codes);

  /**
   * The figures of every FOLLOWED journal with at least {@code minWorks} indexed (INDEXED or NOTIFIED) works of year
   * {@code fromYear} or later, ordered by id ({@link LevelBase}): species-level names per work (distinct names of kind
   * BINOMIAL, TRINOMIAL or ABBREVIATED outside the references, in the title or abstract), names of any rank per work
   * (the same, any kind but OTU) and the share of works with an act (a mention with an act type in a TITLE or ABSTRACT
   * block).
   */
  List<LevelBase> levelBase(@Param("fromYear") int fromYear, @Param("minWorks") int minWorks);

  /**
   * For every journal whose level comes from a sample ({@code level_basis} SAMPLE): its newest sample with at least
   * {@code minArticles} articles and both species and names per article, so a threshold change can be applied without
   * sampling again.
   */
  List<SampleLevelBase> sampleLevelBase(@Param("minArticles") int minArticles);

  /** The indexed (INDEXED or NOTIFIED) works of the source of year {@code fromYear} or later. */
  int countRecentIndexed(@Param("sourceId") long sourceId, @Param("fromYear") int fromYear);

  /**
   * Stores a measurement: the figures, the basis ({@code INDEX} or {@code SAMPLE}) and {@code level_measured_at} always,
   * the level only while {@code level_set_by} is MEASURED (an admin's pin stays). Returns 1 for a known source.
   */
  int writeLevel(@Param("id") long id, @Param("level") String level, @Param("speciesPerWork") float speciesPerWork,
      @Param("namesPerWork") float namesPerWork, @Param("actShare") float actShare, @Param("works") int works, @Param("basis") String basis);

  /** Sources with this linking ISSN, ordered by id. */
  List<Source> findByIssnL(@Param("issnL") String issnL);

  /**
   * Inserts a CANDIDATE (tier_set_by SEED) from the argument's openalexId, issnL, issns, title, publisher, host,
   * country and origin (default DISCOVERED); a missing title falls back to the first ISSN. Returns the id.
   */
  long insertCandidate(@Param("o") Source s);

  /**
   * Each null argument keeps the column; the ISSNs are unioned with the existing ones. Writes (and sets {@code
   * modified}) only when a value changes; returns 0 for an unchanged row.
   */
  int updateIdentity(@Param("id") long id, @Param("issnL") @Nullable String issnL,
      @Param("issns") List<String> issns, @Param("title") @Nullable String title,
      @Param("publisher") @Nullable String publisher, @Param("country") @Nullable String country,
      @Param("openalexId") @Nullable String openalexId, @Param("host") @Nullable String host);

  /** Sets OpenAlex's open-access flags; a null argument keeps the column. Writes only on a change. */
  int setOpenAccess(@Param("id") long id, @Param("isOa") @Nullable Boolean isOa,
      @Param("inDoaj") @Nullable Boolean inDoaj);

  /** Sets what DOAJ says about the journal (membership, discontinued date, successor ISSNs). Writes only on a change. */
  int setDoaj(@Param("id") long id, @Param("inDoaj") boolean inDoaj,
      @Param("discontinued") @Nullable LocalDate discontinued, @Param("successorIssns") List<String> successorIssns);

  /** True when any work belongs to the source. */
  boolean hasWorks(@Param("id") long id);

  /**
   * The loser's admin-added and admin-removed ISSNs and its homepage go to the survivor (the first part of a fold or merge,
   * {@code SourceFold.moveAll}): both lists are unioned, where they conflict the survivor's own decision stands, a removal of an ISSN
   * the survivor holds (as ISSN or ISSN-L) is not carried, and the survivor's ISSNs and ISSN-L follow the lists. A homepage fills an empty one, and an admin-set one replaces one no admin set (with its
   * {@code homepage_set_by}).
   */
  int carryAdminData(@Param("from") long from, @Param("to") long to);

  /**
   * A fold's or merge's moves of the loser's rows in one statement: its routes, raw classifications, samples,
   * registrations, layer coverage, sightings, follows, collection memberships, ZOBODAT series ({@code zobodat_series.source_id}) and {@code continued_by} references move to {@code to} (a route,
   * a classification scheme, a coverage layer, a follow or a collection membership the holder already has is dropped, as
   * is a membership of a collection that excludes the holder; the loser's collection exclusions move to the holder
   * unless it is a member of that collection; its signals move through
   * {@code SourceSignalMapper.moveAll}, its ISSNs through {@link #updateIdentity}). A registration that waited as a
   * candidate and lands on an EXCLUDED journal counts as a direct hit on it ({@code tier_at_identification}
   * EXCLUDED): no admin decided anything, so no "declined" mail. Call in a transaction, after {@link #carryAdminData}.
   * Returns the number of moved rows. The redirects of journals merged
   * into {@code from} ({@code source_redirect.to_id}) follow to {@code to}, so a later fold or merge of {@code from} keeps
   * them.
   */
  int moveToHolder(@Param("from") long from, @Param("to") long to);

  /**
   * A user who follows both journals keeps the survivor's follow when the removed journal is folded or merged away
   * ({@link #moveToHolder} drops the removed one), and with it a private feed token the removed follow had and the
   * kept one lacks: a feed reader subscribed with it goes on working. Call before {@link #moveToHolder}. Returns the
   * number of tokens kept. The token is unique, so it is cleared on the removed follow first.
   */
  default int keepFeedTokens(long from, long to) {
    List<Map<String, Object>> rows = feedTokensToKeep(from, to);
    for (Map<String, Object> r : rows) {
      clearFollowFeedToken(((Number) r.get("removed_follow")).longValue());
      setFollowFeedToken(((Number) r.get("survivor_follow")).longValue(), (String) r.get("token"));
    }
    return rows.size();
  }

  /** Rows {@code survivor_follow}, {@code removed_follow}, {@code token}: see {@link #keepFeedTokens}. */
  List<Map<String, Object>> feedTokensToKeep(@Param("from") long from, @Param("to") long to);

  int clearFollowFeedToken(@Param("id") long id);

  int setFollowFeedToken(@Param("id") long id, @Param("token") String token);

  /**
   * Journal merge: the survivor takes over the removed journal's harvest state, so that works moved to it are not
   * harvested or onboarded again from scratch: {@code onboarded_at} and {@code crossref_history_at} keep the survivor's
   * own value and else take the loser's, {@code last_harvested} is the later of the two. Returns 0 when nothing changes.
   * Call before {@link #deleteMerged}, while both rows exist.
   */
  int carryHarvestState(@Param("from") long from, @Param("to") long to);

  /**
   * Deletes the source while it is still a CANDIDATE whose tier no admin set (a concurrent promotion wins); its signals,
   * routes, raw rows, samples and coverage go with it (cascade). Returns 0 when it was not deleted.
   */
  int deleteFoldable(@Param("id") long id);

  /**
   * Journal merge: every work of {@code from} now belongs to {@code to} (works are only moved, never deduplicated).
   * Returns the number of moved works.
   */
  int moveWorks(@Param("from") long from, @Param("to") long to);

  /**
   * Journal merge: deletes the source whatever its tier or curation (what it holds cascades as in {@link
   * #deleteFoldable}; unlike a fold the journal may be followed). Returns 0 when it is gone already. Fails with a
   * foreign-key violation while a work (or a {@code continued_by} reference) still points at it: nothing is orphaned,
   * and the caller's transaction rolls back. Call {@link #addRedirect} first: the delete cascades to the redirects that
   * point at the removed source.
   */
  int deleteMerged(@Param("id") long id);

  /**
   * Journal merge: records that {@code from} (a source being removed) now lives on as {@code to}, and repoints every
   * redirect that led to {@code from} to {@code to}, so the table holds no chains. Call in the merge's transaction
   * before {@link #deleteMerged}, while both rows still exist. Throws IllegalArgumentException for {@code from ==
   * to}.
   */
  default void addRedirect(long from, long to) {
    if (from == to) {
      throw new IllegalArgumentException("A source cannot redirect to itself: " + from);
    }
    repointRedirects(from, to);
    insertRedirect(from, to);
  }

  /** The first half of {@link #addRedirect}. */
  int repointRedirects(@Param("from") long from, @Param("to") long to);

  /** The second half of {@link #addRedirect}; an existing redirect of {@code from} is replaced. */
  int insertRedirect(@Param("from") long from, @Param("to") long to);

  /**
   * The survivor of a source that was merged away and deleted, or null when {@code id} was never merged. One hop: the
   * table holds no chains.
   */
  @Nullable Long redirectOf(@Param("id") long id);

  /**
   * The journal of a public address: the source itself, or, when there is none (it was merged away), its survivor. The
   * redirect is looked up on a miss only, one indexed read.
   */
  default @Nullable Source getOrSurvivor(long id) {
    Source s = get(id);
    if (s != null) return s;
    Long to = redirectOf(id);
    return to == null ? null : get(to);
  }

  /** {@code id}, or its survivor when it was merged away (a filter by journal needs no row, only the id). */
  default long survivorOrSelf(long id) {
    Long to = redirectOf(id);
    return to == null ? id : to;
  }

  /** Every journal as a light row (id order) for the admin's duplicates page; no work is counted (see {@link #countWorks}). */
  List<SourceTitle> listTitles();

  /** The works of the given journals, one row per journal that has any (the others are absent). */
  List<SourceWorkCount> countWorks(@Param("ids") List<Long> ids);

  /**
   * Stores the candidate score and stamps candidate_scored_at, only when the score changed (the nightly rescore of every
   * candidate rewrites no unchanged row); returns 0 for an unchanged one.
   */
  int setCandidateScore(@Param("id") long id, @Param("score") float score);

  /**
   * Writes the derived disciplines unless an admin set them; empty {@code subfields} and null {@code primary}/{@code
   * source} clear them. Writes (and sets {@code modified}) only when a value changes; returns 0 for an admin-set
   * source and for an unchanged one.
   */
  int updateDisciplines(@Param("id") long id, @Param("subfields") List<String> subfields,
      @Param("primary") @Nullable String primary, @Param("source") @Nullable String source);

  /** Ids of the sources whose disciplines are derived (not set by an admin). */
  List<Long> listDerivedDisciplineIds();

  /**
   * Sets the publication status as an admin decision (status_set_by ADMIN and status_changed now when the status changes; a repeat of the current status only updates the details). CEASED stores the
   * reason, last issue year and successor (each may be null except the reason) and ends a dormancy proposal; ACTIVE
   * clears all three. Returns 0 for an unknown source.
   */
  int setPublicationStatus(@Param("id") long id, @Param("status") String status,
      @Param("reason") @Nullable String reason, @Param("lastIssueYear") @Nullable Integer lastIssueYear,
      @Param("continuedBy") @Nullable Long continuedBy);

  /** The ids among {@code ids} whose publication status is CEASED. */
  List<Long> ceasedAmong(@Param("ids") List<Long> ids);

  /**
   * Per active FOLLOWED source of ACTIVE publication status with works (one pass over its works, years outside 1000..2100 ignored): rows id, last_pub (the latest publication date, a work known by its year
   * only counting from 31 December), recent (works published in the 3 years up to last_pub), dormant_since,
   * dormant_dismissed_at, doaj_discontinued and successor_issns.
   */
  List<Map<String, Object>> dormancyBase();

  /** Sets (or with null clears) the dormancy proposal: since date and evidence JSON. */
  int setDormancy(@Param("id") long id, @Param("since") @Nullable LocalDate since,
      @Param("evidence") @Nullable String evidence);

  /** Dismisses a dormancy proposal: clears it and stamps dormant_dismissed_at, which hides it for a year. */
  int dismissDormant(@Param("id") long id);

  /** Clears the dormancy proposal of every source that is no longer an active FOLLOWED ACTIVE-status one; returns the count. */
  int clearDormancyOfCeased();

  /** The languages of the journal (ISO 639-1 codes, from DOAJ); empty when none are known. */
  List<String> languages(@Param("id") long id);

  /** Sets the languages of the journal; writes only on a change. */
  int setLanguages(@Param("id") long id, @Param("languages") List<String> languages);
}
