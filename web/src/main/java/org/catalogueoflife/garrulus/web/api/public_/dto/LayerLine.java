package org.catalogueoflife.garrulus.web.api.public_.dto;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** One harvest layer that saw the work: when, the record's page if the work has the layer's identifier, what it gave. */
public record LayerLine(String layer, String label, Instant firstSeen, @Nullable String url, List<String> roles) {}
