package org.catalogueoflife.garrulus.eval.tune;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.corpus.GoldName;
import org.catalogueoflife.garrulus.eval.score.Metrics;
import org.catalogueoflife.garrulus.finder.api.Block;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Measures an LLM judge on the gray zone of a trained judge (M7), with a local Ollama model: no paid service. A
 * candidate the trained judge scores within {@code [low, high]} is decided by the model instead; every other candidate
 * keeps the trained judge's decision, and certain candidates stay accepted. The model sees about
 * {@value #CONTEXT_WORDS} words on either side, the candidate marked, and may only say whether that span is a
 * scientific name; it never adds one (design.md, "LlmJudge").
 *
 * <p>Answers are cached per model in a JSON-lines file (key: a hash of model, prompt version, span and context), so a
 * rerun asks nothing twice. Only span targets (mode A) are scored, as {@link JudgeTuner} counts them.
 */
public final class LlmJudgeEval {

  static final int CONTEXT_WORDS = 60;
  static final String PROMPT_VERSION = "v1";
  static final String SYSTEM = """
      You check candidates found by a scientific-name finder in biodiversity papers. A candidate is a span of the text,
      marked like [[this]]. Decide whether that exact span, as used in this text, is the scientific (Latin) name of an
      organism or taxon at any rank: a genus, species, subspecies, family, order and so on, possibly abbreviated
      ("N. tropica") or with its author. Answer false for anything else: place names, person names, ordinary words,
      Latin words that are not taxon names here (sectio, sp. nov.), gene or protein names, chemicals, institutions.
      Reply with JSON only: {"name": true} or {"name": false}.""";

  /** The outcome of one target: trained judge alone, and with the LLM deciding the gray zone. */
  public record Outcome(String label, Metrics trained, Metrics withLlm, int grayZone, int asked, int cached,
                        int flippedToAccept, int flippedToReject) {}

  private final String baseUrl;
  private final String model;
  private final Path cacheFile;
  private final Map<String, Boolean> cache = new HashMap<>();
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private int asked;
  private int hits;
  private java.io.@Nullable Writer export;

  /**
   * Also writes every gray-zone candidate to {@code file} as JSON lines, for {@code eval/scripts/llm-bench.py}: a first
   * line with the model, the system prompt and the options, then one line per candidate with the prompt, this model's
   * answer here, the trained score and whether the span is gold. Close with {@link #closeExport()}.
   */
  public void exportTo(Path file) throws IOException {
    Files.createDirectories(file.toAbsolutePath().getParent());
    export = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
    ObjectNode head = FinderJson.mapper().createObjectNode();
    head.put("model", model);
    head.put("promptVersion", PROMPT_VERSION);
    head.put("system", SYSTEM);
    head.set("options", options());
    export.write(FinderJson.mapper().writeValueAsString(head) + "\n");
  }

  public void closeExport() throws IOException {
    if (export != null) export.close();
    export = null;
  }

  public LlmJudgeEval(String baseUrl, String model, Path cacheDir) throws IOException {
    this.baseUrl = baseUrl.replaceAll("/+$", "");
    this.model = model;
    Files.createDirectories(cacheDir);
    this.cacheFile = cacheDir.resolve("llm-judge-" + model.replaceAll("[^A-Za-z0-9._-]", "_") + ".jsonl");
    if (Files.exists(cacheFile)) {
      for (String line : Files.readAllLines(cacheFile)) {
        if (line.isBlank()) continue;
        JsonNode n = FinderJson.mapper().readTree(line);
        cache.put(n.path("key").asString(), n.path("name").asBoolean());
      }
    }
  }

  /** Scores a target with the trained judge alone and with the LLM on the gray zone {@code [low, high]}. */
  public Outcome evaluate(JudgeTuner.Target t, ThresholdJudge trained, double threshold, double low, double high)
      throws IOException, InterruptedException {
    int tp0 = 0, fp0 = 0, tp1 = 0, fp1 = 0, gold = 0, gray = 0, toAccept = 0, toReject = 0;
    int askedBefore = asked, hitsBefore = hits;
    for (GoldDocument g : t.gold()) {
      PipelineNameFinder.Prepared p = t.prepared().get(g.docId());
      if (p == null) continue;
      Map<String, Block> goldBlocks = blocks(g.document().blocks());
      Map<String, Block> predBlocks = blocks(p.document().blocks());
      Set<String> spans = new HashSet<>();
      for (GoldName n : g.names()) {
        Block b = goldBlocks.get(n.blockId());
        if (b != null && t.opts().excludedBlocks().contains(b.type())) continue;
        spans.add(n.blockId() + ":" + n.start() + ":" + n.end());
        gold++;
      }
      for (PipelineNameFinder.PreparedCandidate c : p.candidates()) {
        Block b = predBlocks.get(c.blockId());
        if (b != null && t.opts().excludedBlocks().contains(b.type())) continue;
        boolean hit = spans.contains(c.blockId() + ":" + c.start() + ":" + c.end());
        boolean before;
        boolean after;
        if (c.certain()) {
          before = after = true;
        } else {
          double s = trained.score(c.features());
          before = s >= threshold;
          after = before;
          if (s >= low && s <= high && b != null) {
            gray++;
            after = ask(b.text(), c);
            if (export != null) {
              ObjectNode line = FinderJson.mapper().createObjectNode();
              line.put("prompt", prompt(b.text(), c.start(), c.end()));
              line.put("answer", after);
              line.put("score", Math.round(s * 1000) / 1000.0);
              line.put("gold", hit);
              export.write(FinderJson.mapper().writeValueAsString(line) + "\n");
            }
            if (after && !before) toAccept++;
            if (!after && before) toReject++;
          }
        }
        if (before) {
          if (hit) tp0++;
          else fp0++;
        }
        if (after) {
          if (hit) tp1++;
          else fp1++;
        }
      }
    }
    return new Outcome(t.label(), new Metrics(tp0, fp0, gold - tp0), new Metrics(tp1, fp1, gold - tp1), gray,
        asked - askedBefore, hits - hitsBefore, toAccept, toReject);
  }

  /** The model's verdict on one candidate, from the cache when it was asked before. */
  boolean ask(String text, PipelineNameFinder.PreparedCandidate c) throws IOException, InterruptedException {
    String prompt = prompt(text, c.start(), c.end());
    String key = sha(model + "\n" + PROMPT_VERSION + "\n" + prompt);
    Boolean known = cache.get(key);
    if (known != null) {
      hits++;
      return known;
    }
    boolean v = call(prompt);
    asked++;
    cache.put(key, v);
    ObjectNode line = FinderJson.mapper().createObjectNode();
    line.put("key", key);
    line.put("name", v);
    line.put("span", CodePoints.slice(text, c.start(), c.end()));
    Files.writeString(cacheFile, FinderJson.mapper().writeValueAsString(line) + "\n", StandardCharsets.UTF_8,
        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    return v;
  }

  /** The text around the span, about {@value #CONTEXT_WORDS} words on either side, the span marked [[...]]. */
  static String prompt(String text, int start, int end) {
    String before = CodePoints.slice(text, 0, start);
    String span = CodePoints.slice(text, start, end);
    String after = CodePoints.slice(text, end, CodePoints.length(text));
    return "Text: " + lastWords(before, CONTEXT_WORDS) + "[[" + span + "]]" + firstWords(after, CONTEXT_WORDS)
        + "\n\nIs [[" + span + "]] a scientific name of an organism or taxon here?";
  }

  static String lastWords(String s, int n) {
    String[] w = s.split("(?<=\\s)");
    int from = Math.max(0, w.length - n);
    return String.join("", java.util.Arrays.asList(w).subList(from, w.length));
  }

  static String firstWords(String s, int n) {
    String[] w = s.split("(?<=\\s)");
    return String.join("", java.util.Arrays.asList(w).subList(0, Math.min(n, w.length)));
  }

  private boolean call(String prompt) throws IOException, InterruptedException {
    ObjectNode body = FinderJson.mapper().createObjectNode();
    body.put("model", model);
    body.put("stream", false);
    body.put("format", "json");
    body.put("think", false); // reasoning models answer directly
    body.set("options", options());
    var messages = body.putArray("messages");
    messages.addObject().put("role", "system").put("content", SYSTEM);
    messages.addObject().put("role", "user").put("content", prompt);
    HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/chat"))
        .timeout(Duration.ofMinutes(5))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(FinderJson.mapper().writeValueAsString(body)))
        .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() != 200) throw new IOException("Ollama answered " + res.statusCode() + ": " + res.body());
    String content = FinderJson.mapper().readTree(res.body()).path("message").path("content").asString("");
    return verdict(content);
  }

  /** The sampling options of every call: deterministic. */
  static ObjectNode options() {
    ObjectNode o = FinderJson.mapper().createObjectNode();
    o.put("temperature", 0);
    o.put("seed", 1);
    return o;
  }

  /** The model's answer: {"name": true|false}; anything unreadable counts as false (never adds a name). */
  static boolean verdict(@Nullable String content) {
    if (content == null) return false;
    try {
      return FinderJson.mapper().readTree(content).path("name").asBoolean(false);
    } catch (RuntimeException e) {
      return content.toLowerCase(java.util.Locale.ROOT).matches("(?s).*\"name\"\\s*:\\s*true.*");
    }
  }

  private static Map<String, Block> blocks(List<Block> bs) {
    Map<String, Block> m = new LinkedHashMap<>();
    for (Block b : bs) m.put(b.id(), b);
    return m;
  }

  private static String sha(String s) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
      return java.util.HexFormat.of().formatHex(d, 0, 12);
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
