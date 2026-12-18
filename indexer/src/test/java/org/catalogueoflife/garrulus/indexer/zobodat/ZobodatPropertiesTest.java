package org.catalogueoflife.garrulus.indexer.zobodat;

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
