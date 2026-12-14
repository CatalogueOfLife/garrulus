package org.catalogueoflife.garrulus.search.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DiskCheckTest {

  private static final long GB = 1_000_000_000L;
  private static final long TOTAL = 349_800_000_000L;

  /** Five data nodes of 349.8 GB, each {@code usedPercent} full. */
  private static List<NodeDisk> nodes(int usedPercent) {
    List<NodeDisk> nodes = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      long used = TOTAL * usedPercent / 100;
      nodes.add(new NodeDisk("data-" + i, TOTAL, used, TOTAL - used, 12));
    }
    return nodes;
  }

  @Test
  void fortyGigabytesFitFiveNodesAtSixtyPercent() {
    assertThat(DiskCheck.problem(40 * GB, nodes(60), "85%")).isNull();
  }

  @Test
  void theSameNodesAtEightyThreePercentFailAndNameANode() {
    String problem = DiskCheck.problem(40 * GB, nodes(83), "85%");
    assertThat(problem).isNotNull().contains("data-1").contains("85%");
  }

  @Test
  void aWatermarkAsPercentAndAsRatioMeanTheSame() {
    assertThat(DiskCheck.problem(40 * GB, nodes(60), "0.85")).isNull();
    assertThat(DiskCheck.problem(40 * GB, nodes(83), "0.85")).isNotNull();
    assertThat(DiskCheck.problem(40 * GB, nodes(83), "85%")).isNotNull();
  }

  @Test
  void anAbsoluteWatermarkIsTheFreeSpaceLeft() {
    // 60% used: 139.9 GB free, 9.6 GB share: far above 30 GB
    assertThat(DiskCheck.problem(40 * GB, nodes(60), "30gb")).isNull();
    // 95% used: 17.5 GB free: below 30 GB before the share is even taken
    assertThat(DiskCheck.problem(40 * GB, nodes(95), "30gb")).isNotNull().contains("30gb");
    // 90% used: 35 GB free, the 9.6 GB share leaves 25.4 GB
    assertThat(DiskCheck.problem(40 * GB, nodes(90), "30gb")).isNotNull();
    assertThat(DiskCheck.problem(40 * GB, nodes(90), "20GB")).isNull();
  }

  @Test
  void theFullestNodeIsTheOneNamed() {
    List<NodeDisk> nodes = new ArrayList<>(nodes(60));
    long used = TOTAL * 84 / 100;
    nodes.set(3, new NodeDisk("data-4", TOTAL, used, TOTAL - used, 12));
    assertThat(DiskCheck.problem(40 * GB, nodes, "85%")).contains("data-4");
  }

  @Test
  void noNodesIsAProblem() {
    assertThat(DiskCheck.problem(GB, List.of(), "85%")).contains("no data nodes");
  }

  @Test
  void anUnreadableWatermarkIsAProblemNotAnException() {
    assertThat(DiskCheck.problem(GB, nodes(10), "plenty")).contains("plenty");
  }
}
