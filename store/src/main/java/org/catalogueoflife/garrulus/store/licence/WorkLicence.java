package org.catalogueoflife.garrulus.store.licence;

import java.time.Instant;

/** A row of {@code work_licence} with its value: the {@code ord}-th licence value a layer gave the work. */
public record WorkLicence(long workId, String layer, short ord, int valueId, String value, Instant seen) {}
