package org.catalogueoflife.garrulus.store.registry;

import org.jspecify.annotations.Nullable;

/**
 * The newest samples of the active, not ceased journals of one follow state: how many journals the state has, how many
 * of them have a newest sample with a species count and enough articles ({@code sampled}), the percentiles of species
 * per article over those, how many of those have at least the given share of articles with an act
 * ({@code withActs}), and how many of the journals have each measured level (the last five figures; {@code unmeasured}
 * has none). The percentiles are null when none is sampled.
 */
public record SampleStats(String tier, long journals, long sampled, @Nullable Double p10, @Nullable Double p25,
    @Nullable Double p50, @Nullable Double p75, @Nullable Double p90, long withActs, long taxonomic, long species,
    long broad, long none, long unmeasured) {
}
