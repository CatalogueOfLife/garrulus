package org.catalogueoflife.garrulus.web.api.public_.dto;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** The categorisation fields of a public source (an active FOLLOWED journal); {@code level} is TAXONOMIC, SPECIES or BROAD, null when none was measured. */
public record SourceItem(long id, String title, @Nullable String publisher, @Nullable String level,
    @Nullable String primarySubfield, List<String> subfields, List<String> taxgroups, List<String> codes,
    @Nullable String oaModel, @Nullable String country, @Nullable Float speciesPerWork, @Nullable Float actShare,
    @Nullable Integer worksPerYear, String publicationStatus, @Nullable String ceasedReason,
    @Nullable Integer lastIssueYear, @Nullable SourceRef continuedBy) {}
