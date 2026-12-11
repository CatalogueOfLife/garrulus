package org.catalogueoflife.garrulus.store.stats;

/**
 * The outbound counters of one limiter key ({@code HOST}) or step ({@code STEP}) over one or more summary periods:
 * calls (requests let through, or step calls), hits (steps that found something), the wait for the host's slot (total
 * and longest), time on the wire or of the call, retries and answers by class, and the requests refused at once
 * because the service was held down ({@code failFast}, not counted in {@code calls}). Times in milliseconds.
 */
public record HttpStatRow(String kind, String key, long calls, long hits, long waitMs, long maxWaitMs, long timeMs,
    long retries, long ok, long clientErrors, long serverErrors, long ioErrors, long failFast) {
}
