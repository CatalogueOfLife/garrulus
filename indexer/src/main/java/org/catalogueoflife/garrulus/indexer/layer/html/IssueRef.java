package org.catalogueoflife.garrulus.indexer.layer.html;

import java.net.URI;
import org.catalogueoflife.garrulus.indexer.layer.html.kit.PartialDate;
import org.jspecify.annotations.Nullable;

/** One issue of a site's listing: a stable key, its page, and a label and date when the listing gives them. */
public record IssueRef(String key, URI url, @Nullable String label, @Nullable PartialDate date) {}
