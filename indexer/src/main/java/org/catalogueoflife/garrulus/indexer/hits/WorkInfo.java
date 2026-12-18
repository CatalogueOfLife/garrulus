package org.catalogueoflife.garrulus.indexer.hits;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The work facts the subscription rules need; textLevel is FULLTEXT, ABSTRACT_ONLY, TITLE_ONLY or NO_TEXT;
 * {@code collections} are the slugs of the collections the work's journal is a member of.
 */
public record WorkInfo(long id, @Nullable Long sourceId, String textLevel, List<String> collections) {}
