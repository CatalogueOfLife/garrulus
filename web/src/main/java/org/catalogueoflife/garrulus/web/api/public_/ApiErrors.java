package org.catalogueoflife.garrulus.web.api.public_;

import java.util.LinkedHashMap;
import java.util.Map;
import org.catalogueoflife.garrulus.search.SearchUnavailableException;
import org.catalogueoflife.garrulus.web.auth.MeController;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/** Small JSON error bodies {status, error}, error being the reason, for the public API and the account API. */
@RestControllerAdvice(basePackageClasses = {ApiErrors.class, MeController.class, org.catalogueoflife.garrulus.web.me.SubscriptionController.class,
    org.catalogueoflife.garrulus.web.digest.UnsubscribeController.class,
    org.catalogueoflife.garrulus.web.registry.RegistrationController.class})
public class ApiErrors {

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<Map<String, Object>> status(ResponseStatusException e) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", e.getStatusCode().value());
    body.put("error", e.getReason() == null ? "error" : e.getReason());
    return ResponseEntity.status(e.getStatusCode()).body(body);
  }

  /** Elasticsearch could not answer: 503, and never a reason that tells what went wrong. */
  @ExceptionHandler(SearchUnavailableException.class)
  ResponseEntity<Map<String, Object>> searchUnavailable(SearchUnavailableException e) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", 503);
    body.put("error", "search is unavailable");
    return ResponseEntity.status(503).body(body);
  }

  /** A query with a timeout of its own (the name search) took longer. */
  @ExceptionHandler(QueryTimeoutException.class)
  ResponseEntity<Map<String, Object>> queryTimeout(QueryTimeoutException e) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", 503);
    body.put("error", "the search took too long");
    return ResponseEntity.status(503).body(body);
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  ResponseEntity<Map<String, Object>> mismatch(MethodArgumentTypeMismatchException e) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", 400);
    body.put("error", "invalid value for " + e.getName());
    return ResponseEntity.badRequest().body(body);
  }
}
