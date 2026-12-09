package org.catalogueoflife.garrulus.indexer.layer.blr;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.indexer.http.HttpProblem;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/** The Zenodo records API (anonymous, newest first) through {@link PoliteHttp}. */
public class ZenodoClient {

  /** Anonymous requests allow at most 25 records a page (100 answers 400). */
  public static final int PAGE_SIZE = 25;

  /** One page: its records and whether Zenodo offers a next page. */
  public record ZenodoPage(List<JsonNode> records, boolean hasNext) {
  }

  private final PoliteHttp http;
  private final String base;

  public ZenodoClient(PoliteHttp http, String baseUrl) {
    this.http = http;
    this.base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
  }

  /** Page {@code page} (from 1) of the community's records created since {@code since}. */
  public ZenodoPage records(String community, Instant since, int page) {
    return records(community, since, null, page);
  }

  /** As above, up to and including {@code until} when it is not null. */
  public ZenodoPage records(String community, Instant since, @Nullable Instant until, int page) {
    String q = "created:[" + since.atOffset(ZoneOffset.UTC).toLocalDate() + " TO "
        + (until == null ? "*" : until.atOffset(ZoneOffset.UTC).toLocalDate().toString()) + "]";
    URI uri = URI.create(base + "/api/records?communities=" + enc(community) + "&q=" + enc(q)
        + "&sort=newest&size=" + PAGE_SIZE + "&page=" + page);
    HttpResponse<byte[]> resp = http.get(uri, Map.of("Accept", "application/json"));
    int status = resp.statusCode();
    if (status != 200) {
      throw new HttpProblem(uri, status, status >= 500 || status == 429, "Zenodo answered " + status, null);
    }
    JsonNode root;
    try {
      root = FinderJson.mapper().readTree(resp.body());
    } catch (RuntimeException e) {
      throw new HttpProblem(uri, status, false, "Zenodo answered unreadable JSON", e);
    }
    List<JsonNode> records = new ArrayList<>();
    root.path("hits").path("hits").forEach(records::add);
    boolean next = records.size() >= PAGE_SIZE && !root.path("links").path("next").asString("").isBlank();
    return new ZenodoPage(records, next);
  }

  /** The InvenioRDM JSON shape (ISSN, structured relations, rights); the default answer is the legacy Zenodo shape. */
  static final String RDM = "application/vnd.inveniordm.v1+json";

  /** Thrown for a community Zenodo does not know ({@code /api/communities/<id>/records} answers 404). */
  public static final class UnknownCommunity extends HttpProblem {
    private final String community;

    UnknownCommunity(URI uri, String community) {
      super(uri, 404, false, "Zenodo community " + community + " does not exist", null);
      this.community = community;
    }

    public String community() {
      return community;
    }
  }

  /**
   * Page {@code page} (from 1) of the article records of a journal route, newest first, in the InvenioRDM shape:
   * those created from {@code from} to {@code until} (to now when null) of the {@code community} and/or whose journal
   * title ({@code custom_fields.journal:journal.title}) is {@code journalTitle}; both together are an AND. A
   * community is read through {@code /api/communities/<id>/records}: {@code /api/records?communities=} ignores a
   * community it does not know and answers every record of Zenodo, the community endpoint answers 404
   * ({@link UnknownCommunity}, not retryable). 429 and 5xx are retryable.
   */
  public ZenodoPage articles(@Nullable String community, @Nullable String journalTitle, LocalDate from,
      @Nullable LocalDate until, int page) {
    String created = "created:[" + from + " TO " + (until == null ? "*" : until.toString()) + "]";
    JsonNode root = search(community, created + titleClause(journalTitle), PAGE_SIZE, page);
    List<JsonNode> records = new ArrayList<>();
    root.path("hits").path("hits").forEach(records::add);
    boolean next = records.size() >= PAGE_SIZE && !root.path("links").path("next").asString("").isBlank();
    return new ZenodoPage(records, next);
  }

  /** True when the community exists (its records answer 200), false for a 404. */
  public boolean communityExists(String community) {
    try {
      search(community, null, 1, 1);
      return true;
    } catch (UnknownCommunity e) {
      return false;
    }
  }

  /**
   * The first page of a route's article records, newest first, whatever their date: what verification reads to see
   * that the route names articles of its own journal (a title query also matches other journals' titles).
   */
  public List<JsonNode> sample(@Nullable String community, @Nullable String journalTitle) {
    String clause = titleClause(journalTitle);
    JsonNode root = search(community, clause.isEmpty() ? null : clause.substring(" AND ".length()), PAGE_SIZE, 1);
    List<JsonNode> records = new ArrayList<>();
    root.path("hits").path("hits").forEach(records::add);
    return records;
  }

  /** A Zenodo community slug: lower-case letters, digits, hyphen and underscore, nothing that could leave the path. */
  public static boolean validCommunity(@Nullable String community) {
    return community != null && community.matches("[a-z0-9_-]+");
  }

  /** The number of article records of a route (all dates), by one request of size 1. */
  public long articleCount(@Nullable String community, @Nullable String journalTitle) {
    String clause = titleClause(journalTitle);
    JsonNode root = search(community, clause.isEmpty() ? null : clause.substring(" AND ".length()), 1, 1);
    return root.path("hits").path("total").asLong(0);
  }

  /** {@code  AND custom_fields.journal\:journal.title:"<title>"}, quotes and backslashes of the title escaped. */
  private static String titleClause(@Nullable String journalTitle) {
    if (journalTitle == null || journalTitle.isBlank()) return "";
    return " AND custom_fields.journal\\:journal.title:\""
        + journalTitle.strip().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private JsonNode search(@Nullable String community, @Nullable String q, int size, int page) {
    if (community != null && !validCommunity(community)) {
      throw new IllegalArgumentException("invalid Zenodo community " + community);
    }
    String path = community == null ? "/api/records" : "/api/communities/" + enc(community) + "/records";
    URI uri = URI.create(base + path + "?type=publication&subtype=article&sort=newest&size=" + size + "&page=" + page
        + (q == null ? "" : "&q=" + enc(q)));
    HttpResponse<byte[]> resp = http.get(uri, Map.of("Accept", RDM));
    int status = resp.statusCode();
    if (status == 404 && community != null) throw new UnknownCommunity(uri, community);
    if (status != 200) {
      throw new HttpProblem(uri, status, status >= 500 || status == 429, "Zenodo answered " + status, null);
    }
    try {
      return FinderJson.mapper().readTree(resp.body());
    } catch (RuntimeException e) {
      throw new HttpProblem(uri, status, false, "Zenodo answered unreadable JSON", e);
    }
  }

  /** The records of a DOI query and the total number of hits Zenodo reports (more than the records when truncated). */
  public record DoiHits(List<JsonNode> records, long total) {
    public boolean truncated() {
      return total > records.size();
    }
  }

  /**
   * The rows a DOI query asks for: Zenodo's maximum page size for anonymous requests is 25 (a larger {@code size} is a
   * 400 "validation error", checked live 2026-11-21). A batch of {@link #PAGE_SIZE} DOIs whose records (figures of the
   * same article come with them) fill more than this page is caught by {@link DoiHits#truncated()}.
   */
  public static final int DOI_ROWS = PAGE_SIZE;

  /**
   * The publication records of the community whose DOI is one of {@code dois}
   * ({@code q=doi:("a" OR "b")}, {@value #DOI_ROWS} rows); a record of another DOI (a figure of the article) may come
   * with them, the caller compares the DOIs, and checks {@link DoiHits#truncated()}. The DOIs must be quotable.
   */
  public DoiHits byDois(List<String> dois) {
    if (dois.isEmpty()) return new DoiHits(List.of(), 0);
    List<String> terms = new ArrayList<>();
    for (String d : dois) terms.add("\"" + d + "\"");
    URI uri = URI.create(base + "/api/records?communities=biosyslit&type=publication&q="
        + enc("doi:(" + String.join(" OR ", terms) + ")") + "&size=" + DOI_ROWS);
    HttpResponse<byte[]> resp = http.get(uri, Map.of("Accept", "application/json"));
    int status = resp.statusCode();
    if (status != 200) {
      throw new HttpProblem(uri, status, status >= 500 || status == 429, "Zenodo answered " + status, null);
    }
    try {
      JsonNode hits = FinderJson.mapper().readTree(resp.body()).path("hits");
      List<JsonNode> records = new ArrayList<>();
      hits.path("hits").forEach(records::add);
      return new DoiHits(records, hits.path("total").asLong(records.size()));
    } catch (RuntimeException e) {
      throw new HttpProblem(uri, status, false, "Zenodo answered unreadable JSON", e);
    }
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
  }
}
