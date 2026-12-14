package org.catalogueoflife.garrulus.search.admin;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Decides before an index build whether the data nodes have room for it: the new index's primaries (with a margin
 * of 20% for merges and translog) spread evenly over the nodes must not push any node past the cluster's low
 * disk watermark, or Elasticsearch would stop allocating shards to it halfway through the build.
 */
public final class DiskCheck {

  /** The margin on the primaries' size. */
  static final double MARGIN = 1.2;

  private static final Pattern ABSOLUTE = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(b|kb|mb|gb|tb|pb)");

  private DiskCheck() {
  }

  /**
   * Null when the build fits, else a sentence naming the first node that would pass the watermark.
   *
   * @param neededPrimaryBytes the size of the primaries the new index is expected to take (the live index's)
   * @param nodes the data nodes holding shards
   * @param lowWatermark {@code cluster.routing.allocation.disk.watermark.low}: a percentage of used disk ({@code
   *     85%}), a ratio ({@code 0.85}) or an absolute amount of free space that must be left ({@code 30gb})
   */
  public static @Nullable String problem(long neededPrimaryBytes, List<NodeDisk> nodes, String lowWatermark) {
    if (nodes.isEmpty()) return "no data nodes with shards were found to check the disk space of";
    String mark = lowWatermark == null ? "" : lowWatermark.trim().toLowerCase(Locale.ROOT);
    double share = neededPrimaryBytes * MARGIN / nodes.size();
    for (NodeDisk node : nodes) {
      double after = node.usedBytes() + share;
      double limit; // used bytes that must not be passed
      Matcher abs = ABSOLUTE.matcher(mark);
      if (mark.endsWith("%") && number(mark.substring(0, mark.length() - 1)) >= 0) {
        limit = node.totalBytes() * number(mark.substring(0, mark.length() - 1)) / 100;
      } else if (number(mark) > 0 && number(mark) <= 1) {
        limit = node.totalBytes() * number(mark);
      } else if (abs.matches()) {
        limit = node.totalBytes() - Double.parseDouble(abs.group(1)) * unit(abs.group(2));
      } else {
        return "the disk watermark '" + lowWatermark + "' of the cluster is not understood";
      }
      if (after > limit) {
        return String.format(Locale.ROOT, "node %s has %s of %s used; its share of the new index (%s) would pass "
            + "the low disk watermark %s", node.node(), gb(node.usedBytes()), gb(node.totalBytes()), gb((long) share),
            mark);
      }
    }
    return null;
  }

  /** The number in the text, -1 when it is none. */
  private static double number(String text) {
    try {
      return Double.parseDouble(text.trim());
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  /** Elasticsearch's byte units are powers of 1024. */
  private static double unit(String unit) {
    return switch (unit) {
      case "kb" -> 1024d;
      case "mb" -> 1024d * 1024;
      case "gb" -> 1024d * 1024 * 1024;
      case "tb" -> 1024d * 1024 * 1024 * 1024;
      case "pb" -> 1024d * 1024 * 1024 * 1024 * 1024;
      default -> 1d;
    };
  }

  private static String gb(long bytes) {
    return String.format(Locale.ROOT, "%.1f GB", bytes / (1024d * 1024 * 1024));
  }
}
