package org.catalogueoflife.garrulus.store.registry;

import java.util.List;
import java.util.TreeSet;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.jspecify.annotations.Nullable;

@Mapper
public interface IssnLinkMapper {

  /** The linking ISSN of the ISSN, null when the table does not know it. */
  @Nullable String issnL(@Param("issn") String issn);

  /** Every ISSN linked to the ISSN-L, ordered. */
  List<String> siblings(@Param("issnL") String issnL);

  /**
   * Upserts {@code issn_link} from the session temp table {@code issn_link_load(issn, issn_l)} (filled by the ISSN-L
   * refresh with COPY) and returns the number of rows written.
   */
  long upsertFromTemp();

  /** Takes the transaction-level advisory lock of the key (released at commit or rollback; at once without one). */
  int lock(@Param("key") String key);

  /**
   * Takes the identity locks of every key (each normalised ISSN, each ISSN-L the table knows, the OpenAlex id) in sorted
   * order: the one lock order of everything that writes a journal's identity (the indexer's {@code IdentityLocks} and the
   * admin's ISSN edits). Call inside a transaction. Returns the first ISSN-L the table knows, or null.
   */
  default @Nullable String lockIdentity(List<String> issns, @Nullable String openalexId) {
    return lockIdentity(issns, openalexId == null ? List.of() : List.of(openalexId));
  }

  /**
   * As {@link #lockIdentity(List, String)} with several OpenAlex ids (a journal's own id and its aliases): the same
   * sorted lock set, every id as {@code oa:<id>}.
   */
  default @Nullable String lockIdentity(List<String> issns, List<String> openalexIds) {
    TreeSet<String> keys = new TreeSet<>();
    String issnL = null;
    for (String issn : issns) {
      keys.add("issn:" + issn);
      String l = issnL(issn);
      if (l != null) {
        keys.add("issnl:" + l);
        if (issnL == null) issnL = l;
      }
    }
    for (String openalexId : openalexIds) keys.add("oa:" + openalexId);
    for (String key : keys) lock("registry:" + key);
    return issnL;
  }
}
