package org.catalogueoflife.garrulus.web.api;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.store.service.ServiceStatusMapper;
import org.catalogueoflife.garrulus.store.service.ServiceStatusRow;
import org.catalogueoflife.garrulus.web.auth.AdminOrcids;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The up/down state of the external services the indexer keeps in {@code service_status}, for the admin Status page:
 * the list (a {@code DOWN} service first, then by name) and "Test now", which only sets {@code test_requested_at} for
 * the indexer's poller. Admin token or admin session ({@link AdminAccess}) like the other admin endpoints; not mapped
 * without either way configured ({@link AdminAccessConfigured}).
 */
@RestController
@Conditional(AdminAccessConfigured.class)
public class AdminServicesController {

  private static final Comparator<ServiceStatusRow> ORDER =
      Comparator.<ServiceStatusRow, Boolean>comparing(r -> !"DOWN".equals(r.state()))
          .thenComparing(ServiceStatusRow::name, String.CASE_INSENSITIVE_ORDER)
          .thenComparing(ServiceStatusRow::id);

  private final ServiceStatusMapper services;
  private final AdminAccess access;

  public AdminServicesController(ServiceStatusMapper services, AdminAccess access) {
    this.services = services;
    this.access = access;
  }

  @GetMapping("/api/admin/services")
  public List<ServiceStatusRow> list(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given) {
    access.check(given);
    return services.all().stream().sorted(ORDER).toList();
  }

  /** 202 {@code {"id"}}; 404 for an unknown id or a service the running indexer no longer has. */
  @PostMapping("/api/admin/services/{id}/test")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, String> test(
      @RequestHeader(name = AdminOrcids.TOKEN_HEADER, required = false) @Nullable String given,
      @PathVariable String id) {
    access.check(given);
    if (services.requestTest(id) == 0) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no such service: " + id);
    }
    return Map.of("id", id);
  }
}
