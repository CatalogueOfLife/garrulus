package org.catalogueoflife.garrulus.finder.service;

import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.api.FinderInfo;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.jspecify.annotations.Nullable;

/**
 * Body of {@code POST /v1/find}.
 *
 * @param expect the finder the caller wants: every property given has to be this finder's, else 409
 */
public record FindRequest(Document document, @Nullable FinderOptions options, @Nullable FinderInfo expect) {}
