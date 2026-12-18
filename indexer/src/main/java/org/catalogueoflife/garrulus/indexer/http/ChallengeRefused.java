package org.catalogueoflife.garrulus.indexer.http;

import java.net.URI;

/**
 * An answer that is an Anubis page (its bot challenge, or its deny or error page) that was not answered: the host is
 * not in {@code garrulus.http.challenge-hosts}, solving it is paused for the hour after a failure, or the answer failed.
 * Anubis serves its page with status 200, but it is a refusal of the host, never content: not retryable, status 403
 * (the 4xx a caller already treats as a refusal: an HTML issue fails and stores nothing). {@link #uri()} is the page
 * (secret query parameters masked).
 */
public class ChallengeRefused extends HttpProblem {

  public ChallengeRefused(URI page, String why) {
    super(page, 403, false, "Bot challenge not answered (" + why + "): " + page, null);
  }
}
