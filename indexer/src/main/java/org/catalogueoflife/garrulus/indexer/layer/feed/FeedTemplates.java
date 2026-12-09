package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Publisher feed URL patterns from {@value #RESOURCE}: {@code host<TAB>template<TAB>checked<TAB>note}, {@code #} lines
 * and blank lines skipped. {@code host} is exact, {@code *.domain} (the domain and its subdomains) or {@code *} (any
 * host; allowed only for a template that needs {@code {ojs}}). {@code checked} is the day the row was fetched live and
 * passed, empty until then.
 *
 * <p>Placeholders: {@code {issn}} and {@code {issn_nohyphen}} (the row is filled with each of the journal's ISSNs in
 * turn, at most {@value #MAX_ISSNS}: which one is the electronic ISSN is not stored), {@code {homepage}} (the homepage
 * without query, fragment and trailing slash), {@code {root}} (scheme, host and port: the site root), {@code {path1}}, {@code {path2}} (its path segments), {@code {lastpath}}
 * (its last segment), {@code {sub}} (the first label of its host) and {@code {ojs}} (the OJS journal base, given by the
 * caller). A row with a placeholder it cannot fill gives nothing.
 */
@Component
public class FeedTemplates {

  public static final String RESOURCE = "feed-templates.tsv";
  /** At most this many of a journal's ISSNs fill an ISSN placeholder. */
  public static final int MAX_ISSNS = 2;

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z_0-9]+)}");
  private static final Set<String> KNOWN = Set.of("issn", "issn_nohyphen", "homepage", "root", "path1", "path2", "lastpath", "sub",
      "ojs");
  private static final List<String> NO_ISSN = java.util.Collections.singletonList(null);
  private static final Set<String> ISSN_ONLY = Set.of("issn", "issn_nohyphen");

  /** A template filled for one journal: {@code checked} when its row was fetched live and passed. */
  public record Candidate(URI url, String template, boolean checked) {}

  /** One row of the file; {@code checked} is the date text, null while empty. */
  public record Row(String host, String template, @Nullable String checked, String note) {}

  private final List<Row> rows;

  /** The shipped file. */
  public FeedTemplates() {
    this(loadResource());
  }

  private FeedTemplates(List<Row> rows) {
    this.rows = List.copyOf(rows);
  }

  /** Rows from the text of a file in the format above; a row that breaks its rules is an IllegalArgumentException. */
  public static FeedTemplates parse(String tsv) {
    try {
      return new FeedTemplates(read(new BufferedReader(new StringReader(tsv))));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public List<Row> rows() {
    return rows;
  }

  private static List<Row> loadResource() {
    try (InputStream in = FeedTemplates.class.getClassLoader().getResourceAsStream(RESOURCE)) {
      if (in == null) throw new IllegalStateException(RESOURCE + " is missing from the classpath");
      return read(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<Row> read(BufferedReader reader) throws IOException {
    List<Row> out = new ArrayList<>();
    String line;
    while ((line = reader.readLine()) != null) {
      if (line.isBlank() || line.startsWith("#")) continue;
      String[] c = line.split("\t", -1);
      if (c.length < 2 || c[0].isBlank() || c[1].isBlank()) {
        throw new IllegalArgumentException("feed template row needs host and template: " + line);
      }
      String host = c[0].strip().toLowerCase(Locale.ROOT);
      String template = c[1].strip();
      Matcher m = PLACEHOLDER.matcher(template);
      Set<String> names = new LinkedHashSet<>();
      while (m.find()) {
        if (!KNOWN.contains(m.group(1))) {
          throw new IllegalArgumentException("unknown placeholder {" + m.group(1) + "} in feed template: " + line);
        }
        names.add(m.group(1));
      }
      if (host.equals("*") && !names.contains("ojs")) {
        throw new IllegalArgumentException("a feed template for any host must need {ojs}: " + line);
      }
      String checked = c.length > 2 && !c[2].isBlank() ? c[2].strip() : null;
      String note = c.length > 3 ? c[3].strip() : "";
      out.add(new Row(host, template, checked, note));
    }
    return out;
  }

  /**
   * The candidate feed URLs for a journal.
   *
   * @param homepage the journal's homepage or the address looked up; null when there is none: only rows that need
   *     nothing but an ISSN are used then, whatever their host (the lookup finds Wiley's feed by ISSN alone; discovery
   *     does not ask for such a journal, {@link org.catalogueoflife.garrulus.indexer.lookup.FeedCandidates#collect})
   * @param issns the journal's ISSNs (any form {@link Issn#normalise} reads); invalid ones are skipped
   * @param ojsBase the OJS journal base, when the site is OJS ({@code {ojs}}); null otherwise
   * @param checkedOnly leave out rows whose {@code checked} is empty (what discovery does)
   */
  public List<Candidate> expand(@Nullable URI homepage, List<String> issns, @Nullable String ojsBase,
      boolean checkedOnly) {
    List<String> valid = new ArrayList<>();
    for (String s : issns) {
      String n = Issn.normalise(s);
      if (n != null && !valid.contains(n)) valid.add(n);
      if (valid.size() == MAX_ISSNS) break;
    }
    Parts parts = homepage == null ? null : Parts.of(homepage);
    Set<Candidate> out = new LinkedHashSet<>();
    for (Row row : rows) {
      if (checkedOnly && row.checked() == null) continue;
      Matcher m = PLACEHOLDER.matcher(row.template());
      Set<String> names = new LinkedHashSet<>();
      while (m.find()) names.add(m.group(1));
      if (parts == null ? !ISSN_ONLY.containsAll(names) || names.isEmpty() : !hostMatches(row.host(), parts.host)) continue;
      boolean perIssn = names.contains("issn") || names.contains("issn_nohyphen");
      if (perIssn && valid.isEmpty()) continue;
      for (String issn : perIssn ? valid : NO_ISSN) {
        String url = fill(row.template(), issn, parts, ojsBase);
        if (url == null) continue;
        try {
          URI uri = URI.create(url);
          if (uri.getHost() == null) continue;
          out.add(new Candidate(uri, row.template(), row.checked() != null));
        } catch (IllegalArgumentException e) {
          // a value that does not make a URL (odd characters in a path part): the row gives nothing for it
        }
      }
    }
    return List.copyOf(out);
  }

  private static boolean hostMatches(String pattern, String host) {
    if (pattern.equals("*")) return true;
    if (pattern.startsWith("*.")) {
      String domain = pattern.substring(2);
      return host.equals(domain) || host.endsWith("." + domain);
    }
    return host.equals(pattern);
  }

  private static @Nullable String fill(String template, @Nullable String issn, @Nullable Parts parts,
      @Nullable String ojsBase) {
    Matcher m = PLACEHOLDER.matcher(template);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String v = switch (m.group(1)) {
        case "issn" -> issn;
        case "issn_nohyphen" -> issn == null ? null : issn.replace("-", "");
        case "homepage" -> parts == null ? null : parts.homepage;
        case "root" -> parts == null ? null : parts.root;
        case "path1" -> parts == null || parts.segments.size() < 1 ? null : parts.segments.get(0);
        case "path2" -> parts == null || parts.segments.size() < 2 ? null : parts.segments.get(1);
        case "lastpath" -> parts == null || parts.segments.isEmpty() ? null : parts.segments.get(parts.segments.size() - 1);
        case "sub" -> parts == null ? null : parts.sub;
        case "ojs" -> ojsBase == null || ojsBase.isBlank() ? null : stripSlashes(ojsBase.strip());
        default -> null;
      };
      if (v == null || v.isEmpty()) return null;
      m.appendReplacement(sb, Matcher.quoteReplacement(v));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  private static String stripSlashes(String s) {
    int end = s.length();
    while (end > 0 && s.charAt(end - 1) == '/') end--;
    return s.substring(0, end);
  }

  /** What the placeholders read from a homepage. */
  private static final class Parts {
    final String host;
    final String sub;
    final String homepage;
    final String root;
    final List<String> segments;

    private Parts(String host, String sub, String homepage, String root, List<String> segments) {
      this.host = host;
      this.sub = sub;
      this.homepage = homepage;
      this.root = root;
      this.segments = segments;
    }

    static @Nullable Parts of(URI u) {
      if (u.getHost() == null || u.getScheme() == null) return null;
      String host = u.getHost().toLowerCase(Locale.ROOT);
      String path = u.getRawPath() == null ? "" : u.getRawPath();
      List<String> segs = new ArrayList<>();
      for (String s : path.split("/")) if (!s.isEmpty()) segs.add(s);
      int port = u.getPort();
      String root = u.getScheme() + "://" + host + (port < 0 ? "" : ":" + port);
      String home = root + stripSlashes(path);
      int dot = host.indexOf('.');
      return new Parts(host, dot < 0 ? host : host.substring(0, dot), home, root, segs);
    }
  }
}
