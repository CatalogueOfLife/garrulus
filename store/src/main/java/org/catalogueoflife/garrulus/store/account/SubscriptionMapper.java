package org.catalogueoflife.garrulus.store.account;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface SubscriptionMapper {

  /** Oldest first. */
  List<Subscription> listByUser(@Param("userId") long userId);

  int countByUser(@Param("userId") long userId);

  /** Inserts the row (id and created ignored) and returns the generated id; a duplicate (user, type, target) violates the unique key. */
  long insert(@Param("o") Subscription o);

  /** Updates label, options, filters, since_year and paused of the row {@code o.id} of user {@code o.userId}. */
  int update(@Param("o") Subscription o);

  int delete(@Param("id") long id, @Param("userId") long userId);

  @Nullable Subscription byFeedToken(@Param("token") String token);

  int setFeedToken(@Param("id") long id, @Param("token") String token);

  /**
   * Account merge: moves every subscription of {@code fromUserId} to {@code toUserId}. Of two with the same (type,
   * target) the older one (created, then id) stays with its options, whichever account it was on; the hits of the
   * other move to it unless it already has that (work, kind), and the other is deleted with its remaining hits. Not
   * limited by the per-user cap. Call it inside a transaction.
   */
  default void merge(long fromUserId, long toUserId) {
    moveHitsOfDuplicates(fromUserId, toUserId);
    deleteNewerDuplicates(fromUserId, toUserId);
    reassign(fromUserId, toUserId);
  }

  /** Step 1 of {@link #merge}: the newer duplicate's hits move to the older one where the unique key allows. */
  int moveHitsOfDuplicates(@Param("fromUserId") long fromUserId, @Param("toUserId") long toUserId);

  /** Step 2 of {@link #merge}: deletes the newer of each duplicate pair (cascading its remaining hits). */
  int deleteNewerDuplicates(@Param("fromUserId") long fromUserId, @Param("toUserId") long toUserId);

  /** Step 3 of {@link #merge}: the remaining subscriptions change owner. */
  int reassign(@Param("fromUserId") long fromUserId, @Param("toUserId") long toUserId);

  // The XR switch is the one writer of target_status, xr_note, xr_note_at, previous_target and, for a move, target.

  /**
   * The {@code TAXON} subscriptions (paused ones too) to check against the release: those not noted since
   * {@code notedSince} that are flagged MISSING or whose id is not proven present. An id is proven present when a
   * {@code name_match} row of the release has it as usage id, or the taxon path of a {@code work_name} row of a work
   * placed in the release contains it (both indexed). {@code present} tells which of the two kinds a row is.
   */
  List<TaxonFollow> taxonFollowsToCheck(@Param("releaseKey") int releaseKey,
      @Param("notedSince") java.time.Instant notedSince);

  /**
   * Moves the follow from {@code from} to {@code to}: previous_target from, target_status MOVED, the note, now.
   * Returns 0 and changes nothing if its target is no longer {@code from} or its user follows {@code to} already.
   */
  int moveTarget(@Param("id") long id, @Param("from") String from, @Param("to") String to, @Param("note") String note);

  /** Sets target_status MISSING and the note, now, if the target is still {@code target}. */
  int flagMissing(@Param("id") long id, @Param("target") String target, @Param("note") String note);

  /** A MISSING follow whose taxon is back: target_status OK, note cleared. */
  int clearMissing(@Param("id") long id, @Param("target") String target);

  /**
   * Unpaused subscriptions of any user whose (type, target) is one of the keys: SOURCE by {@code sourceId}, COLLECTION
   * by the collections {@code sourceId} is a member of, TAXON by {@code taxonIds}, NAME by {@code nameIds}, TAXGROUP by
   * {@code taxgroups}. Null or empty key lists match nothing.
   */
  default List<Subscription> candidates(@Nullable String sourceId, @Nullable List<String> taxonIds,
      @Nullable List<String> nameIds, @Nullable List<String> taxgroups) {
    return candidates(sourceId, taxonIds, nameIds, taxgroups, false);
  }

  /** As {@link #candidates(String, List, List, List)}, with paused subscriptions too when {@code includePaused}. */
  List<Subscription> candidates(@Param("sourceId") @Nullable String sourceId,
      @Param("taxonIds") @Nullable List<String> taxonIds, @Param("nameIds") @Nullable List<String> nameIds,
      @Param("taxgroups") @Nullable List<String> taxgroups, @Param("includePaused") boolean includePaused);

  /** Whether any unpaused subscription asks for papers since {@code year} or an earlier year ({@code since_year}). */
  boolean anySince(@Param("year") int year);

  /**
   * A retired discipline: the {@code subfield} filter of every follow that has {@code from} becomes {@code to}; the
   * note is written only on follows with target_status OK (the others keep the xr_note of their moved or missing
   * taxon). Returns the changed count.
   */
  int rewriteDiscipline(@Param("from") String from, @Param("to") String to, @Param("note") String note);

  /**
   * Notes a source's change (it ceased) on every SOURCE follow of it, paused ones too: xr_note and xr_note_at now, so
   * the next digest prints it once. Returns the count.
   */
  int noteSourceFollows(@Param("sourceId") long sourceId, @Param("note") String note);
}
