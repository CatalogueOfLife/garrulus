package org.catalogueoflife.garrulus.store.zobodat;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A publication series of zobodat.at ({@code zobodat_series}, V36). {@code volumes} is the JSON list read from the
 * series page, newest first ({@code [{"id","label","year","title"}]}); {@code newestYear} and {@code oldestYear} are the
 * years seen on the pages read (the oldest is not the series' first year). {@code sourceId} is the journal the series is
 * mapped to. {@code readAt} is null while the series is only listed in the index. {@code outcome} says how the journal
 * was found ({@code ISSN}, {@code SERIES}, {@code TITLE}, {@code NEW}) or why there is none ({@code NO_VOLUMES},
 * {@code GONE}). {@code ceaseProposed}: the newest volume is before {@code garrulus.first-year}. {@code error}: why the last attempt to read
 * the page failed, null after a successful read. {@code adminSet}: an admin moved or detached the series, so the weekly job
 * never maps it again (a detached one, with no journal, is not read either).
 */
public record ZobodatSeries(
    int seriesId,
    String title,
    List<String> issns,
    @Nullable String homepage,
    String volumes,
    @Nullable Integer newestYear,
    @Nullable Integer oldestYear,
    @Nullable Long sourceId,
    @Nullable String outcome,
    boolean ceaseProposed,
    Instant firstSeen,
    Instant lastSeen,
    @Nullable Instant readAt,
    Instant lastChanged,
    @Nullable String error,
    boolean adminSet) {}
