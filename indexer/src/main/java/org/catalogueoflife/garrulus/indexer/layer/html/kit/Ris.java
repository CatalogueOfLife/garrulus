package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Reads RIS citation exports: lines {@code XX  - value}, records ending at {@code ER}. */
public final class Ris {

  private static final Pattern LINE = Pattern.compile("^([A-Z][A-Z0-9])\\s\\s-\\s?(.*)$");

  private Ris() {}

  /**
   * One map per record, tag to its values in order (a tag may repeat). A line that is no tag line continues the
   * previous value; a last record without {@code ER} is kept.
   */
  public static List<Map<String, List<String>>> parse(@Nullable String text) {
    List<Map<String, List<String>>> out = new ArrayList<>();
    if (text == null) {
      return out;
    }
    Map<String, List<String>> rec = new LinkedHashMap<>();
    List<String> last = null;
    for (String raw : text.replace("﻿", "").split("\\R")) {
      Matcher m = LINE.matcher(raw);
      if (m.matches()) {
        String tag = m.group(1);
        String value = m.group(2).strip();
        if (tag.equals("ER")) {
          if (!rec.isEmpty()) {
            out.add(rec);
          }
          rec = new LinkedHashMap<>();
          last = null;
        } else {
          last = rec.computeIfAbsent(tag, k -> new ArrayList<>());
          last.add(value);
        }
      } else if (last != null && !raw.isBlank()) {
        int i = last.size() - 1;
        last.set(i, (last.get(i) + " " + raw.strip()).strip());
      }
    }
    if (!rec.isEmpty()) {
      out.add(rec);
    }
    return out;
  }
}
