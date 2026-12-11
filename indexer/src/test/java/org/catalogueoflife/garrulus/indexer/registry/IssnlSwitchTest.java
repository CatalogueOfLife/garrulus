package org.catalogueoflife.garrulus.indexer.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.catalogueoflife.garrulus.indexer.service.ServiceRegister;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IssnlSwitchTest {

  @Test
  void switchOffMakesNoCall() throws Exception {
    // a null mapper, datasource and URL that is no URL: any use would throw
    IssnlRefreshHandler h = new IssnlRefreshHandler(null, null, null, null, false, "not a url", Duration.ofSeconds(1),
        ServiceRegister.NONE);
    h.handle(null);
  }

  @Test
  void issnlDefaultsOff() {
    new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues("garrulus.dotenv=optional:file:/nonexistent/garrulus-tests.env[.properties]")
        .run(ctx -> assertThat(ctx.getEnvironment().getProperty("garrulus.discovery.issnl.enabled", Boolean.class))
            .isFalse());
  }
}
