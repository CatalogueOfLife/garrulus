package org.catalogueoflife.garrulus.search.admin;

/** The disk of one Elasticsearch data node, in bytes, and the number of shards it holds ({@code _cat/allocation}). */
public record NodeDisk(String node, long totalBytes, long usedBytes, long availBytes, int shards) {
}
