package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class RisTest {

  @Test
  void risRecords() {
    String ris = "TY  - JOUR\r\nTI  - First paper\r\nAU  - Smith, J.\r\nAU  - Jones, K.\r\n"
        + "AB  - On <i>Carabus</i> beetles.\r\nER  - \r\n\r\n"
        + "TY  - JOUR\nTI  - Second paper\nDO  - 10.1234/x\nER  -\n";
    var recs = Ris.parse(ris);
    assertThat(recs).hasSize(2);
    assertThat(recs.get(0).get("AU")).containsExactly("Smith, J.", "Jones, K.");
    assertThat(recs.get(0).get("AB")).containsExactly("On <i>Carabus</i> beetles.");
    assertThat(recs.get(0).get("TI")).isEqualTo(List.of("First paper"));
    assertThat(recs.get(1).get("DO")).containsExactly("10.1234/x");
    assertThat(recs.get(1)).doesNotContainKey("AU");
  }

  @Test
  void unterminatedLastRecordKept() {
    var recs = Ris.parse("TY  - JOUR\nTI  - Only\n");
    assertThat(recs).hasSize(1);
    assertThat(Ris.parse("")).isEmpty();
    assertThat(Ris.parse(null)).isEmpty();
  }
}
