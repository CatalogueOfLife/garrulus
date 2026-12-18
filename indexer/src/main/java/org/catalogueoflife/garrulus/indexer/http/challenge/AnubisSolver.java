package org.catalogueoflife.garrulus.indexer.http.challenge;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers the proof-of-work challenge of Anubis (github.com/TecharoHQ/anubis), for the hosts of {@link
 * ChallengeHosts} only. Written against v1.29.0 (the version the IT runs, see {@code AnubisIT}); anything it does not
 * know is {@link Outcome#UNSUPPORTED} and ends as a refusal of the host.
 *
 * <p>The protocol of that version:
 * <ol>
 *   <li>A challenged request is answered with an HTML page (status 200 unless the policy sets another {@code
 *       status_codes.CHALLENGE}) that carries JSON in {@code <script id="anubis_challenge" type="application/json">}:
 *       {@code {"rules":{"algorithm":"fast","difficulty":4},"challenge":{"id":..,"randomData":..,"method":..,
 *       "difficulty":..,"extensions":null|[..]}}}, and the {@code anubis_base_prefix} and {@code anubis_public_url}
 *       scripts. The answer also sets a verification cookie ({@code techaro.lol-anubis-cookie-verification[-hash]},
 *       30 minutes) that the pass request must carry.</li>
 *   <li>The proof: a nonce, counted up from 0, such that the lower-case hex SHA-256 of {@code randomData + nonce} (the
 *       nonce in decimal) starts with {@code difficulty} zeros. The algorithms {@code fast} and {@code slow} are this
 *       one; {@code preact}, {@code metarefresh}, {@code argon2id}, {@code hashx}, {@code sha256} (wasm) and challenge
 *       extensions ({@code css-load}) are not answered.</li>
 *   <li>The answer: {@code GET <base prefix>/.within.website/x/cmd/anubis/api/pass-challenge?id=&response=&nonce=&redir=
 *       &elapsedTime=} (milliseconds) with the verification cookie. Success is a redirect (302) to {@code redir} that
 *       sets the auth cookie ({@code techaro.lol-anubis-auth[-hash]}, 7 days by default, a JWT); anything else failed.</li>
 * </ol>
 * A challenge page is recognised by the {@code anubis_challenge} or {@code anubis_version} script of Anubis's page
 * template ({@link #isChallengePage}); Anubis's deny and error pages carry the second, not the first, and are
 * {@code UNSUPPORTED} (one of them is random: Anubis refuses a client without {@code Accept-Encoding: gzip} one time
 * in 64 with an error page, so {@code PoliteHttp} asks again once before it counts as a refusal). The work is bounded: a difficulty above {@code maxDifficulty} is {@code UNSUPPORTED}, a search
 * that finds no nonce within {@code timeLimit} is {@code FAILED}. The request of the answer goes through {@link
 * PoliteHttp} (limiter, in-flight slot, our User-Agent, the cookies of {@link ChallengeCookies}).
 */
public final class AnubisSolver {

  public enum Outcome { SOLVED, UNSUPPORTED, FAILED }

  /** The outcome and why, for the admin notice. */
  public record Result(Outcome outcome, String detail) {}

  public static final Duration DEFAULT_TIME_LIMIT = Duration.ofSeconds(30);
  public static final int DEFAULT_MAX_DIFFICULTY = 6;
  public static final String PASS_PATH = "/.within.website/x/cmd/anubis/api/pass-challenge";
  private static final java.util.Set<String> POW = java.util.Set.of("fast", "slow");
  private static final Pattern BASE_PREFIX = Pattern.compile("(/[A-Za-z0-9._~-]+)*");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final Duration timeLimit;
  private final int maxDifficulty;

  public AnubisSolver() {
    this(DEFAULT_TIME_LIMIT, DEFAULT_MAX_DIFFICULTY);
  }

  public AnubisSolver(Duration timeLimit, int maxDifficulty) {
    this.timeLimit = timeLimit;
    this.maxDifficulty = maxDifficulty;
  }

  /** What a page's {@code anubis_challenge} script holds. */
  record Challenge(String id, String randomData, String algorithm, String method, int difficulty,
      List<String> extensions, String basePrefix, String publicUrl) {}

  /** True for a page of Anubis's template: it has the {@code anubis_challenge} or the {@code anubis_version} script. */
  public static boolean isChallengePage(@Nullable String html) {
    return html != null && (script(html, "anubis_challenge") != null || script(html, "anubis_version") != null);
  }

  /** True when the page carries a challenge in the known shape (not a deny or error page of Anubis). */
  public static boolean hasChallenge(String html) {
    return parse(html) != null;
  }

  private static @Nullable String script(String html, String id) {
    Matcher m = Pattern.compile("<script\\s+id=\"" + id + "\"[^>]*>(.*?)</script>", Pattern.DOTALL).matcher(html);
    return m.find() ? m.group(1).strip() : null;
  }

  /** The challenge of a page, or null when the page has none or its JSON is not the known shape. */
  static @Nullable Challenge parse(String html) {
    String data = script(html, "anubis_challenge");
    if (data == null) return null;
    try {
      JsonNode root = JSON.readTree(data);
      JsonNode rules = root.path("rules");
      JsonNode c = root.path("challenge");
      String id = c.path("id").asString("");
      String random = c.path("randomData").asString("");
      if (id.isEmpty() || random.isEmpty() || !rules.has("algorithm")) return null;
      List<String> ext = new ArrayList<>();
      c.path("extensions").forEach(e -> ext.add(e.asString("")));
      rules.path("extensions").forEach(e -> ext.add(e.asString("")));
      int difficulty = Math.max(rules.path("difficulty").asInt(0), c.path("difficulty").asInt(0));
      return new Challenge(id, random, rules.path("algorithm").asString(""), c.path("method").asString(""), difficulty,
          ext, text(html, "anubis_base_prefix"), text(html, "anubis_public_url"));
    } catch (RuntimeException e) {
      return null;
    }
  }

  /** A script holding one JSON string ({@code ""}): its value, empty when absent. */
  private static String text(String html, String id) {
    String s = script(html, id);
    if (s == null) return "";
    try {
      return JSON.readTree(s).asString("");
    } catch (RuntimeException e) {
      return "<invalid>";
    }
  }

  /** Why the challenge is not answered, or null when it is. */
  private @Nullable String unsupported(Challenge c) {
    if (!POW.contains(c.algorithm()) || !c.algorithm().equals(c.method())) {
      return "algorithm " + c.algorithm() + " (method " + c.method() + ") is not answered";
    }
    if (!c.extensions().isEmpty()) return "challenge extensions " + c.extensions() + " are not answered";
    if (!c.publicUrl().isEmpty()) return "an Anubis behind a public URL (auth request mode) is not answered";
    if (!BASE_PREFIX.matcher(c.basePrefix()).matches()) return "unexpected base prefix";
    if (c.difficulty() < 1) return "no difficulty";
    if (c.difficulty() > maxDifficulty) {
      return "difficulty " + c.difficulty() + " is above the limit " + maxDifficulty;
    }
    return null;
  }

  public Outcome solve(URI page, String html, PoliteHttp http) {
    return attempt(page, html, http, null).outcome();
  }

  /**
   * Solves the challenge on {@code html} (the answer of {@code page}) and sends the answer through {@code http}; the
   * cookies of the redirect are kept by {@code http}. {@code slotWait} limits the wait for an in-flight slot of a
   * limited host ({@code HostBusy}, which, like an {@code HttpProblem} of the answer's request, is not caught: the host
   * is busy or down, not unsolvable).
   */
  public Result attempt(URI page, String html, PoliteHttp http, @Nullable Duration slotWait) {
    Challenge c = parse(html);
    if (c == null) {
      return new Result(Outcome.UNSUPPORTED, "no challenge data on the Anubis page (a deny or error page, or another "
          + "Anubis version)");
    }
    String why = unsupported(c);
    if (why != null) return new Result(Outcome.UNSUPPORTED, why);
    long t0 = System.nanoTime();
    OptionalLong nonce = findNonce(c.randomData(), c.difficulty(), timeLimit);
    if (nonce.isEmpty()) {
      return new Result(Outcome.FAILED, "no nonce for difficulty " + c.difficulty() + " within " + timeLimit.toSeconds()
          + " s");
    }
    long elapsedMs = Math.max(1, (System.nanoTime() - t0) / 1_000_000);
    String response = hex(sha256(c.randomData() + nonce.getAsLong()));
    String redir = page.getRawPath() == null || page.getRawPath().isEmpty() ? "/" : page.getRawPath();
    if (page.getRawQuery() != null) redir += "?" + page.getRawQuery();
    URI pass = URI.create(page.getScheme() + "://" + page.getRawAuthority() + c.basePrefix() + PASS_PATH
        + "?id=" + enc(c.id()) + "&response=" + response + "&nonce=" + nonce.getAsLong() + "&redir=" + enc(redir)
        + "&elapsedTime=" + elapsedMs);
    HttpResponse<byte[]> resp = http.challengeStep(pass, Map.of("Accept", "text/html"), slotWait);
    int s = resp.statusCode();
    boolean cookie = resp.headers().allValues("Set-Cookie").stream()
        .anyMatch(h -> h.toLowerCase(java.util.Locale.ROOT).contains("anubis-auth"));
    if (s >= 300 && s < 400 && cookie) return new Result(Outcome.SOLVED, "answered with difficulty " + c.difficulty());
    return new Result(Outcome.FAILED, "the pass-challenge request was answered with HTTP " + s
        + (s >= 300 && s < 400 ? " without an auth cookie" : ""));
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  /**
   * The first nonce (from 0) whose SHA-256 of {@code data + nonce} starts with {@code difficulty} zero hex digits,
   * empty after {@code limit} (or an interrupt).
   */
  static OptionalLong findNonce(String data, int difficulty, Duration limit) {
    MessageDigest md = digest();
    byte[] prefix = data.getBytes(StandardCharsets.UTF_8);
    int zeroBytes = difficulty / 2;
    boolean odd = difficulty % 2 != 0;
    byte[] out = new byte[32];
    long deadline = System.nanoTime() + limit.toNanos();
    for (long nonce = 0; ; nonce++) {
      if ((nonce & 0x3FFF) == 0 && (System.nanoTime() - deadline >= 0 || Thread.currentThread().isInterrupted())) {
        return OptionalLong.empty();
      }
      md.update(prefix);
      md.update(Long.toString(nonce).getBytes(StandardCharsets.US_ASCII));
      try {
        md.digest(out, 0, out.length);
      } catch (java.security.DigestException e) {
        throw new IllegalStateException(e);
      }
      boolean ok = true;
      for (int i = 0; i < zeroBytes && ok; i++) ok = out[i] == 0;
      if (ok && odd) ok = (out[zeroBytes] & 0xF0) == 0;
      if (ok) return OptionalLong.of(nonce);
    }
  }

  private static MessageDigest digest() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static byte[] sha256(String s) {
    return digest().digest(s.getBytes(StandardCharsets.UTF_8));
  }

  private static String hex(byte[] b) {
    StringBuilder sb = new StringBuilder(b.length * 2);
    for (byte x : b) sb.append(Character.forDigit((x >> 4) & 0xF, 16)).append(Character.forDigit(x & 0xF, 16));
    return sb.toString();
  }
}
