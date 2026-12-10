package org.catalogueoflife.garrulus.web.api.public_.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Where a work came from: the layers that saw it in the order first seen, and the label of an abstract or a full
 * text that no layer line carries (an abstract top-up, a content route that is no layer).
 */
public record Provenance(List<LayerLine> layers, @JsonProperty("abstract") @Nullable String abstractSource,
    @Nullable String fulltext) {}
