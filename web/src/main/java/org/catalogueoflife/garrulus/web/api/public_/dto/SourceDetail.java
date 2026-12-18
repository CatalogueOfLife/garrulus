package org.catalogueoflife.garrulus.web.api.public_.dto;

import java.util.List;
import org.catalogueoflife.garrulus.store.ident.IdentifierLink;
import org.catalogueoflife.garrulus.store.lang.LanguageYear;
import org.catalogueoflife.garrulus.store.names.YearCount;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * The categorisation fields of a source, its taxgroup shares and its listed works per year and its 10 most recent indexed works;
 * {@code homepage} only when it is an http(s) URL with a host;
 * {@code collections} are the collections the journal is a member of, by title.
 */
public record SourceDetail(long id, String title, @Nullable String publisher, @Nullable String issnL,
    @Nullable String level, @Nullable String primarySubfield, List<String> subfields, List<String> taxgroups,
    @Nullable JsonNode taxgroupShares, List<String> codes, @Nullable String oaModel, @Nullable String country,
    @Nullable Float speciesPerWork, @Nullable Float actShare, @Nullable Integer worksPerYear,
    String publicationStatus, @Nullable String ceasedReason, @Nullable Integer lastIssueYear,
    @Nullable SourceRef continuedBy, List<YearCount> years, List<WorkSummary> recentWorks,
    List<IdentifierLink> identifiers, List<LanguageYear> languages, @Nullable String homepage,
    List<CollectionRef> collections) {}
