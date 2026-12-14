package org.catalogueoflife.garrulus.store.search;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A {@code work_name} of a listed work as the index holds it: {@code species} is the name's kind (binomial, trinomial
 * or abbreviated), {@code body} that it occurs in the body text or a heading.
 */
public record DocNameRow(long workId, long nameStringId, List<String> taxonPath, @Nullable String taxgroup,
    boolean mainSubject, boolean onlyReference, boolean inTitle, boolean inAbstract, boolean body, boolean species,
    List<String> actTypes) {}
