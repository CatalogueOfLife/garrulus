package org.catalogueoflife.garrulus.web.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

/**
 * Keeps the ORCID authorization request in the session, as Spring does, but a session opened only for it ends after
 * {@link #PENDING} without a request: every GET of {@code /oauth2/authorization/orcid}, a crawler's too, would otherwise
 * leave a row in {@code spring_session} for 30 days. {@link CurrentUser#keepSession} gives a session that signs in the
 * full time.
 */
final class OrcidRequestRepository implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

  /** Long enough to register an ORCID iD on the way. */
  static final Duration PENDING = Duration.ofMinutes(30);

  private final HttpSessionOAuth2AuthorizationRequestRepository delegate =
      new HttpSessionOAuth2AuthorizationRequestRepository();

  @Override
  public @Nullable OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
    return delegate.loadAuthorizationRequest(request);
  }

  @Override
  public void saveAuthorizationRequest(@Nullable OAuth2AuthorizationRequest authorizationRequest,
      HttpServletRequest request, HttpServletResponse response) {
    boolean had = request.getSession(false) != null;
    delegate.saveAuthorizationRequest(authorizationRequest, request, response);
    HttpSession session = request.getSession(false);
    if (!had && session != null) {
      session.setMaxInactiveInterval((int) PENDING.toSeconds());
    }
  }

  @Override
  public @Nullable OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
      HttpServletResponse response) {
    return delegate.removeAuthorizationRequest(request, response);
  }
}
