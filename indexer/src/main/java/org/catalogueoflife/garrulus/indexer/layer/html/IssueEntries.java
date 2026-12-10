package org.catalogueoflife.garrulus.indexer.layer.html;

import java.util.List;

/** What an issue page gave: the parsed entries and the keys of the candidates that failed to parse. */
public record IssueEntries(List<Entry> entries, List<String> unparsed) {}
