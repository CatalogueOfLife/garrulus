package org.catalogueoflife.garrulus.store.registry;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * The aggregate of one sampling of a candidate journal, mirrors {@code source_sample}: the route the articles came
 * from (null when none yielded any), how many articles were read, how many had an abstract, the averages the finder
 * found ({@code speciesPerArticle}: the mean number of distinct species-level names, binomial, trinomial or
 * abbreviated, null in samples taken before levels) and the taxonomic groups as JSON ({@code {"group":share}}). Of the
 * sample articles only their titles are kept, as JSON {@code [{"title","names","act"}]} (the distinct names the finder
 * found in title and abstract, and whether it found an act), newest first. The id and {@code sampledAt} are ignored on insert.
 */
public record SourceSample(
    long id,
    long sourceId,
    @Nullable Instant sampledAt,
    @Nullable String route,
    int articles,
    int withAbstract,
    @Nullable Float namesPerArticle,
    @Nullable Float speciesPerArticle,
    @Nullable Float actShare,
    String taxgroups,
    @Nullable String error,
    String titles) {
}
