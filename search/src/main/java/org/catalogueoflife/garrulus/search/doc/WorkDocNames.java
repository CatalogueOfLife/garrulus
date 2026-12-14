package org.catalogueoflife.garrulus.search.doc;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A name of a work, a nested object of the document.
 *
 * @param name     the name string's id, as a string
 * @param path     the ids of the name's taxon and its ancestors in the current release
 * @param group    the taxonomic group
 * @param main     a main subject of the work
 * @param title    occurs in the title
 * @param abstract_ occurs in the abstract (JSON key {@code abstract})
 * @param body     occurs in the body text or a heading
 * @param species  the name is a binomial, trinomial or abbreviated one
 * @param acts     the act types of the name's mentions
 */
public record WorkDocNames(String name, List<String> path, @Nullable String group, boolean main, boolean title,
    @JsonProperty("abstract") boolean abstract_, boolean body, boolean species, List<String> acts) {}
