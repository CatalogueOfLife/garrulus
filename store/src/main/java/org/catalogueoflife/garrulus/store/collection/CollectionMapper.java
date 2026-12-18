package org.catalogueoflife.garrulus.store.collection;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

/**
 * Collections of journals and their members, rules and exclusions (V35,
 * {@code docs/archive/specs/2026-12-18-collections-design.md}). Member origins: {@code ADMIN} (by hand), {@code RULE}
 * (a curated collection's domain rule), {@code DOMAIN} (a DOMAIN collection's rebuild), {@code ZOBODAT}.
 */
@Mapper
public interface CollectionMapper {

  /** The collections of that kind ({@code CURATED}, {@code DOMAIN}), or all when null, sorted by title. */
  List<Collection> list(@Param("kind") @Nullable String kind);

  @Nullable Collection bySlug(@Param("slug") String slug);

  /** Inserts the collection ({@code c.id()} is ignored) and returns its new id. */
  long insert(@Param("c") Collection c);

  /** Sets title, description, homepage and titleSetByAdmin; slug, kind and domain never change. */
  void update(@Param("c") Collection c);

  /** Deletes the collection with its members, rules and exclusions, and the follows ({@code COLLECTION} subscriptions) of its slug. */
  void delete(@Param("id") long id);

  /** All member journals, public or not, ordered by id. */
  List<Long> memberIds(@Param("collectionId") long collectionId);

  /** The members that are public: active and FOLLOWED. */
  int publicMemberCount(@Param("collectionId") long collectionId);

  /** The ids of the public members (active and FOLLOWED), ordered by id. */
  List<Long> publicMemberIds(@Param("collectionId") long collectionId);

  /** The number of public members of each collection that has any; the others are not listed. */
  List<CollectionCount> publicMemberCounts();

  /** The collections the journal is a member of, sorted by title. */
  List<Collection> forSource(@Param("sourceId") long sourceId);

  /** The origin of the journal's membership, or null when it is not a member. */
  @Nullable String memberOrigin(@Param("collectionId") long collectionId, @Param("sourceId") long sourceId);

  /** Adds a member; a journal that is a member already keeps its row and origin. */
  void addMember(@Param("collectionId") long collectionId, @Param("sourceId") long sourceId, @Param("origin") String origin);

  /** Sets the origin of a membership (an admin's add of a RULE or ZOBODAT member makes it ADMIN); 0 when no member. */
  int setMemberOrigin(@Param("collectionId") long collectionId, @Param("sourceId") long sourceId,
      @Param("origin") String origin);

  void removeMember(@Param("collectionId") long collectionId, @Param("sourceId") long sourceId);

  /**
   * Makes the members of that origin exactly {@code sourceIds}: members of the origin not in the list are deleted, the
   * others are added. Members of other origins, and journals the collection excludes, are never touched or added.
   */
  void replaceMembers(@Param("collectionId") long collectionId, @Param("origin") String origin,
      @Param("sourceIds") List<Long> sourceIds);

  /** The rule domains, sorted. */
  List<String> rules(@Param("collectionId") long collectionId);

  /** Replaces the rule domains as a whole. */
  void setRules(@Param("collectionId") long collectionId, @Param("domains") List<String> domains);

  void exclude(@Param("collectionId") long collectionId, @Param("sourceId") long sourceId);

  void unexclude(@Param("collectionId") long collectionId, @Param("sourceId") long sourceId);

  /** The excluded journals, ordered by id. */
  List<Long> exclusions(@Param("collectionId") long collectionId);

  /** Every journal that has a website host, ordered by id (a merged-away journal is deleted, so none is left out). */
  List<SourceHost> sourceHosts();

  /**
   * Takes the transaction-level advisory lock of the collections rebuild, waiting while another transaction holds it;
   * call inside a transaction, the lock is released at its end.
   */
  void lockRebuild();
}
