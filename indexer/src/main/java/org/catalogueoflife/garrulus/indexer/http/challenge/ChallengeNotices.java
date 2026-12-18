package org.catalogueoflife.garrulus.indexer.http.challenge;

/** Where a challenge that Garrulus could not answer is reported (an admin notice, one a day per host). */
@FunctionalInterface
public interface ChallengeNotices {

  ChallengeNotices NONE = (host, outcome, detail) -> { };

  /**
   * {@code host}: the listed host ({@link ChallengeHosts}); {@code outcome}: {@code UNSUPPORTED} or {@code FAILED};
   * {@code detail}: why, for the admins (never a cookie or token).
   */
  void unsolved(String host, AnubisSolver.Outcome outcome, String detail);
}
