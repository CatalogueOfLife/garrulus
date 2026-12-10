package org.catalogueoflife.garrulus.store.content;

import org.jspecify.annotations.Nullable;

/**
 * A link that may lead to the PDF of a work, as a route or layer found it. {@code origin} is one of OPENALEX, CROSSREF,
 * OAI, EUROPEPMC, FEED, PAGE, MAGTECH, ZENODO, DATACITE, LANDING; {@code repository} marks a link served by a
 * repository (Zenodo, an institutional repository) rather than a publisher. The caller normalises the URL.
 */
public record PdfCandidate(String url, String origin, @Nullable String licence, boolean repository) {
}
