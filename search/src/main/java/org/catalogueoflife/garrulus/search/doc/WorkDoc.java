package org.catalogueoflife.garrulus.search.doc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The Elasticsearch document of a listed work; every field is a property of {@code works-index.json} (the mapping is
 * strict). The ES document id is the work id.
 *
 * @param source          the journal's id
 * @param listDate        {@code work_list_date(publication_date, first_seen_at)}, the sort key of the lists
 * @param feedDate        when the work first became INDEXED (else first seen), the feeds' date
 * @param codes           nomenclatural codes of the work's main names
 * @param taxgroups       taxonomic groups of the work's main names
 * @param identifiers     {@code SCHEME:value}
 * @param actTypes        act types of the work's mentions
 * @param text            title, English title and abstract, searched as full text
 * @param names           the names outside the references
 * @param refNames        ids of the names that occur only in the references
 */
public record WorkDoc(long id, @Nullable Long source, @Nullable Integer year, @Nullable LocalDate listDate,
    Instant feedDate, @Nullable LocalDate publicationDate, Instant firstSeen, List<String> codes,
    List<String> taxgroups, boolean hasActs, boolean hasNames, @Nullable String language, List<String> identifiers,
    List<String> actTypes, String text, List<WorkDocNames> names, List<String> refNames) {

  /** The same document under another id (the scale test writes copies of the works under offset ids). */
  public WorkDoc withId(long newId) {
    return new WorkDoc(newId, source, year, listDate, feedDate, publicationDate, firstSeen, codes, taxgroups, hasActs,
        hasNames, language, identifiers, actTypes, text, names, refNames);
  }
}
