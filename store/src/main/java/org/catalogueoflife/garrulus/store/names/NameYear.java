package org.catalogueoflife.garrulus.store.names;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/** The indexed works of a year (null: without one) that mention a name, and the earliest of them by publication date. */
public record NameYear(@Nullable Integer year, long works, long firstWork, @Nullable LocalDate firstDate) {}
