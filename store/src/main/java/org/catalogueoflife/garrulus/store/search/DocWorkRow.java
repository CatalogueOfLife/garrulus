package org.catalogueoflife.garrulus.store.search;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the works index holds of a listed work's row: {@code listDate} is {@code work_list_date(publication_date,
 * first_seen_at)}, {@code feedDate} the first time the work became INDEXED (else the first sighting), {@code text}
 * the source of the {@code fts} column (title, English title, cleaned JATS abstract else abstract) as plain text.
 */
public record DocWorkRow(long id, @Nullable Long sourceId, @Nullable Integer year, @Nullable LocalDate listDate,
    Instant feedDate, @Nullable LocalDate publicationDate, Instant firstSeen, List<String> codes,
    List<String> taxgroups, boolean hasActs, boolean hasNames, @Nullable String language, String text) {}
