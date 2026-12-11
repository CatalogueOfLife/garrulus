package org.catalogueoflife.garrulus.store.docs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * The README's "Configuration" section lists every environment variable of the apps' {@code application.yml} files,
 * with its property and default as the files have them, and none they no longer read. Variables that no
 * {@code application.yml} names (set by Spring's relaxed binding, or read by tools) go under "Not in application.yml".
 */
class ConfigurationDocTest {

  static final List<String> MODULES = List.of("web", "indexer", "finder-service");
  private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)(?::([^}]*))?}");
  /** A row: {@code | `VAR` | `prop` … | `default` or blank | what it does |}. */
  private static final Pattern ROW = Pattern.compile("^\\| `([A-Z][A-Z0-9_]*)` \\| ([^|]*) \\| ([^|]*) \\|.*\\|$");
  private static final Pattern CODE = Pattern.compile("`([^`]*)`");
  private static final String SECTION = "## Configuration";
  private static final String OTHERS = "### Not in application.yml";

  record Use(String module, String property, String defaultValue) {
  }

  record Row(String property, String defaultValue, boolean other) {
  }

  /** Every placeholder of the modules' application.yml files: variable → its uses. */
  static Map<String, List<Use>> placeholders() throws IOException {
    Map<String, List<Use>> out = new TreeMap<>();
    for (String module : MODULES) {
      Path yml = Path.of("..", module, "src", "main", "resources", "application.yml");
      try (Reader r = Files.newBufferedReader(yml)) {
        Object root = new Yaml().load(r);
        walk(module, "", root, out);
      }
    }
    return out;
  }

  private static void walk(String module, String path, Object node, Map<String, List<Use>> out) {
    if (node instanceof Map<?, ?> m) {
      for (Map.Entry<?, ?> e : m.entrySet()) {
        walk(module, path.isEmpty() ? String.valueOf(e.getKey()) : path + "." + e.getKey(), e.getValue(), out);
      }
    } else if (node instanceof List<?> l) {
      for (int i = 0; i < l.size(); i++) walk(module, path + "[" + i + "]", l.get(i), out);
    } else if (node instanceof String s) {
      Matcher m = PLACEHOLDER.matcher(s);
      while (m.find()) {
        out.computeIfAbsent(m.group(1), k -> new ArrayList<>())
            .add(new Use(module, path, m.group(2) == null ? "" : m.group(2)));
      }
    }
  }

  /** The rows of the README's configuration section: variable → row. */
  static Map<String, Row> rows() throws IOException {
    Map<String, Row> out = new LinkedHashMap<>();
    boolean in = false;
    boolean other = false;
    for (String line : Files.readAllLines(Path.of("..", "README.md"))) {
      if (line.startsWith("## ")) in = line.equals(SECTION);
      if (!in) continue;
      if (line.startsWith("### ")) other = line.equals(OTHERS);
      Matcher m = ROW.matcher(line);
      if (!m.matches()) continue;
      String def = m.group(3).strip();
      Matcher code = CODE.matcher(def);
      String value = def.equals("blank") ? "" : code.matches() ? code.group(1) : def;
      Row previous = out.put(m.group(1), new Row(m.group(2), value, other));
      assertThat(previous).as("README lists %s twice", m.group(1)).isNull();
    }
    return out;
  }

  @Test
  void everyVariableIsListedWithItsPropertyAndDefault() throws IOException {
    Map<String, List<Use>> vars = placeholders();
    Map<String, Row> rows = rows();
    assertThat(vars).isNotEmpty();
    List<String> problems = new ArrayList<>();
    for (Map.Entry<String, List<Use>> e : vars.entrySet()) {
      Row row = rows.get(e.getKey());
      if (row == null || row.other()) {
        problems.add(e.getKey() + ": missing from the README's tables (" + e.getValue().getFirst() + ")");
        continue;
      }
      for (Use u : e.getValue()) {
        if (!row.property().contains("`" + u.property() + "`")) {
          problems.add(e.getKey() + ": property " + u.property() + " (" + u.module() + ") not in its row");
        }
        if (!row.defaultValue().equals(u.defaultValue())) {
          problems.add(e.getKey() + ": default '" + u.defaultValue() + "' (" + u.module() + "), README '"
              + row.defaultValue() + "'");
        }
      }
    }
    assertThat(problems).as("README.md \"Configuration\" against the application.yml files").isEmpty();
  }

  @Test
  void noRowNamesAVariableTheAppsNoLongerRead() throws IOException {
    Map<String, List<Use>> vars = placeholders();
    List<String> stale = rows().entrySet().stream().filter(e -> !e.getValue().other())
        .map(Map.Entry::getKey).filter(v -> !vars.containsKey(v)).toList();
    assertThat(stale).as("README rows outside \"%s\" whose variable no application.yml names", OTHERS).isEmpty();
  }
}
