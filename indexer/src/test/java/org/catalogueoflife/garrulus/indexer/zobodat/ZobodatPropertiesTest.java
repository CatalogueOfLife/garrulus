package org.catalogueoflife.garrulus.indexer.zobodat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class ZobodatPropertiesTest {

  @Test
  void offByDefaultAndBoundFromTheProperty() {
    assertFalse(new Binder(new MapConfigurationPropertySource(Map.of())).bindOrCreate("garrulus.zobodat",
        ZobodatProperties.class).enabled());
    assertTrue(new Binder(new MapConfigurationPropertySource(Map.of("garrulus.zobodat.enabled", "true")))
        .bindOrCreate("garrulus.zobodat", ZobodatProperties.class).enabled());
  }

  @Test
  void baseUrlAndCronDefaultsAndBinding() {
    ZobodatProperties d = new Binder(new MapConfigurationPropertySource(Map.of())).bindOrCreate("garrulus.zobodat",
        ZobodatProperties.class);
    assertEquals("https://www.zobodat.at/", d.baseUrl());
    assertEquals("0 0 3 * * SUN", d.seriesCron());
    ZobodatProperties set = new Binder(new MapConfigurationPropertySource(Map.of("garrulus.zobodat.base-url", "http://localhost:1/",
        "garrulus.zobodat.series-cron", "-"))).bindOrCreate("garrulus.zobodat", ZobodatProperties.class);
    assertEquals("http://localhost:1/", set.baseUrl());
    assertEquals("-", set.seriesCron());
    assertEquals("https://www.zobodat.at/", new ZobodatProperties(true).baseUrl());
  }

  @Test
  void liftsOnlyZobodatAndOnlyWhenOn() {
    ZobodatProperties on = new ZobodatProperties(true);
    assertTrue(on.lifts(URI.create("https://www.zobodat.at/pdf/x.pdf")));
    assertTrue(on.lifts(URI.create("http://ZOBODAT.AT./pdf/x.pdf")));
    assertFalse(on.lifts(URI.create("https://notzobodat.at/x")));
    assertFalse(on.lifts(URI.create("https://example.org/zobodat.at")));
    assertFalse(on.lifts(null));
    assertFalse(ZobodatProperties.OFF.lifts(URI.create("https://www.zobodat.at/pdf/x.pdf")));
    assertTrue(ZobodatProperties.isZobodat(URI.create("https://zobodat.at/")));
  }
}
