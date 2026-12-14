package org.catalogueoflife.garrulus.store.search;

/** One value of a work: an identifier as {@code SCHEME:value} or an act type. */
public record DocIdRow(long workId, String value) {}
