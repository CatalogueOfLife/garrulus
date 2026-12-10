package org.catalogueoflife.garrulus.indexer.layer.html;

import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Holds an issue read by an adapter to its {@link Expectations}, so that a site redesign is noticed by the first visit
 * that meets it and not by a slow decline of the data. Every method answers null when all is well, else the reason in
 * words for the route's {@code last_error} and the admin notice.
 */
public final class ExpectationCheck {

  /** From this many new candidates the parse rate decides; with fewer, one new parsed entry is enough. */
  private static final int RATE_FROM = 5;

  private ExpectationCheck() {}

  /**
   * The check of an issue that is complete and was read in full: {@link #check(Expectations, IssueEntries, Set, Set,
   * int, boolean)}.
   */
  public static @Nullable String check(Expectations x, IssueEntries read, Set<String> knownKeys,
      Set<String> knownUnparsed) {
    return check(x, read, knownKeys, knownUnparsed, 0, false);
  }

  /**
   * @param knownKeys keys of entries stored on an earlier visit
   * @param knownUnparsed candidate keys that failed on an earlier visit (they are not held against this one)
   * @param kept stored entries the adapter did not read again ({@link SiteContext#known}): they count toward the
   *     minimum, the other rules hold the entries read
   * @param growing the issue is the newest of a listing of several: it may still be filling up (a volume that grows
   *     through its year), so it is not held to {@link Expectations#minEntries()}; every other rule applies
   */
  public static @Nullable String check(Expectations x, IssueEntries read, Set<String> knownKeys,
      Set<String> knownUnparsed, int kept, boolean growing) {
    var entries = read.entries();
    int total = entries.size() + kept;
    if (!growing && total < x.minEntries()) return total + " entries (expected at least " + x.minEntries() + ")";
    int n = entries.size();

    long untitled = entries.stream().filter(e -> e.title() == null || e.title().isBlank()).count();
    if (untitled > 0) return "title missing on " + untitled + " of " + n + " entries";

    if (x.authorsFill() > 0) {
      long with = entries.stream().filter(e -> !e.authors().isEmpty()).count();
      if (n > 0 && (double) with / n < x.authorsFill()) return fill("authors", with, n, x.authorsFill());
    }
    if (x.linkFill() > 0) {
      long with = entries.stream().filter(e -> e.articleUrl() != null || e.pdfUrl() != null).count();
      if (n > 0 && (double) with / n < x.linkFill()) return fill("links", with, n, x.linkFill());
    }

    // an entry without a key can never become a work: it counts as a new candidate that failed
    long keyless = entries.stream().filter(e -> e.key() == null).count();
    long newParsed = entries.stream().filter(e -> e.key() != null && !knownKeys.contains(e.key())).count();
    long newUnparsed = keyless + read.unparsed().stream().filter(k -> !knownUnparsed.contains(k)).count();
    long candidates = newParsed + newUnparsed;
    if (candidates >= RATE_FROM) {
      if ((double) newParsed / candidates < x.parseRate()) {
        return "parsed " + newParsed + " of " + candidates + " new candidates (expected "
            + Math.round(x.parseRate() * 100) + "%)";
      }
    } else if (newUnparsed > 0 && newParsed == 0) {
      return "none of " + newUnparsed + " new candidates parsed";
    }

    if (x.keyPattern() != null) {
      for (var e : entries) {
        String key = e.key();
        if (key != null && !x.keyPattern().matcher(key).matches()) {
          return "key " + key + " does not match " + x.keyPattern().pattern();
        }
      }
    }
    return null;
  }

  /** @param before the number of issues the last visit listed, null on the first */
  public static @Nullable String listing(int count, @Nullable Integer before) {
    if (count == 0) return "no issues listed";
    if (before != null && count < before) return count + " issues listed, was " + before;
    return null;
  }

  private static String fill(String what, long with, int n, double expected) {
    return what + " on " + Math.round(100.0 * with / n) + "% of " + n + " entries (expected "
        + Math.round(expected * 100) + "%)";
  }
}
