package org.catalogueoflife.garrulus.store.registry;

import org.jspecify.annotations.Nullable;

/**
 * The newest samples of the active, not ceased journals of one tier: how many journals the tier has, how many of them
 * have a newest sample of enough articles ({@code sampled}), the percentiles of names per article over those, and how
 * many of those have at least the given share of articles with an act ({@code withActs}). The percentiles are null
 * when none is sampled.
 */
public record SampleStats(String tier, long journals, long sampled, @Nullable Double p10, @Nullable Double p25,
    @Nullable Double p50, @Nullable Double p75, @Nullable Double p90, long withActs) {
}
