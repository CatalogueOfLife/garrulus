package org.catalogueoflife.garrulus.indexer.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.store.service.ServiceStatusMapper;
import org.catalogueoflife.garrulus.store.service.ServiceStatusRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * The {@link ServiceRegister} bean, built from {@link ServiceCatalog} and the {@code garrulus.services.*} properties,
 * and the {@link ServiceStatusWriter} that stores its changes.
 */
@Configuration
public class ServiceConfig {

  private static final Logger LOG = LoggerFactory.getLogger(ServiceConfig.class);

  @Bean
  ServiceStatusWriter serviceStatusWriter(ServiceStatusMapper mapper) {
    return new ServiceStatusWriter(mapper);
  }

  @Bean
  ServiceRegister serviceRegister(Environment env, ServiceStatusMapper mapper, Clock clock,
      ServiceStatusWriter writer, @Value("${garrulus.services.failures:3}") int failures,
      @Value("${garrulus.services.fail-fast:true}") boolean failFast) {
    return start(ServiceCatalog.build(env), failures, failFast, clock, writer, mapper);
  }

  /**
   * Builds the register and syncs the table with it: a row for every service (name, redacted URL, hold,
   * {@code in_register}), the other rows flagged as no longer registered, a {@code DOWN} row whose hold has not ended
   * restored as it was; every other state starts {@code UNKNOWN} (a stale {@code UP} or an ended hold is reset in the
   * table too). A database problem is a WARN: the register works without storage.
   */
  static ServiceRegister start(List<Service> services, int failures, boolean failFast, Clock clock,
      ServiceListener listener, ServiceStatusMapper mapper) {
    ServiceRegister register = new ServiceRegister(services, failures, failFast, clock, listener);
    try {
      for (Service s : services) {
        mapper.register(s.id(), s.name(), PoliteHttp.redact(s.baseUrl()).toString(), (int) s.hold().toSeconds());
      }
      mapper.unregisterOthers(services.stream().map(Service::id).toList());
      Instant now = clock.instant();
      for (ServiceStatusRow row : mapper.all()) {
        if (!row.inRegister() || "UNKNOWN".equals(row.state())) continue;
        if ("DOWN".equals(row.state()) && row.since() != null && row.nextTry() != null && row.nextTry().isAfter(now)) {
          register.restore(row.id(), row.since(), row.nextTry(), row.lastError());
        } else {
          mapper.transition(row.id(), "UNKNOWN", null, null, null, null);
        }
      }
    } catch (RuntimeException e) {
      LOG.warn("Cannot sync the service register with its table: {}", e.toString());
    }
    return register;
  }
}
