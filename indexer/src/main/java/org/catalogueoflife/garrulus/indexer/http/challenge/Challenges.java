package org.catalogueoflife.garrulus.indexer.http.challenge;

import java.time.Clock;

/**
 * What {@code PoliteHttp} needs to answer the bot challenges of consented hosts: who is consented, their cookies, the
 * solver and where unsolved challenges are reported. {@link #NONE} (no host listed) changes nothing: no cookie header,
 * no solving.
 */
public record Challenges(ChallengeHosts hosts, ChallengeCookies cookies, AnubisSolver solver,
    ChallengeNotices notices) {

  public static final Challenges NONE = new Challenges(ChallengeHosts.NONE,
      new ChallengeCookies(ChallengeHosts.NONE, Clock.systemUTC()), new AnubisSolver(), ChallengeNotices.NONE);

  public static Challenges of(ChallengeHosts hosts, Clock clock, AnubisSolver solver, ChallengeNotices notices) {
    return hosts.isEmpty() ? NONE : new Challenges(hosts, new ChallengeCookies(hosts, clock), solver, notices);
  }
}
