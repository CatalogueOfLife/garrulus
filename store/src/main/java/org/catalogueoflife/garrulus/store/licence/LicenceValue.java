package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Mirrors {@code licence_value}: a raw licence value as a layer delivered it, with the code last applied to the works
 * carrying it (null: maps to nothing) and the licence page it belongs to, if any.
 */
public record LicenceValue(int id, String value, @Nullable String code, @Nullable String pageKey,
    @Nullable Instant interpretedAt) {}
