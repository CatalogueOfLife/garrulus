package org.catalogueoflife.garrulus.eval;

import org.catalogueoflife.garrulus.eval.corpus.CorpusManifest;
import org.catalogueoflife.garrulus.eval.corpus.CorpusRebuilder;
import org.catalogueoflife.garrulus.eval.corpus.CorpusStore;
import org.catalogueoflife.garrulus.eval.corpus.GoldDocument;
import org.catalogueoflife.garrulus.eval.curated.ActsSelector;
import org.catalogueoflife.garrulus.eval.curated.CuratedManifest;
import org.catalogueoflife.garrulus.eval.curated.CuratedSelector;
import org.catalogueoflife.garrulus.eval.curated.FalseHitsSelector;
import org.catalogueoflife.garrulus.eval.curated.LabelStudioExporter;
import org.catalogueoflife.garrulus.eval.curated.LabelStudioImporter;
import org.catalogueoflife.garrulus.eval.curated.PreTagger;
import org.catalogueoflife.garrulus.eval.curated.ProvisionalGold;
import org.catalogueoflife.garrulus.finder.dict.ColDictionary;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryBuilder;
import org.catalogueoflife.garrulus.finder.dict.ColDictionaryIO;
import org.catalogueoflife.garrulus.finder.dict.CommonWords;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.catalogueoflife.garrulus.eval.corpus.OpenAlexClient;
import org.catalogueoflife.garrulus.eval.corpus.PensoftFetcher;
import org.catalogueoflife.garrulus.eval.score.EvalReport;
import org.catalogueoflife.garrulus.eval.score.MatchMode;
import org.catalogueoflife.garrulus.eval.score.Metrics;
import org.catalogueoflife.garrulus.eval.score.ReportWriter;
import org.catalogueoflife.garrulus.eval.score.ScoreOptions;
import org.catalogueoflife.garrulus.eval.score.Scorer;
import org.catalogueoflife.garrulus.finder.api.FinderOptions;
import org.catalogueoflife.garrulus.finder.api.FinderResult;
import org.catalogueoflife.garrulus.finder.api.NameFinder;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.eval.modeb.GrobidClient;
import org.catalogueoflife.garrulus.eval.modeb.ModeBRunner;
import org.catalogueoflife.garrulus.eval.modeb.PdfDownloader;
import org.catalogueoflife.garrulus.eval.modeb.PmcPdfLocator;
import org.catalogueoflife.garrulus.eval.tune.JudgeTrainer;
import org.catalogueoflife.garrulus.eval.tune.LlmJudgeEval;
import org.catalogueoflife.garrulus.eval.tune.JudgeTuner;
import org.catalogueoflife.garrulus.eval.tune.SalienceTuner;
import org.catalogueoflife.garrulus.finder.salience.SalienceProperties;
import org.catalogueoflife.garrulus.finder.api.BlockType;
import org.catalogueoflife.garrulus.finder.api.CodePoints;
import org.catalogueoflife.garrulus.finder.api.Document;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineConfig;
import org.catalogueoflife.garrulus.finder.doc.TeiConverter;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineFactory;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** The evaluation command line. More subcommands arrive with later tasks. */
@Command(name = "eval", mixinStandardHelpOptions = true, subcommands = {EvalCli.FetchPensoft.class, EvalCli.RebuildPensoft.class, EvalCli.Run.class, EvalCli.CuratedSelect.class,
    EvalCli.LiveSelect.class, EvalCli.FalseHitsSelect.class, EvalCli.CuratedAddActs.class, EvalCli.LsExport.class, EvalCli.LsImport.class, EvalCli.LsProvisional.class, EvalCli.BuildDictionary.class, EvalCli.FetchPdf.class, EvalCli.Tune.class, EvalCli.TrainJudge.class, EvalCli.LlmJudge.class, EvalCli.TuneSalience.class,
    EvalCli.Compare.class, EvalCli.Gap.class, EvalCli.GoldSuspectsCmd.class, EvalCli.ExplainCmd.class, EvalCli.GoldFix.class, EvalCli.BuildLexicon.class},
    description = "Name finder evaluation")
public class EvalCli implements Runnable {
  public static void main(String[] args) {
    System.exit(commandLine().execute(args));
  }

  static CommandLine commandLine() {
    CommandLine cl = new CommandLine(new EvalCli());
    cl.setExecutionExceptionHandler((ex, c, pr) -> {
      System.err.println("Error: " + ex.getMessage());
      return 1;
    });
    return cl;
  }

  @Override
  public void run() {
    new CommandLine(this).usage(System.out);
  }

  @Command(name = "fetch-pensoft", mixinStandardHelpOptions = true,
      description = "Samples open access Pensoft articles via OpenAlex, downloads their TaxPub XML and builds the silver corpus")
  public static class FetchPensoft implements Callable<Integer> {
    @Option(names = "--n", required = true, description = "number of documents") int n;
    @Option(names = "--dev", defaultValue = "0", description = "how many of them go to the dev split (the rest to test), unless --split is given") int dev;
    @Option(names = "--split", description = "one split for every document instead of dev and test, e.g. train") String split;
    @Option(names = "--from-date", defaultValue = "2024-01-01", description = "works published from this date on, default ${DEFAULT-VALUE}") String fromDate;
    @Option(names = "--exclude", description = "a manifest whose DOIs are left out (repeatable), e.g. the eval corpora's") List<Path> exclude;
    @Option(names = "--seed", required = true, description = "seed of the deterministic shuffle") long seed;
    @Option(names = "--out", required = true, description = "output directory") Path out;

    @Override
    public Integer call() throws Exception {
      if (dev < 0 || dev > n) throw new IllegalArgumentException("--dev must be between 0 and --n");
      if (split != null && split.equals("test")) throw new IllegalArgumentException("--split test: test documents come from the eval corpora only");
      HttpClient http = PensoftFetcher.defaultClient();
      PensoftFetcher fetcher = new PensoftFetcher(http, new OpenAlexClient(http, System.getenv("OPENALEX_API_KEY")));
      java.util.Set<String> excluded = new java.util.HashSet<>();
      for (Path m : exclude == null ? List.<Path>of() : exclude) excluded.addAll(PensoftFetcher.manifestDois(m));
      List<CorpusManifest.Row> candidates = PensoftFetcher.without(fetcher.candidates(seed, fromDate), excluded, "");
      System.err.println(candidates.size() + " candidate documents with a CC-BY or CC0 licence");
      List<CorpusManifest.Row> rows = new ArrayList<>();
      List<GoldDocument> docs = new ArrayList<>();
      int skipped = 0;
      for (CorpusManifest.Row cand : candidates) {
        if (docs.size() >= n) break;
        // the split depends on the number of successes so far, so skipped documents do not unbalance it
        CorpusManifest.Row row = cand.withSplit(split != null ? split : docs.size() < dev ? "dev" : "test");
        try {
          docs.add(fetcher.fetch(row));
          rows.add(row);
          if (docs.size() % 25 == 0) System.err.println(docs.size() + "/" + n + " fetched");
        } catch (RuntimeException e) {
          skipped++;
          System.err.println("skipping " + row.doi() + ": " + e.getMessage());
        }
      }
      Files.createDirectories(out);
      new CorpusManifest(rows).write(out.resolve("manifest.tsv"));
      CorpusStore.write(out.resolve("gold.jsonl.gz"), docs);
      System.err.println("Wrote " + docs.size() + " documents to " + out + ", skipped " + skipped
          + (docs.size() < n ? "; only " + docs.size() + " of " + n + " could be built, candidates ran out" : ""));
      return 0;
    }
  }

  @Command(name = "rebuild-pensoft", mixinStandardHelpOptions = true,
      description = "Re-fetches the TaxPub XML of every manifest row and re-extracts the gold with the current code, without resampling")
  public static class RebuildPensoft implements Callable<Integer> {
    @Option(names = "--corpus", required = true, description = "corpus directory holding manifest.tsv and gold.jsonl.gz") Path corpus;

    @Override
    public Integer call() throws Exception {
      CorpusManifest manifest = CorpusManifest.read(corpus.resolve("manifest.tsv"));
      Path gold = corpus.resolve("gold.jsonl.gz");
      List<GoldDocument> old = Files.exists(gold) ? CorpusStore.read(gold, null) : List.of();
      HttpClient http = PensoftFetcher.defaultClient();
      PensoftFetcher fetcher = new PensoftFetcher(http, new OpenAlexClient(http, System.getenv("OPENALEX_API_KEY")));
      System.err.println("Rebuilding " + manifest.rows().size() + " documents of " + corpus);
      CorpusRebuilder.Result r = CorpusRebuilder.rebuild(manifest, old, fetcher::fetch, System.err::println);
      CorpusStore.write(gold, r.documents());
      CorpusRebuilder.Stats s = r.stats();
      System.out.println("documents: " + s.documents() + " in manifest, " + s.rebuilt() + " rebuilt, " + s.keptOld()
          + " kept from the previous corpus" + (s.failed().isEmpty() ? "" : " " + s.failed()));
      System.out.println("documents changed: " + s.documentsChanged() + " (text changed in " + s.textChanged() + ")");
      System.out.println("names: " + s.oldNames() + " -> " + s.newNames() + "; changed " + s.namesChanged() + ", added "
          + s.namesAdded() + ", removed " + s.namesRemoved() + " (name texts per block, compared as multisets)");
      System.out.println("acts: " + s.oldActs() + " -> " + s.newActs());
      System.out.println("Wrote " + gold);
      return 0;
    }
  }

  @Command(name = "build-dictionary", mixinStandardHelpOptions = true,
      description = "Builds the COL XR word dictionary (dictionary-<releaseKey>.bin) by streaming NameUsage.tsv from the XR zip")
  public static class BuildDictionary implements Callable<Integer> {
    @Option(names = "--xr", required = true, description = "XR zip: an http(s) URL (streamed) or a local path") String xr;
    @Option(names = "--out", required = true, description = "output directory") Path out;

    @Override
    public Integer call() throws Exception {
      Files.createDirectories(out);
      long t0 = System.nanoTime();
      CommonWords common =
          CommonWords.load(CommonWords.DEFAULT_LANGS);
      ColDictionary d;
      if (xr.startsWith("http://") || xr.startsWith("https://")) {
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(xr))
            .header("User-Agent", "Garrulus-eval/0.1 (+https://www.catalogueoflife.org)").GET().build();
        HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) throw new IOException("HTTP " + resp.statusCode() + " for " + xr);
        try (InputStream in = resp.body()) {
          d = ColDictionaryBuilder.fromXrZip(in, common);
        }
      } else {
        d = ColDictionaryBuilder.fromXrZip(Path.of(xr), common);
      }
      double buildSec = (System.nanoTime() - t0) / 1e9;
      Path file = out.resolve("dictionary-" + d.releaseKey() + ".bin");
      ColDictionaryIO.write(d, file);
      long t1 = System.nanoTime();
      ColDictionary back = ColDictionaryIO.read(file);
      double loadSec = (System.nanoTime() - t1) / 1e9;
      System.out.println(back.stats());
      System.out.printf(Locale.ROOT, "file %s, %.1f MB; built in %.0f s, loaded in %.2f s%n",
          file, Files.size(file) / 1048576.0, buildSec, loadSec);
      return 0;
    }
  }

  /**
   * The documents of one split of a corpus; curated abstracts stored without text are re-fetched from OpenAlex, and one
   * whose text OpenAlex has changed since the annotation is left out with a warning (its spans would no longer fit).
   */
  static List<GoldDocument> readSplit(Path corpus, @Nullable String split) throws IOException {
    List<GoldDocument> docs = CorpusStore.read(corpus.resolve("gold.jsonl.gz"), refetcher(),
        m -> System.err.println("WARN " + m)).stream()
        .filter(d -> split == null || splits(split).contains(d.split())).toList();
    if (docs.isEmpty()) throw new IllegalArgumentException("No documents" + (split == null ? "" : " in split " + split) + " in " + corpus);
    return docs;
  }

  /** Puts back the texts that may not be stored: OpenAlex for curated abstracts, garrulus.app for the live set. */
  static org.catalogueoflife.garrulus.eval.corpus.TextRefetcher refetcher() {
    HttpClient http = PensoftFetcher.defaultClient();
    return new org.catalogueoflife.garrulus.eval.corpus.RoutingRefetcher(
        new org.catalogueoflife.garrulus.eval.corpus.OpenAlexAbstractRefetcher(new OpenAlexClient(http, System.getenv("OPENALEX_API_KEY")),
            Path.of("eval/work/openalex-cache")),
        new org.catalogueoflife.garrulus.eval.corpus.LiveAbstractRefetcher(org.catalogueoflife.garrulus.eval.corpus.GarrulusClient.defaults(http)));
  }

  static void checkSplit(String split) {
    for (String s : splits(split)) {
      if (!s.equals("dev") && !s.equals("test") && !s.equals("train")) {
        throw new IllegalArgumentException("--split must be dev, test or train (comma-separated)");
      }
    }
  }

  /** A comma-separated list of splits. */
  static List<String> splits(String split) {
    return java.util.Arrays.stream(split.split(",")).map(String::strip).filter(x -> !x.isEmpty()).toList();
  }

  /** The splits to train or tune on: dev and train, never test (reports quote test). */
  static List<String> trainingSplits(String split) {
    List<String> out = splits(split);
    if (out.isEmpty() || out.stream().anyMatch(x -> !x.equals("dev") && !x.equals("train"))) {
      throw new IllegalArgumentException("Training and tuning run on dev and train only, never test: " + split);
    }
    return out;
  }

  /** The documents are Pensoft articles (their corpus, not the directory name): Pensoft scoring rules and mode B apply. */
  static boolean isPensoft(List<GoldDocument> docs) {
    return !docs.isEmpty() && docs.stream().allMatch(d -> "pensoft".equals(d.corpus()));
  }

  /** GROBID at GROBID_URL, default http://localhost:8070 (docker compose --profile grobid up -d grobid). */
  static GrobidClient grobid() {
    String url = System.getenv("GROBID_URL");
    return new GrobidClient(
        URI.create(url == null || url.isBlank() ? GrobidClient.DEFAULT_URL : url),
        HttpClient.newHttpClient());
  }

  /**
   * Mode B for the Pensoft corpus: PDFs from the PMC open data copy if there is one, else from pensoft.net. With
   * cacheOnly, a document without a cached PDF is skipped instead of downloaded.
   */
  static ModeBRunner modeB(Predicate<String> isKnownWord, int parallel,
                                                                     boolean cacheOnly) {
    HttpClient http = PdfDownloader.defaultClient();
    ModeBRunner.PdfSource source = cacheOnly
        ? g -> { throw new IOException("no PDF in the cache (fill it with fetch-pdf)"); }
        : ModeBRunner.PdfSource.pmcThenPensoft(
            new PdfDownloader(http),
            new PmcPdfLocator(http), System.err::println);
    return new ModeBRunner(source, grobid(), isKnownWord, parallel, System.err::println);
  }

  @Command(name = "fetch-pdf", mixinStandardHelpOptions = true,
      description = "Downloads the PDFs of a corpus (PMC open data copy first, else pensoft.net) and converts them with GROBID into the cache that run --mode B reads, so that all finders see the same documents")
  public static class FetchPdf implements Callable<Integer> {
    @Option(names = "--corpus", required = true, description = "corpus directory holding gold.jsonl.gz") Path corpus;
    @Option(names = "--split", description = "dev or test, default both") String split;
    @Option(names = "--pdf-cache", defaultValue = "eval/work/pdf", description = "PDF and TEI cache, default ${DEFAULT-VALUE}") Path cache;
    @Option(names = "--parallel", defaultValue = "4", description = "documents in flight at once (download starts stay at 1/s), default ${DEFAULT-VALUE}") int parallel;

    @Override
    public Integer call() throws Exception {
      if (split != null) checkSplit(split);
      List<GoldDocument> docs = readSplit(corpus, split);
      Map<String, String> failed = modeB(w -> false, parallel, false).prefetch(docs, cache);
      System.out.println((docs.size() - failed.size()) + " of " + docs.size() + " documents have TEI in " + cache
          + (failed.isEmpty() ? "" : "; failed: " + failed.size()));
      failed.forEach((id, why) -> System.out.println("  " + id + ": " + why));
      return 0;
    }
  }

  @Command(name = "tune", mixinStandardHelpOptions = true,
      description = "Grid search over the pipeline judge (threshold and weights) on a dev split; prints the best settings and the config overrides to put into pipeline-defaults.json")
  public static class Tune implements Callable<Integer> {
    /**
     * The default grid, besides the threshold: the largest weights that fire on stripped text (italic, gnfinderOdds,
     * ambiguousWord; taxonMarkup never fires there) and the weights behind the main false positive buckets
     * (dictHit.NONE, partialSupport). The threshold range (0.3 to 0.8) is fixed by the plan. A value at the edge of its
     * range means the search may want to go further: partialSupport settled on -8, the edge of the first grid, so the
     * grid now reaches -12 (Ruling Z2).
     */
    static final String DEFAULT_GRID = "italic=1,2,3,4,5,6,7;gnfinderOdds=2,4,6,8,10,12,16;ambiguousWord=-1,-2.5,-4,-6;"
        + "dictHit.NONE=0,-1,-2,-3,-4,-5;partialSupport=-0.5,-2,-4,-6,-8,-10,-12";

    @Option(names = "--corpus", required = true, description = "corpus directory holding gold.jsonl.gz") Path corpus;
    @Option(names = "--split", defaultValue = "dev", description = "the split to tune on; never test, default ${DEFAULT-VALUE}") String split;
    @Option(names = "--modes", split = ",", defaultValue = "A", description = "A, B or A,B: the objective is the mean names F1 over the modes (A: STRICT spans, B: per document), default ${DEFAULT-VALUE}") List<String> modes;
    @Option(names = "--thresholds", split = ",", defaultValue = "0.3,0.4,0.5,0.6,0.7,0.8", description = "judge thresholds, default ${DEFAULT-VALUE}") double[] thresholds;
    @Option(names = "--grid", defaultValue = DEFAULT_GRID, description = "weights and their values, name=v1,v2;name=..., default ${DEFAULT-VALUE}") String grid;
    @Option(names = "--top", defaultValue = "10", description = "settings to print, default ${DEFAULT-VALUE}") int top;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;
    @Option(names = "--pdf-cache", defaultValue = "eval/work/pdf", description = "mode B: PDF and TEI cache, default ${DEFAULT-VALUE}") Path pdfCache;
    @Option(names = "--parallel", defaultValue = "4", description = "mode B: documents downloaded and converted at once, default ${DEFAULT-VALUE}") int parallel;
    @Option(names = "--cache-only", description = "mode B: use only PDFs already in the cache, skip the others") boolean cacheOnly;

    @Override
    public Integer call() throws Exception {
      trainingSplits(split);
      Path dictFile = FinderFactory.dictionaryFile(dictionary, System::getenv);
      ColDictionary dict = PipelineFactory.readDictionary(dictFile);
      var finder = PipelineFactory.create(dict,
          PipelineFactory.gnfinder(System.getenv(FinderFactory.GNFINDER_ENV)),
          FinderFactory.baseConfig(System::getenv));
      var base = finder.config();
      List<GoldDocument> docs = readSplit(corpus, split);
      String corpusName = corpus.toAbsolutePath().normalize().getFileName().toString();
      java.util.Set<BlockType> excluded = isPensoft(docs)
          ? ScoreOptions.pensoft(MatchMode.STRICT).excludedBlocks() : ScoreOptions.curated(MatchMode.STRICT).excludedBlocks();

      List<JudgeTuner.Target> targets = new ArrayList<>();
      for (String mode : modes) {
        String m = mode.strip().toUpperCase(Locale.ROOT);
        long t0 = System.nanoTime();
        Map<String, PipelineNameFinder.Prepared> prepared = new LinkedHashMap<>();
        List<GoldDocument> gold;
        boolean docLevel;
        if (m.equals("A")) {
          for (GoldDocument d : docs) prepared.put(d.docId(), finder.prepare(d.document(), FinderOptions.defaults()));
          gold = docs;
          docLevel = false;
        } else if (m.equals("B")) {
          var converted = modeB(dict::isKnownWord, parallel, cacheOnly).convert(docs, pdfCache);
          converted.documents().forEach((id, d) -> prepared.put(id, finder.prepare(d, FinderOptions.defaults())));
          gold = converted.scored(docs);
          docLevel = true;
          if (!converted.failures().isEmpty()) System.err.println("mode B: " + converted.failures().size() + " documents skipped");
        } else {
          throw new IllegalArgumentException("--modes takes A and/or B, not " + mode);
        }
        System.err.printf(Locale.ROOT, "mode %s: %d documents prepared in %.0f s%n", m, gold.size(), (System.nanoTime() - t0) / 1e9);
        targets.add(new JudgeTuner.Target(m, gold, prepared,
            new ScoreOptions(MatchMode.STRICT, excluded, docLevel)));
      }

      LinkedHashMap<String, double[]> values = parseGrid(grid);
      var tuner = new JudgeTuner(base, List.copyOf(values.keySet()), targets);
      var points = JudgeTuner.grid(base, thresholds, values);
      long t1 = System.nanoTime();
      var ranked = tuner.search(points);
      System.out.printf(Locale.ROOT, "%d settings searched in %.1f s; objective: mean names F1 over modes %s on %s/%s%n",
          points.size(), (System.nanoTime() - t1) / 1e9, String.join(",", modes), corpusName, split);
      System.out.println("Tuned: judgeThreshold, " + String.join(", ", values.keySet()) + "; all other weights as in pipeline-defaults.json");
      printOutcome("base", tuner.evaluate(tuner.baseSetting()), targets, values);
      for (int i = 0; i < Math.min(top, ranked.size()); i++) printOutcome("#" + (i + 1), ranked.get(i), targets, values);

      // the real pipeline and scorer on the best setting, to confirm the fast counts
      var best = ranked.get(0);
      for (var t : targets) {
        Map<String, FinderResult> results = new LinkedHashMap<>();
        var judge = new ThresholdJudge(best.setting().weights(), base.judgeBias(),
            best.setting().threshold());
        t.prepared().forEach((id, p) -> results.put(id, finder.finish(p, judge)));
        Map<String, Document> predicted = new LinkedHashMap<>();
        t.prepared().forEach((id, p) -> predicted.put(id, p.document()));
        Metrics real = Scorer.score(t.gold(), results, t.opts(), "pipeline", corpusName, t.label(), predicted).names();
        System.out.printf(Locale.ROOT, "check mode %s with the real scorer: P=%.3f R=%.3f F1=%.3f (tp %d, fp %d, fn %d)%n",
            t.label(), real.precision(), real.recall(), real.f1(), real.tp(), real.fp(), real.fn());
      }
      System.out.println("Best config overrides:");
      System.out.println(best.setting().overridesJson(base));
      return 0;
    }

    static LinkedHashMap<String, double[]> parseGrid(String spec) {
      LinkedHashMap<String, double[]> out = new LinkedHashMap<>();
      for (String part : spec.split(";")) {
        if (part.isBlank()) continue;
        int eq = part.indexOf('=');
        if (eq < 0) throw new IllegalArgumentException("--grid entries look like name=v1,v2: " + part);
        String[] vs = part.substring(eq + 1).split(",");
        double[] d = new double[vs.length];
        for (int i = 0; i < vs.length; i++) d[i] = Double.parseDouble(vs[i].strip());
        out.put(part.substring(0, eq).strip(), d);
      }
      return out;
    }

    private static void printOutcome(String label, JudgeTuner.Outcome o,
                                     List<JudgeTuner.Target> targets,
                                     LinkedHashMap<String, double[]> values) {
      StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%-5s objective %.4f | threshold %.2f", label, o.objective(),
          o.setting().threshold()));
      for (String k : values.keySet()) sb.append(String.format(Locale.ROOT, ", %s %.2f", k, o.setting().weights().get(k)));
      for (int i = 0; i < targets.size(); i++) {
        Metrics m = o.names().get(i);
        sb.append(String.format(Locale.ROOT, " | %s P=%.3f R=%.3f F1=%.3f (fp %d, fn %d)", targets.get(i).label(), m.precision(),
            m.recall(), m.f1(), m.fp(), m.fn()));
      }
      System.out.println(sb);
    }
  }

  @Command(name = "train-judge", mixinStandardHelpOptions = true,
      description = "Trains the pipeline judge (M7): all weights and the bias by L2-regularised logistic regression on the "
          + "judged candidates of one or more dev corpora (mode A), lambda by cross-validation, the threshold by F1; prints "
          + "the overrides for pipeline-defaults.json")
  public static class TrainJudge implements Callable<Integer> {
    @Option(names = "--corpus", required = true, description = "corpus directory holding gold.jsonl.gz; repeat to train on several (objective: mean names F1)") List<Path> corpora;
    @Option(names = "--split", defaultValue = "dev", description = "the split to train on; never test, default ${DEFAULT-VALUE}") String split;
    @Option(names = "--test", description = "also score the test split of each corpus with the base and the trained judge (no fitting on it)") boolean test;
    @Option(names = "--mode-b", description = "also add mode B (GROBID TEI of the PDFs, no italics; per document) of the pensoft corpus, from the PDF cache only") boolean modeB;
    @Option(names = "--abstracts", description = "also add an abstract-only target (TITLE and ABSTRACT blocks) of every Pensoft corpus") boolean abstracts;
    @Option(names = "--balance", description = "every target weighs the same in the fit, however many candidates it has") boolean balance;
    @Option(names = "--by-corpus", description = "curated and Pensoft targets get their own copy of every weight next to the shared one; the curated judge is printed") boolean byCorpus;
    @Option(names = "--pdf-cache", defaultValue = "eval/work/pdf", description = "mode B: PDF and TEI cache, default ${DEFAULT-VALUE}") Path pdfCache;
    @Option(names = "--weight", description = "<corpus directory name>=<factor>: the examples of every target of that corpus (mode A and B, abstracts) weigh <factor> times as much in the fit and in the cross-validation; repeatable, a positive number") List<String> weights;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;
    @Spec CommandSpec spec;
    private @Nullable ColDictionary dict;
    /** The corpus directory name of every target built by {@link #targetsFor} and {@link #targets}, by identity. */
    private final Map<JudgeTuner.Target, String> owners = new java.util.IdentityHashMap<>();

    /**
     * The {@code --weight} values as a map from corpus directory name to factor.
     *
     * @throws CommandLine.ParameterException for a value without {@code =}, a factor that is not a positive finite number,
     *     a key that is none of the corpora's directory names, or a key given twice
     */
    static Map<String, Double> parseWeights(CommandLine cmd, @Nullable List<String> raw, List<Path> corpora) {
      Map<String, Double> out = new LinkedHashMap<>();
      if (raw == null) return out;
      List<String> names = corpora.stream().map(TrainJudge::corpusName).toList();
      for (String w : raw) {
        int eq = w.indexOf('=');
        if (eq <= 0 || eq == w.length() - 1) {
          throw new CommandLine.ParameterException(cmd, "--weight must be <corpus directory name>=<factor>, not '" + w + "'");
        }
        String key = w.substring(0, eq).strip();
        double factor;
        try {
          factor = Double.parseDouble(w.substring(eq + 1).strip());
        } catch (NumberFormatException e) {
          throw new CommandLine.ParameterException(cmd, "--weight " + w + ": the factor is not a number");
        }
        if (!(factor > 0) || Double.isInfinite(factor)) {
          throw new CommandLine.ParameterException(cmd, "--weight " + w + ": the factor must be a positive, finite number");
        }
        if (!names.contains(key)) {
          throw new CommandLine.ParameterException(cmd, "--weight " + w + ": no --corpus directory is named '" + key
              + "' (the corpora: " + names + ")");
        }
        if (out.put(key, factor) != null) {
          throw new CommandLine.ParameterException(cmd, "--weight " + w + ": the corpus '" + key + "' is weighted twice");
        }
      }
      return out;
    }

    private static String corpusName(Path corpus) {
      return corpus.toAbsolutePath().normalize().getFileName().toString();
    }

    /** The factor of each target: that of its corpus, 1 when the corpus has none; empty when no weight was given. */
    private List<Double> factors(List<JudgeTuner.Target> targets, Map<String, Double> byCorpusName) {
      if (byCorpusName.isEmpty()) return List.of();
      return targets.stream().map(t -> byCorpusName.getOrDefault(owners.get(t), 1.0)).toList();
    }

    @Override
    public Integer call() throws Exception {
      trainingSplits(split);
      Map<String, Double> factorOf = parseWeights(spec.commandLine(), weights, corpora);
      dict = PipelineFactory.readDictionary(FinderFactory.dictionaryFile(dictionary, System::getenv));
      var finder = PipelineFactory.create(dict, PipelineFactory.gnfinder(System.getenv(FinderFactory.GNFINDER_ENV)),
          FinderFactory.baseConfig(System::getenv));
      var base = finder.config();
      List<JudgeTuner.Target> dev = targets(finder, split);
      var r = JudgeTrainer.train(base, dev, balance, byCorpus, factors(dev, factorOf));
      if (!factorOf.isEmpty()) System.out.println("weights applied to the examples of the fit: " + factorOf);
      System.out.printf(Locale.ROOT, "%d judged candidates (%d gold) from %d documents; lambda %s by 5-fold cross-validation %s%n",
          r.examples(), r.positives(), dev.stream().mapToInt(t -> t.gold().size()).sum(), r.lambda(), r.cvLogLoss());
      var tuner = new JudgeTuner(base, List.of(), dev);
      print("base    dev", tuner.evaluate(tuner.baseSetting()), dev);
      print("trained dev", r.outcome(), dev);
      System.out.printf(Locale.ROOT, "held-out mean F1 by threshold %s; standard error at the best %.4f%n",
          r.heldOutF1().entrySet().stream().map(e -> String.format(Locale.ROOT, "%.2f=%.4f", e.getKey(), e.getValue())).toList(),
          r.heldOutSe());
      if (test) {
        List<JudgeTuner.Target> held = targets(finder, "test");
        var baseTest = new JudgeTuner(base, List.of(), held);
        print("base    test", baseTest.evaluate(baseTest.baseSetting()), held);
        var trained = base.withOverrides(r.overridesJson());
        var trainedTest = new JudgeTuner(trained, List.of(), held);
        print("trained test", trainedTest.evaluate(trainedTest.baseSetting()), held);
      }
      System.out.printf(Locale.ROOT, "threshold %.2f%n", r.threshold());
      System.out.println("Config overrides (pipeline-defaults.json):");
      System.out.println(r.overridesJson());
      return 0;
    }

    private List<JudgeTuner.Target> targets(PipelineNameFinder finder, String s) throws IOException {
      List<JudgeTuner.Target> out = new ArrayList<>(targetsFor(finder, corpora, s));
      if (modeB) {
        for (Path corpus : corpora) {
          List<GoldDocument> docs = readSplit(corpus, s);
          if (!isPensoft(docs)) continue;
          var converted = EvalCli.modeB(dict::isKnownWord, 4, true).convert(docs, pdfCache);
          Map<String, PipelineNameFinder.Prepared> prepared = new LinkedHashMap<>();
          converted.documents().forEach((id, d) -> prepared.put(id, finder.prepare(d, FinderOptions.defaults())));
          System.err.printf(Locale.ROOT, "pensoft-B/%s: %d documents prepared (%d without a cached PDF)%n", s,
              prepared.size(), converted.failures().size());
          var tb = new JudgeTuner.Target("pensoft-B", converted.scored(docs), prepared,
              new ScoreOptions(MatchMode.STRICT, ScoreOptions.pensoft(MatchMode.STRICT).excludedBlocks(), true));
          owners.put(tb, corpusName(corpus));
          out.add(tb);
        }
      }
      return out;
    }

    /** Mode A targets of the given corpora and split, every document prepared once. */
    List<JudgeTuner.Target> targetsFor(PipelineNameFinder finder, List<Path> corpora, String s) throws IOException {
      List<JudgeTuner.Target> out = new ArrayList<>();
      for (Path corpus : corpora) {
        String name = corpusName(corpus);
        long t0 = System.nanoTime();
        List<GoldDocument> docs = readSplit(corpus, s);
        java.util.Set<BlockType> excluded = isPensoft(docs)
            ? ScoreOptions.pensoft(MatchMode.STRICT).excludedBlocks() : ScoreOptions.curated(MatchMode.STRICT).excludedBlocks();
        Map<String, PipelineNameFinder.Prepared> prepared = new LinkedHashMap<>();
        for (GoldDocument d : docs) prepared.put(d.docId(), finder.prepare(d.document(), FinderOptions.defaults()));
        System.err.printf(Locale.ROOT, "%s/%s: %d documents prepared in %.0f s%n", name, s, docs.size(), (System.nanoTime() - t0) / 1e9);
        var ta = new JudgeTuner.Target(name, docs, prepared, new ScoreOptions(MatchMode.STRICT, excluded, false));
        owners.put(ta, name);
        out.add(ta);
        if (abstracts && isPensoft(docs)) {
          List<GoldDocument> abs = docs.stream().map(org.catalogueoflife.garrulus.eval.corpus.AbstractOnly::of)
              .filter(g -> !g.document().blocks().isEmpty()).toList();
          Map<String, PipelineNameFinder.Prepared> absPrepared = new LinkedHashMap<>();
          for (GoldDocument g : abs) absPrepared.put(g.docId(), finder.prepare(g.document(), FinderOptions.defaults()));
          var tabs = new JudgeTuner.Target(name + "-abs", abs, absPrepared, new ScoreOptions(MatchMode.STRICT, excluded, false));
          owners.put(tabs, name);
          out.add(tabs);
        }
      }
      return out;
    }

    private static void print(String label, JudgeTuner.Outcome o, List<JudgeTuner.Target> targets) {
      StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%-12s mean F1 %.4f", label, o.objective()));
      for (int i = 0; i < targets.size(); i++) {
        Metrics m = o.names().get(i);
        sb.append(String.format(Locale.ROOT, " | %s P=%.3f R=%.3f F1=%.3f (fp %d, fn %d)", targets.get(i).label(),
            m.precision(), m.recall(), m.f1(), m.fp(), m.fn()));
      }
      System.out.println(sb);
    }
  }

  @Command(name = "llm-judge", mixinStandardHelpOptions = true,
      description = "Measures a local Ollama model as the judge of a trained judge's gray zone (M7, no paid service): "
          + "names F1 of the trained judge alone and with the model deciding the candidates it scores within [low, high]")
  public static class LlmJudge implements Callable<Integer> {
    @Option(names = "--corpus", required = true, description = "corpus directory holding gold.jsonl.gz; repeatable") List<Path> corpora;
    @Option(names = "--splits", split = ",", defaultValue = "dev,test", description = "splits to score, default ${DEFAULT-VALUE}") List<String> splits;
    @Option(names = "--overrides", description = "the trained judge: pipeline config overrides as JSON (train-judge prints them); default the pipeline-defaults.json judge") String overrides;
    @Option(names = "--overrides-file", description = "the same overrides from a file") Path overridesFile;
    @Option(names = "--model", defaultValue = "qwen2.5:32b-instruct", description = "Ollama model, default ${DEFAULT-VALUE}") String model;
    @Option(names = "--ollama", defaultValue = "http://localhost:11434", description = "Ollama base URL, default ${DEFAULT-VALUE}") String ollama;
    @Option(names = "--low", defaultValue = "0.2", description = "gray zone: lowest trained score the model decides, default ${DEFAULT-VALUE}") double low;
    @Option(names = "--high", defaultValue = "0.8", description = "gray zone: highest trained score the model decides, default ${DEFAULT-VALUE}") double high;
    @Option(names = "--cache", defaultValue = "eval/work/llm", description = "answer cache directory, default ${DEFAULT-VALUE}") Path cache;
    @Option(names = "--export", description = "also write the gray-zone prompts with this model's answers as JSON lines, for eval/scripts/llm-bench.py") Path export;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;

    @Override
    public Integer call() throws Exception {
      ColDictionary dict = PipelineFactory.readDictionary(FinderFactory.dictionaryFile(dictionary, System::getenv));
      var finder = PipelineFactory.create(dict, PipelineFactory.gnfinder(System.getenv(FinderFactory.GNFINDER_ENV)),
          FinderFactory.baseConfig(System::getenv));
      String json = overridesFile != null ? Files.readString(overridesFile) : overrides == null ? "{}" : overrides;
      PipelineConfig cfg = finder.config().withOverrides(json);
      var judge = new ThresholdJudge(cfg.judgeWeights(), cfg.judgeBias(), cfg.judgeThreshold());
      var eval = new LlmJudgeEval(ollama, model, cache);
      if (export != null) eval.exportTo(export);
      System.out.printf(Locale.ROOT, "model %s, gray zone [%.2f, %.2f], trained threshold %.2f%n", model, low, high, cfg.judgeThreshold());
      for (String split : splits) {
        for (JudgeTuner.Target t : new TrainJudge().targetsFor(finder, corpora, split)) {
          long t0 = System.nanoTime();
          var o = eval.evaluate(t, judge, cfg.judgeThreshold(), low, high);
          System.out.printf(Locale.ROOT, "%s/%s: trained P=%.3f R=%.3f F1=%.3f | with LLM P=%.3f R=%.3f F1=%.3f | gray %d "
                  + "(asked %d, cached %d, %.0f s), LLM accepted %d the judge rejected, rejected %d it accepted%n",
              o.label(), split, o.trained().precision(), o.trained().recall(), o.trained().f1(), o.withLlm().precision(),
              o.withLlm().recall(), o.withLlm().f1(), o.grayZone(), o.asked(), o.cached(), (System.nanoTime() - t0) / 1e9,
              o.flippedToAccept(), o.flippedToReject());
        }
      }
      eval.closeExport();
      return 0;
    }
  }

  @Command(name = "tune-salience", mixinStandardHelpOptions = true,
      description = "Searches the salience weights and threshold that best reproduce the curated main-subject labels (micro F1 over documents with labels); prints garrulus.salience.* overrides and writes a report")
  public static class TuneSalience implements Callable<Integer> {
    @Option(names = "--corpus", required = true, description = "curated corpus directory holding gold.jsonl.gz") Path corpus;
    @Option(names = "--split", defaultValue = "dev", description = "dev or test; tune on dev, default ${DEFAULT-VALUE}") String split;
    @Option(names = "--report", defaultValue = "eval/work/salience-tuning.md", description = "markdown report, default ${DEFAULT-VALUE}") Path report;
    @Option(names = "--weights", split = ",", description = "values tried for each weight, default 0,0.1,0.2,0.3,0.4,0.5") double[] weights;
    @Option(names = "--thresholds", split = ",", description = "values tried for the threshold, default 0.20 to 0.60 step 0.05") double[] thresholds;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;
    @Option(names = "--config", defaultValue = "indexer/src/main/resources/application.yml",
        description = "application.yml whose garrulus.salience values are the baseline, default ${DEFAULT-VALUE}; the built-in defaults if missing") Path config;
    @Option(names = "--eval-only", description = "evaluate exactly the --set values (on top of the baseline) without searching, and print P/R/F1") boolean evalOnly;
    @Option(names = "--set", description = "with --eval-only: key=value,... of garrulus.salience.* without the prefix (title, abstract, act, heading, share, repeat, ubiquity, ubiquity-full-share, threshold)") String set;
    @Option(names = "--genus-guard", description = "apply the genus guard (garrulus.salience.genus-guard): a genus nothing in the document supports is no main subject") boolean genusGuard;

    @Override
    public Integer call() throws Exception {
      checkSplit(split);
      var base = SalienceTuner.readYaml(config, SalienceProperties.DEFAULTS);
      String baseSource = base.equals(SalienceProperties.DEFAULTS) ? "built-in defaults (" + config + " not read or equal)" : config.toString();
      System.out.println("Baseline weights from " + baseSource);
      var dflt = SalienceTuner.Grids.defaults();
      var grids = new SalienceTuner.Grids(weights != null ? weights : dflt.weights(), thresholds != null ? thresholds : dflt.thresholds());
      NameFinder f = FinderFactory.create("pipeline", dictionary);
      List<GoldDocument> docs = readSplit(corpus, split);
      String corpusName = corpus.toAbsolutePath().normalize().getFileName().toString();
      long t0 = System.nanoTime();
      var labelled = SalienceTuner.prepareAll(docs, g -> f.find(g.document(), FinderOptions.defaults()));
      int labels = labelled.stream().mapToInt(d -> d.gold().size()).sum();
      System.out.printf(Locale.ROOT, "%s/%s: %d documents, %d with main-subject labels (%d labels); finder run in %.0f s%n",
          corpusName, split, docs.size(), labelled.size(), labels, (System.nanoTime() - t0) / 1e9);
      if (labelled.isEmpty()) throw new IllegalStateException("No document with main-subject labels in " + corpusName + "/" + split);
      if (evalOnly) {
        var props = SalienceTuner.apply(base, set == null ? "" : set);
        Metrics m = SalienceTuner.evaluate(labelled, props, genusGuard);
        System.out.println("evaluated" + (genusGuard ? " with the genus guard" : "") + ": " + line(m));
        for (var d : labelled) {
          var x = SalienceTuner.misses(d, props, genusGuard);
          if (x.falsePositives().isEmpty() && x.demoted().isEmpty()) continue;
          System.out.println("  " + d.docId() + ": false positives " + x.falsePositives()
              + (genusGuard ? ", demoted gold " + x.demoted() : ""));
        }
        System.out.println(SalienceTuner.yaml(props));
        return 0;
      }
      // two starts: the defaults, and flat weights that escape the empty plateau a coordinate search cannot leave
      var flat = new SalienceProperties(0.2, 0.2, 0.2, 0.2, 0.2, 0.2, base.ubiquityWeight(), base.ubiquityFullShare(), base.threshold());
      Metrics before = SalienceTuner.evaluate(labelled, base, genusGuard);
      var best = SalienceTuner.search(labelled, List.of(base, flat), grids, genusGuard);
      String yaml = SalienceTuner.yaml(best.props());
      System.out.println("baseline: " + line(before));
      System.out.println("best:     " + line(best.metrics()) + " (" + best.evaluations() + " evaluations, " + best.passes() + " passes)");
      System.out.println("Best application.yml overrides:");
      System.out.println(yaml);
      StringBuilder md = new StringBuilder("# Salience tuning\n\n");
      md.append(String.format(Locale.ROOT, "Corpus %s, split %s: %d documents, %d with main-subject labels (%d labels). Ubiquity 0 (no index); "
          + "ubiquity weight %.2f and full share %.2f unchanged.%n%n", corpusName, split, docs.size(), labelled.size(), labels,
          base.ubiquityWeight(), base.ubiquityFullShare()));
      md.append("Search: coordinate descent over title, abstract, act, heading, share, repeat, threshold from the defaults and from flat weights 0.2; best of the two.\n\n");
      md.append("Genus guard " + (genusGuard ? "on" : "off") + ".\n\n");
      md.append("| | P | R | F1 | tp | fp | fn |\n|---|---|---|---|---|---|---|\n");
      md.append(row("baseline", before)).append(row("best", best.metrics()));
      md.append("\n```yaml\n").append(yaml).append("```\n");
      Files.createDirectories(report.toAbsolutePath().getParent());
      Files.writeString(report, md.toString());
      System.out.println("Report: " + report);
      return 0;
    }

    private static String line(Metrics m) {
      return String.format(Locale.ROOT, "P=%.3f R=%.3f F1=%.3f (tp %d, fp %d, fn %d)", m.precision(), m.recall(), m.f1(), m.tp(), m.fp(), m.fn());
    }

    private static String row(String l, Metrics m) {
      return String.format(Locale.ROOT, "| %s | %.3f | %.3f | %.3f | %d | %d | %d |%n", l, m.precision(), m.recall(), m.f1(), m.tp(), m.fp(), m.fn());
    }
  }

  @Command(name = "run", mixinStandardHelpOptions = true, description = "Runs a finder over a corpus split and writes a report")
  public static class Run implements Callable<Integer> {
    @Option(names = "--finder", required = true, description = "italics, gnfinder, pipeline or remote:<url> of a finder service, e.g. remote:http://localhost:8095") String finder;
    @Option(names = "--corpus", required = true, description = "corpus directory holding gold.jsonl.gz") Path corpus;
    @Option(names = "--split", required = true, description = "dev or test") String split;
    @Option(names = "--mode", required = true, description = "A (plain text) or B (documents from the PDF via GROBID at $GROBID_URL; always scored per document)") String mode;
    @Option(names = "--out", defaultValue = "eval/reports", description = "report directory, default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--match", defaultValue = "STRICT", description = "STRICT or OVERLAP, default ${DEFAULT-VALUE}") MatchMode match;
    @Option(names = "--doc-level", description = "compare the set of names per document instead of spans") boolean docLevel;
    @Option(names = "--dictionary", description = "COL dictionary file for the pipeline finder and mode B de-hyphenation, default $FINDER_DICTIONARY") Path dictionary;
    @Option(names = "--pdf-cache", defaultValue = "eval/work/pdf", description = "mode B: PDF and TEI cache, default ${DEFAULT-VALUE}") Path pdfCache;
    @Option(names = "--parallel", defaultValue = "4", description = "mode B: documents downloaded and converted at once, default ${DEFAULT-VALUE}") int parallel;
    @Option(names = "--cache-only", description = "mode B: use only PDFs already in the cache, skip the others") boolean cacheOnly;
    @Option(names = "--label", description = "a variant name appended to the finder in the report title and file name, e.g. nognf") String label;

    /** The finder name of the report: the finder, plus "-label" when a label is given. */
    static String reportName(String finder, @Nullable String label) {
      return label == null || label.isBlank() ? finder : finder + "-" + label.strip();
    }

    @Override
    public Integer call() throws Exception {
      String m = mode.toUpperCase(Locale.ROOT);
      if (!m.equals("A") && !m.equals("B")) throw new IllegalArgumentException("--mode must be A or B");
      checkSplit(split);
      NameFinder f = FinderFactory.create(finder, dictionary);
      List<GoldDocument> docs = readSplit(corpus, split);
      Map<String, FinderResult> results = new LinkedHashMap<>();
      Map<String, Document> predicted = Map.of();
      List<String> notes = new ArrayList<>();
      boolean doc = docLevel;
      if (m.equals("A")) {
        // rejected candidates too: the scorer counts gold names absorbed by a longer rejected candidate; mentions are unchanged
        for (GoldDocument d : docs) results.put(d.docId(), f.find(d.document(), new FinderOptions(true, null)));
      } else {
        doc = true; // converted blocks cannot be aligned with the gold spans
        ColDictionary dict = PipelineFactory.readDictionary(
            FinderFactory.dictionaryFile(dictionary, System::getenv));
        var converted = modeB(dict::isKnownWord, parallel, cacheOnly).convert(docs, pdfCache);
        results = ModeBRunner.find(converted, f);
        predicted = converted.documents();
        int all = docs.size();
        docs = converted.scored(docs);
        notes.add("Mode B: " + docs.size() + " of " + all + " documents converted from PDF by GROBID and scored"
            + (converted.failures().isEmpty() ? "." : "; " + converted.failures().size() + " skipped (download or conversion failed): "
            + String.join(", ", converted.failures().keySet()) + "."));
        long pmc = converted.sources().values().stream().filter(u -> u.contains("pmc-oa-opendata")).count();
        long unknown = converted.sources().values().stream().filter(u -> u.equals("unknown")).count();
        notes.add("PDF sources: " + pmc + " from the PMC Article Datasets on AWS (copies identical in spot checks (MD5)), "
            + (converted.sources().size() - pmc - unknown) + " from pensoft.net"
            + (unknown == 0 ? "." : ", " + unknown + " unknown (cached without a source URL)."));
        if (docs.isEmpty()) throw new IllegalStateException("No document could be converted from PDF");
      }
      String corpusName = corpus.toAbsolutePath().normalize().getFileName().toString();
      ScoreOptions opts = isPensoft(docs)
          ? new ScoreOptions(match, ScoreOptions.pensoft(match).excludedBlocks(), doc)
          : new ScoreOptions(match, ScoreOptions.curated(match).excludedBlocks(), doc);
      EvalReport r = Scorer.score(docs, results, opts, reportName(finder, label), corpusName, m, predicted).withNotes(notes);
      Path md = ReportWriter.write(r, out);
      notes.forEach(System.out::println);
      System.out.println(docs.size() + " documents, match " + match + (doc ? ", document level" : ""));
      line("names", r.names());
      line("acts", r.acts());
      line("contexts", r.contexts());
      line("mainSubject", r.mainSubject());
      String diag = diagnosticTotals(results.values());
      if (!diag.isEmpty()) System.out.println("Diagnostics (sum over documents): " + diag);
      System.out.println("Report: " + md);
      return 0;
    }

    /** Sums the integer diagnostics of all results, in first-seen key order. */
    static String diagnosticTotals(java.util.Collection<FinderResult> results) {
      Map<String, Long> sums = new LinkedHashMap<>();
      for (FinderResult r : results) {
        r.diagnostics().forEach((k, v) -> {
          try {
            sums.merge(k, Long.parseLong(v), Long::sum);
          } catch (NumberFormatException e) {
            // not a count
          }
        });
      }
      return sums.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(java.util.stream.Collectors.joining(", "));
    }

    private static void line(String label, Metrics x) {
      System.out.printf(Locale.ROOT, "%-12s P=%.3f R=%.3f F1=%.3f (tp %d, fp %d, fn %d)%n", label, x.precision(), x.recall(),
          x.f1(), x.tp(), x.fp(), x.fn());
    }
  }

  @Command(name = "compare", mixinStandardHelpOptions = true,
      description = "Compares the names F1 of two reports of the same documents (run's JSON) by a paired bootstrap over documents: the difference new - base with its 95% interval")
  public static class Compare implements Callable<Integer> {
    @Option(names = "--base", required = true, description = "report JSON of the base run") Path base;
    @Option(names = "--new", required = true, description = "report JSON of the run compared with it") Path candidate;
    @Option(names = "--iterations", defaultValue = "10000", description = "bootstrap resamples, default ${DEFAULT-VALUE}") int iterations;
    @Option(names = "--seed", defaultValue = "42", description = "seed of the resampling, default ${DEFAULT-VALUE}") long seed;

    @Override
    public Integer call() throws Exception {
      EvalReport a = read(base);
      EvalReport b = read(candidate);
      if (!a.namesByDocument().keySet().equals(b.namesByDocument().keySet())) {
        System.out.println("WARN the reports scored different documents (" + a.namesByDocument().size() + " and "
            + b.namesByDocument().size() + "); only the common ones are compared");
      }
      var d = org.catalogueoflife.garrulus.eval.score.PairedBootstrap.f1(a.namesByDocument(), b.namesByDocument(), iterations, seed);
      line("base " + a.finder(), a.names());
      line("new  " + b.finder(), b.names());
      System.out.printf(Locale.ROOT, "names F1 on %d common documents: base %.4f, new %.4f, difference %+.4f, 95%% interval [%+.4f, %+.4f]: %s%n",
          d.documents(), d.baseF1(), d.newF1(), d.observed(), d.low(), d.high(), d.verdict());
      if (!a.documentLevel()) System.out.println("absorbed: base " + a.absorbed() + ", new " + b.absorbed());
      return 0;
    }

    static EvalReport read(Path file) throws IOException {
      String json = Files.readString(file);
      // a report from before the per-document counts lacks the fields altogether: say so instead of failing in the mapper
      if (!FinderJson.mapper().readTree(json).has("namesByDocument")) {
        throw new IllegalArgumentException("re-run this report: it predates per-document counts: " + file);
      }
      EvalReport r = FinderJson.mapper().readValue(json, EvalReport.class);
      if (r.namesByDocument().isEmpty()) {
        throw new IllegalArgumentException("re-run this report: it predates per-document counts: " + file);
      }
      return r;
    }

    private static void line(String label, Metrics x) {
      System.out.printf(Locale.ROOT, "%-30s P=%.4f R=%.4f F1=%.4f (tp %d, fp %d, fn %d)%n", label, x.precision(), x.recall(),
          x.f1(), x.tp(), x.fp(), x.fn());
    }
  }

  @Command(name = "build-lexicon", mixinStandardHelpOptions = true,
      description = "Builds the lexicon of author surnames (from the authorships of an XR zip) and one-word places (from GeoNames dump files) that the finder reads as a resource")
  public static class BuildLexicon implements Callable<Integer> {
    @Option(names = "--xr", required = true, description = "XR zip, a local path") Path xr;
    @Option(names = "--geonames", required = true, description = "directory with cities1000.txt, admin1CodesASCII.txt, admin2Codes.txt, countryInfo.txt") Path geonames;
    @Option(names = "--out", required = true, description = "the lexicon file to write, e.g. finder-core/.../dict/lexicon-v2.bin") Path out;

    @Override
    public Integer call() throws Exception {
      org.catalogueoflife.garrulus.finder.dict.LexiconBuilder.Words words;
      try (InputStream in = Files.newInputStream(xr)) {
        words = org.catalogueoflife.garrulus.finder.dict.LexiconBuilder.fromXrZip(in);
      }
      // a COL name is never a surname or place of the lexicon, else a genus such as Rana or Rosa would be blocked
      java.util.Set<String> surnames = words.surnames();
      java.util.Set<String> places = org.catalogueoflife.garrulus.finder.dict.LexiconBuilder.withoutNames(
          org.catalogueoflife.garrulus.finder.dict.LexiconBuilder.placesFromGeoNames(geonames), words.names());
      try (var os = new java.io.BufferedOutputStream(Files.newOutputStream(out))) {
        org.catalogueoflife.garrulus.finder.dict.LexiconBuilder.write(surnames, places, os);
      }
      System.out.printf(Locale.ROOT, "%d surnames, %d places; %s, %.1f MB%n", surnames.size(), places.size(), out,
          Files.size(out) / 1048576.0);
      return 0;
    }
  }

  @Command(name = "gap", mixinStandardHelpOptions = true,
      description = "Counts the gold names whose first word the COL dictionary does not know as a genus or uninomial, and how many of those a finder finds (mode A, exact span)")
  public static class Gap implements Callable<Integer> {
    @Option(names = "--corpus", required = true, description = "corpus directory holding gold.jsonl.gz") Path corpus;
    @Option(names = "--split", required = true, description = "dev or test") String split;
    @Option(names = "--finder", description = "a finder to run in mode A (italics, gnfinder, pipeline, remote:<url>); none by default") String finder;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;

    @Override
    public Integer call() throws Exception {
      checkSplit(split);
      ColDictionary dict = PipelineFactory.readDictionary(FinderFactory.dictionaryFile(dictionary, System::getenv));
      List<GoldDocument> docs = readSplit(corpus, split);
      Map<String, FinderResult> found = null;
      if (finder != null) {
        NameFinder f = FinderFactory.create(finder, dictionary);
        found = new LinkedHashMap<>();
        for (GoldDocument d : docs) found.put(d.docId(), f.find(d.document(), FinderOptions.defaults()));
      }
      String corpusName = corpus.toAbsolutePath().normalize().getFileName().toString();
      ScoreOptions opts = isPensoft(docs) ? ScoreOptions.pensoft(MatchMode.STRICT) : ScoreOptions.curated(MatchMode.STRICT);
      var r = org.catalogueoflife.garrulus.eval.score.DictionaryGap.measure(docs, dict, found, opts);
      int full = r.known() + r.unknown();
      System.out.printf(Locale.ROOT, "%s/%s: %d gold names, %d abbreviated; of the %d others %d start with a COL genus or uninomial "
              + "(%.1f%%), %d do not (%.1f%%)%n", corpusName, split, r.names(), r.abbreviated(), full, r.known(),
          full == 0 ? 0 : 100.0 * r.known() / full, r.unknown(), full == 0 ? 0 : 100.0 * r.unknown() / full);
      if (finder != null) {
        System.out.printf(Locale.ROOT, "%s finds %d of the %d unknown ones with the exact span%n", finder, r.unknownFound(), r.unknown());
      }
      System.out.println("unknown first words: " + String.join(", ", r.unknownExamples()));
      return 0;
    }
  }

  @Command(name = "gold-suspects", mixinStandardHelpOptions = true,
      description = "Lists where the judge (the defaults with FINDER_CONFIG) and the gold disagree strongly, for a person to "
          + "check the gold: confident candidates no gold name touches (UNTAGGED), confident candidates overlapping a gold name "
          + "with another span (BOUNDARY), gold names the judge rejects firmly (DOUBTFUL). Also prints which features mark the "
          + "UNTAGGED candidates, the conventions of a silver corpus.")
  public static class GoldSuspectsCmd implements Callable<Integer> {
    @Option(names = "--corpus", required = true, description = "corpus directory holding gold.jsonl.gz; repeat") List<Path> corpora;
    @Option(names = "--split", defaultValue = "dev", description = "split(s), comma-separated, default ${DEFAULT-VALUE}") String split;
    @Option(names = "--high", defaultValue = "0.8", description = "a candidate this sure is suspect when untagged, default ${DEFAULT-VALUE}") double high;
    @Option(names = "--low", defaultValue = "0.2", description = "a gold name this unsure is suspect, default ${DEFAULT-VALUE}") double low;
    @Option(names = "--out", defaultValue = "eval/work/gold-suspects.tsv", description = "default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;

    @Override
    public Integer call() throws Exception {
      checkSplit(split);
      var dict = PipelineFactory.readDictionary(FinderFactory.dictionaryFile(dictionary, System::getenv));
      var finder = PipelineFactory.create(dict, PipelineFactory.gnfinder(System.getenv(FinderFactory.GNFINDER_ENV)),
          FinderFactory.baseConfig(System::getenv));
      var cfg = finder.config();
      var judge = new org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge(cfg.judgeWeights(), cfg.judgeBias(), cfg.judgeThreshold());
      StringBuilder tsv = new StringBuilder("corpus\tsplit\tdocId\tkind\tscore\ttext\tgold\tblockId\tstart\tend\tcontext\n");
      for (Path corpus : corpora) {
        String name = corpus.toAbsolutePath().normalize().getFileName().toString();
        List<GoldDocument> docs = readSplit(corpus, split);
        java.util.Set<BlockType> excluded = isPensoft(docs)
            ? ScoreOptions.pensoft(MatchMode.STRICT).excludedBlocks() : ScoreOptions.curated(MatchMode.STRICT).excludedBlocks();
        Map<String, Integer> kinds = new java.util.TreeMap<>();
        Map<String, int[]> lift = new java.util.TreeMap<>(); // feature -> {among untagged, among all confident}
        int untagged = 0;
        int confident = 0;
        for (GoldDocument g : docs) {
          var p = finder.prepare(g.document(), FinderOptions.defaults());
          var suspects = org.catalogueoflife.garrulus.eval.tune.GoldSuspects.find(g, p, judge, excluded, high, low);
          java.util.Set<String> untaggedSpans = new java.util.HashSet<>();
          for (var s : suspects) {
            kinds.merge(s.kind().name(), 1, Integer::sum);
            if (s.kind() == org.catalogueoflife.garrulus.eval.tune.GoldSuspects.Kind.UNTAGGED) {
              untaggedSpans.add(s.blockId() + ":" + s.start() + ":" + s.end());
            }
            tsv.append(String.join("\t", name, g.split(), g.docId(), s.kind().name(), String.format(Locale.ROOT, "%.3f", s.score()),
                tsvCell(s.text()), tsvCell(s.gold()), s.blockId(), String.valueOf(s.start()), String.valueOf(s.end()), tsvCell(s.context())))
                .append('\n');
          }
          for (var c : p.candidates()) {
            double sc = c.certain() ? 1.0 : judge.score(c.features());
            if (sc < high || c.certain()) continue;
            boolean u = untaggedSpans.contains(c.blockId() + ":" + c.start() + ":" + c.end());
            confident++;
            if (u) untagged++;
            org.catalogueoflife.garrulus.finder.pipeline.ThresholdJudge.vector(c.features()).forEach((f, v) -> {
              if (v != 0) {
                int[] a = lift.computeIfAbsent(f, k -> new int[2]);
                if (u) a[0]++;
                a[1]++;
              }
            });
          }
        }
        System.out.println(name + "/" + split + ": " + docs.size() + " documents, suspects " + kinds);
        if (untagged > 0) {
          final int ut = untagged;
          final int all = confident;
          System.out.println("  features of the judged untagged candidates (share among them / among all judged candidates >= " + high + "):");
          lift.entrySet().stream().filter(e -> e.getValue()[0] >= 5)
              .sorted(java.util.Comparator.comparingDouble(e -> -((double) e.getValue()[0] / ut) / ((double) e.getValue()[1] / all)))
              .limit(12).forEach(e -> System.out.printf(Locale.ROOT, "    %-28s %4d of %d untagged (%.0f%%), %.0f%% of all, lift %.1f%n",
                  e.getKey(), e.getValue()[0], ut, 100.0 * e.getValue()[0] / ut, 100.0 * e.getValue()[1] / all,
                  ((double) e.getValue()[0] / ut) / ((double) e.getValue()[1] / all)));
        }
      }
      if (out.toAbsolutePath().getParent() != null) Files.createDirectories(out.toAbsolutePath().getParent());
      Files.writeString(out, tsv.toString());
      System.out.println("Wrote " + out);
      return 0;
    }

    private static String tsvCell(String s) {
      return s == null ? "" : s.replaceAll("[\\t\\r\\n]+", " ");
    }
  }

  @Command(name = "curated-select", mixinStandardHelpOptions = true,
      description = "Selects the 100 curated documents (50 English abstracts, 20 non-English, 30 Pensoft excerpts) and writes manifest.tsv plus a local picks file")
  public static class CuratedSelect implements Callable<Integer> {
    @Option(names = "--seed", defaultValue = "42", description = "seed, default ${DEFAULT-VALUE}") long seed;
    @Option(names = "--out", defaultValue = "eval/corpus/curated", description = "corpus directory for manifest.tsv, default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--picks", defaultValue = "eval/work/curated-picks.jsonl.gz", description = "local file with the full picks, default ${DEFAULT-VALUE}") Path picks;
    @Option(names = "--silver", defaultValue = "eval/corpus/pensoft/manifest.tsv", description = "manifest of the silver corpus to exclude, default ${DEFAULT-VALUE}") Path silver;

    @Override
    public Integer call() throws Exception {
      HttpClient http = PensoftFetcher.defaultClient();
      OpenAlexClient oa = new OpenAlexClient(http, System.getenv("OPENALEX_API_KEY"));
      PensoftFetcher pf = new PensoftFetcher(http, oa);
      java.util.Set<String> excluded = new java.util.HashSet<>();
      CorpusManifest.read(silver).rows().forEach(r -> excluded.add(r.docId()));
      List<CuratedSelector.Pick> selected = new CuratedSelector(oa, () -> pf.candidates(seed), pf::fetch, excluded).select(seed);
      Files.createDirectories(out);
      CuratedManifest.of(selected).write(out.resolve("manifest.tsv"));
      writePicks(picks, selected);
      System.out.println(selected.size() + " documents, seed " + seed);
      Map<String, Long> counts = new java.util.TreeMap<>();
      for (CuratedSelector.Pick p : selected) {
        counts.merge("stratum " + p.stratum() + " / " + p.split(), 1L, Long::sum);
        counts.merge("licence " + p.license() + (p.textRetained() ? " (text stored)" : " (text re-fetched)"), 1L, Long::sum);
        if (!p.stratum().equals("PENSOFT")) counts.merge("language " + p.language(), 1L, Long::sum);
      }
      counts.forEach((k, v) -> System.out.println("  " + k + ": " + v));
      System.out.println("Wrote " + out.resolve("manifest.tsv") + " and " + picks);
      return 0;
    }
  }

  static void writePicks(Path picks, List<CuratedSelector.Pick> list) throws IOException {
    if (picks.toAbsolutePath().getParent() != null) Files.createDirectories(picks.toAbsolutePath().getParent());
    try (java.io.BufferedWriter w = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
        new java.util.zip.GZIPOutputStream(Files.newOutputStream(picks)), java.nio.charset.StandardCharsets.UTF_8))) {
      for (CuratedSelector.Pick p : list) {
        w.write(FinderJson.mapper().writeValueAsString(p));
        w.write('\n');
      }
    }
  }

  @Command(name = "explain", mixinStandardHelpOptions = true,
      description = "Shows every name candidate of one document with the judge's score and what each feature contributed "
          + "(feature value times weight), for finding out why a false hit was accepted and for checking a fix. The finder is "
          + "the defaults with FINDER_CONFIG merged in. A live work is read from the API (its full text when served, else "
          + "title and abstract, as production reads them); gnfinder runs at GNFINDER_URL.")
  public static class ExplainCmd implements Callable<Integer> {
    @Option(names = "--work", split = ",", description = "Garrulus work id(s), repeat or comma-separated") List<Long> works;
    @Option(names = "--api", defaultValue = org.catalogueoflife.garrulus.eval.corpus.GarrulusClient.DEFAULT_API, description = "Garrulus, default ${DEFAULT-VALUE}") String api;
    @Option(names = "--corpus", description = "corpus directory, with --doc") Path corpus;
    @Option(names = "--doc", description = "docId in the corpus") String doc;
    @Option(names = "--match", description = "only candidates whose verbatim or name contains a match of this regex") String match;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;

    @Override
    public Integer call() throws Exception {
      boolean live = works != null && !works.isEmpty();
      boolean stored = corpus != null || doc != null;
      if (live == stored || (stored && (corpus == null || doc == null))) {
        throw new IllegalArgumentException("explain needs either --work <id>... or --corpus <dir> --doc <docId>");
      }
      java.util.regex.Pattern pattern = match == null ? null : java.util.regex.Pattern.compile(match);
      var dict = PipelineFactory.readDictionary(FinderFactory.dictionaryFile(dictionary, System::getenv));
      var finder = PipelineFactory.create(dict, PipelineFactory.gnfinder(System.getenv(FinderFactory.GNFINDER_ENV)),
          FinderFactory.baseConfig(System::getenv));
      List<org.catalogueoflife.garrulus.finder.api.Document> documents = new ArrayList<>();
      if (live) {
        var client = new org.catalogueoflife.garrulus.eval.corpus.GarrulusClient(PensoftFetcher.defaultClient(), api,
            org.catalogueoflife.garrulus.eval.corpus.GarrulusClient.DEFAULT_CROSSREF, null, 100);
        for (long id : works) {
          var work = client.work(id);
          if (work == null) throw new IllegalArgumentException("No work " + id + " at " + api);
          String jats = null;
          try {
            jats = client.jats(work.path("doi").asString(null));
          } catch (RuntimeException e) {
            System.err.println("WARN no Crossref abstract for work " + id + " (" + e + "), reading the API's abstract");
          }
          var d = org.catalogueoflife.garrulus.eval.corpus.LiveDocuments.fullOrAbstract(work, jats);
          if (d == null) throw new IllegalArgumentException("Work " + id + " has no text to read");
          documents.add(d);
        }
      } else {
        documents.add(storedDocument(corpus, doc).document());
      }
      for (var d : documents) {
        var report = org.catalogueoflife.garrulus.eval.tune.Explain.report(finder, d, pattern);
        System.out.println("== " + d.id() + ": " + report.size() + " candidates"
            + (pattern == null ? "" : " matching " + pattern) + " (judge threshold " + finder.config().judgeThreshold() + ")");
        report.forEach(System.out::println);
      }
      return 0;
    }
  }

  /**
   * One document of a corpus for {@code explain}, from the stored gold: the other documents are neither re-fetched nor
   * checked, and a document of the test split is refused (its text and verdicts are never shown). A document stored
   * without text is re-fetched.
   */
  static GoldDocument storedDocument(Path corpus, String docId) {
    GoldDocument g = CorpusStore.readStored(corpus.resolve("gold.jsonl.gz")).stream().filter(d -> d.docId().equals(docId)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("No document " + docId + " in " + corpus));
    if ("test".equals(g.split())) {
      throw new IllegalArgumentException(docId + " is in the test split; explain shows dev and train documents only");
    }
    return g.textRetained() ? g : CorpusStore.refetched(g, refetcher());
  }

  @Command(name = "live-select", mixinStandardHelpOptions = true,
      description = "Selects curated documents from a running Garrulus (title and abstract as production reads them), one per journal, "
          + "pre-tags them and writes the manifest, the picks and the Label Studio tasks. Test documents are a random sample; dev "
          + "documents are the most uncertain of a larger random pool (two judges: gray zone and disagreement).")
  public static class LiveSelect implements Callable<Integer> {
    @Option(names = "--api", defaultValue = org.catalogueoflife.garrulus.eval.corpus.GarrulusClient.DEFAULT_API, description = "Garrulus, default ${DEFAULT-VALUE}") String api;
    @Option(names = "--languages", defaultValue = "en:50:50,zh:8:8,es:8:8,fr:8:8,de:8:8,pt:8:8,ru:8:8",
        description = "language:test:dev, comma-separated, default ${DEFAULT-VALUE}") String languages;
    @Option(names = "--pool", defaultValue = "3", description = "dev documents are chosen among this many times as many random works, default ${DEFAULT-VALUE}") int pool;
    @Option(names = "--seed", defaultValue = "42", description = "seed, default ${DEFAULT-VALUE}") long seed;
    @Option(names = "--judges", split = ",", defaultValue = "eval/configs/base-final2.json,eval/configs/evidence-p12.json",
        description = "pipeline overrides of the judges that pre-tag and measure uncertainty; the first also gives authorships and contexts, default ${DEFAULT-VALUE}") List<Path> judges;
    @Option(names = "--exclude", split = ",", defaultValue = "eval/corpus/curated/manifest.tsv,eval/corpus/pensoft/manifest.tsv,eval/corpus/pensoft-train-manifest.tsv",
        description = "manifests whose DOIs are never selected, default ${DEFAULT-VALUE}") List<Path> exclude;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;
    @Option(names = "--out", defaultValue = "eval/corpus/live", description = "corpus directory for manifest.tsv, default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--picks", defaultValue = "eval/work/live-picks.jsonl.gz", description = "default ${DEFAULT-VALUE}") Path picks;
    @Option(names = "--tasks", defaultValue = "eval/work/live-tasks.json", description = "Label Studio tasks, default ${DEFAULT-VALUE}") Path tasks;
    @Option(names = "--cache", defaultValue = "eval/work/live-cache", description = "API and Crossref answers, default ${DEFAULT-VALUE}") Path cache;
    @Option(names = "--min-score", defaultValue = "0.1", description = "name pre-tags scoring below this are left out, default ${DEFAULT-VALUE}") double minScore;

    @Override
    public Integer call() throws Exception {
      HttpClient http = PensoftFetcher.defaultClient();
      var client = new org.catalogueoflife.garrulus.eval.corpus.GarrulusClient(http, api,
          org.catalogueoflife.garrulus.eval.corpus.GarrulusClient.DEFAULT_CROSSREF, cache, 100);
      java.util.Set<String> dois = new java.util.HashSet<>();
      for (Path m : exclude) {
        if (!Files.exists(m)) continue;
        if (Files.readString(m).startsWith("docId\tstratum")) CuratedManifest.read(m).rows().forEach(r -> dois.add(r.doi()));
        else CorpusManifest.read(m).rows().forEach(r -> dois.add(r.doi()));
      }
      org.catalogueoflife.garrulus.eval.curated.LiveSelector selector = new org.catalogueoflife.garrulus.eval.curated.LiveSelector(client, api, dois);
      List<CuratedSelector.Pick> testPicks = new ArrayList<>();
      Map<String, List<CuratedSelector.Pick>> pools = new LinkedHashMap<>();
      Map<String, Integer> devWanted = new LinkedHashMap<>();
      for (String spec : languages.split(",")) {
        String[] c = spec.strip().split(":");
        if (c.length != 3) throw new IllegalArgumentException("--languages needs language:test:dev, got " + spec);
        int nTest = Integer.parseInt(c[1]);
        int nDev = Integer.parseInt(c[2]);
        List<CuratedSelector.Pick> sample = selector.sample(c[0], nTest + pool * nDev, seed);
        System.err.println(c[0] + ": " + sample.size() + " works sampled");
        int t = Math.min(nTest, sample.size());
        for (CuratedSelector.Pick p : sample.subList(0, t)) testPicks.add(withSplit(p, "test"));
        pools.put(c[0], sample.subList(t, sample.size()));
        devWanted.put(c[0], nDev);
      }
      var dict = PipelineFactory.readDictionary(FinderFactory.dictionaryFile(dictionary, System::getenv));
      var gn = PipelineFactory.gnfinder(System.getenv("GNFINDER_URL"));
      List<NameFinder> pipelines = new ArrayList<>();
      for (Path j : judges) pipelines.add(PipelineFactory.create(dict, gn, PipelineFactory.config(Files.readString(j))));
      List<NameFinder> pretaggers = new ArrayList<>(List.of(new ItalicsFinder(), FinderFactory.create("gnfinder")));
      pretaggers.addAll(pipelines);
      var withRejected = new org.catalogueoflife.garrulus.finder.api.FinderOptions(true, null);

      Map<String, Integer> uncertainty = new LinkedHashMap<>();
      Map<String, org.catalogueoflife.garrulus.finder.api.FinderResult> first = new LinkedHashMap<>();
      List<CuratedSelector.Pick> all = new ArrayList<>(testPicks);
      pools.values().forEach(all::addAll);
      int done = 0;
      for (CuratedSelector.Pick p : all) {
        List<org.catalogueoflife.garrulus.finder.api.FinderResult> rs = new ArrayList<>();
        for (NameFinder f : pipelines) rs.add(f.find(p.document(), withRejected));
        uncertainty.put(p.docId(), org.catalogueoflife.garrulus.eval.curated.LiveSelector.uncertainty(rs, 0.15, 0.85));
        first.put(p.docId(), rs.get(0));
        if (++done % 50 == 0) System.err.println(done + "/" + all.size() + " judged");
      }
      List<CuratedSelector.Pick> selected = new ArrayList<>(testPicks);
      for (var e : pools.entrySet()) {
        for (CuratedSelector.Pick p : org.catalogueoflife.garrulus.eval.curated.LiveSelector.mostUncertain(e.getValue(), uncertainty,
            devWanted.get(e.getKey()))) {
          selected.add(withSplit(p, "dev"));
        }
      }
      selected.sort(java.util.Comparator.comparing(CuratedSelector.Pick::split).thenComparing(CuratedSelector.Pick::language)
          .thenComparing(CuratedSelector.Pick::docId));

      Map<String, List<PreTagger.PreTag>> pretags = new LinkedHashMap<>();
      Map<String, List<PreTagger.ActTag>> acts = new LinkedHashMap<>();
      Map<String, PreTagger.Extras> extras = new LinkedHashMap<>();
      int regions = 0;
      for (CuratedSelector.Pick p : selected) {
        PreTagger.PreTags tags = PreTagger.pretagAll(p.document(), pretaggers);
        List<PreTagger.PreTag> names = tags.names().stream().filter(x -> x.score() >= minScore).toList();
        pretags.put(p.docId(), names);
        acts.put(p.docId(), tags.acts());
        var work = client.work(org.catalogueoflife.garrulus.eval.corpus.LiveDocuments.workId(p.docId()));
        extras.put(p.docId(), PreTagger.extras(p.document(), first.get(p.docId()),
            org.catalogueoflife.garrulus.eval.curated.LiveSelector.mainSubjects(work)));
        regions += names.size();
      }
      Files.createDirectories(out);
      CuratedManifest.of(selected).write(out.resolve("manifest.tsv"));
      writePicks(picks, selected);
      LabelStudioExporter.write(selected, pretags, acts, extras, tasks);

      Map<String, Long> counts = new java.util.TreeMap<>();
      for (CuratedSelector.Pick p : selected) {
        counts.merge(p.split() + " " + p.language(), 1L, Long::sum);
        counts.merge("licence " + p.license() + (p.textRetained() ? " (text stored)" : " (text re-fetched)"), 1L, Long::sum);
        counts.merge("styled (JATS) abstract " + p.document().blocks().stream().anyMatch(b -> !b.styles().isEmpty()), 1L, Long::sum);
      }
      counts.forEach((k, v) -> System.out.println("  " + k + ": " + v));
      System.out.printf(Locale.ROOT, "%d documents (%d test, %d dev), %d name pre-tags, %d authorships, %d contexts, %d with main subjects%n",
          selected.size(), testPicks.size(), selected.size() - testPicks.size(), regions,
          extras.values().stream().mapToInt(x -> x.authorships().size()).sum(), extras.values().stream().mapToInt(x -> x.contexts().size()).sum(),
          extras.values().stream().filter(x -> !x.mainSubjects().isEmpty()).count());
      System.out.printf(Locale.ROOT, "uncertainty: test mean %.1f, dev mean %.1f%n",
          selected.stream().filter(p -> p.split().equals("test")).mapToInt(p -> uncertainty.get(p.docId())).average().orElse(0),
          selected.stream().filter(p -> p.split().equals("dev")).mapToInt(p -> uncertainty.get(p.docId())).average().orElse(0));
      System.out.println("Wrote " + out.resolve("manifest.tsv") + ", " + picks + " and " + tasks);
      return 0;
    }

    private static CuratedSelector.Pick withSplit(CuratedSelector.Pick p, String split) {
      return new CuratedSelector.Pick(p.docId(), p.stratum(), split, p.language(), p.license(), p.textRetained(), p.doi(), p.source(),
          p.textSha256(), p.document());
    }
  }

  @Command(name = "falsehits-select", mixinStandardHelpOptions = true,
      description = "Builds the falsehits corpus from works.tsv: the works of a running Garrulus as excerpts (title, abstract, the first blocks "
          + "that hold the word, the first references; a closed licence gives the abstract as Crossref has it), the manifest, the picks and the Label Studio tasks with two predictions: draft "
          + "(what the finder accepts minus the wrong word, production's main subjects minus it) and pretag. data.reviewNotes says "
          + "whether the word is expected wrong or right.")
  public static class FalseHitsSelect implements Callable<Integer> {
    @Option(names = "--works", defaultValue = "eval/corpus/falsehits/works.tsv", description = "default ${DEFAULT-VALUE}") Path works;
    @Option(names = "--api", defaultValue = org.catalogueoflife.garrulus.eval.corpus.GarrulusClient.DEFAULT_API, description = "Garrulus, default ${DEFAULT-VALUE}") String api;
    @Option(names = "--max-blocks", defaultValue = "12", description = "blocks besides title, abstract and references kept per document: the first ones that hold the word, default ${DEFAULT-VALUE}") int maxBlocks;
    @Option(names = "--max-references", defaultValue = "30", description = "reference blocks kept per document, default ${DEFAULT-VALUE}") int maxReferences;
    @Option(names = "--dictionary", description = "COL dictionary file, default $FINDER_DICTIONARY") Path dictionary;
    @Option(names = "--out", defaultValue = "eval/corpus/falsehits", description = "corpus directory for manifest.tsv, default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--picks", defaultValue = "eval/work/falsehits-picks.jsonl.gz", description = "default ${DEFAULT-VALUE}") Path picks;
    @Option(names = "--tasks", defaultValue = "eval/work/falsehits-tasks.json", description = "Label Studio tasks, default ${DEFAULT-VALUE}") Path tasks;
    @Option(names = "--cache", defaultValue = "eval/work/live-cache", description = "API answers, default ${DEFAULT-VALUE}") Path cache;
    @Option(names = "--min-score", defaultValue = "0.1", description = "name pre-tags scoring below this are left out, default ${DEFAULT-VALUE}") double minScore;

    @Override
    public Integer call() throws Exception {
      List<FalseHitsSelector.Row> rows = FalseHitsSelector.read(works);
      var client = new org.catalogueoflife.garrulus.eval.corpus.GarrulusClient(PensoftFetcher.defaultClient(), api,
          org.catalogueoflife.garrulus.eval.corpus.GarrulusClient.DEFAULT_CROSSREF, cache, 100);
      var dict = PipelineFactory.readDictionary(FinderFactory.dictionaryFile(dictionary, System::getenv));
      NameFinder pipeline = PipelineFactory.create(dict, PipelineFactory.gnfinder(System.getenv(FinderFactory.GNFINDER_ENV)),
          FinderFactory.baseConfig(System::getenv));
      List<NameFinder> pretaggers = List.of(new ItalicsFinder(), FinderFactory.create("gnfinder"), pipeline);
      var withRejected = new org.catalogueoflife.garrulus.finder.api.FinderOptions(true, null);

      List<CuratedSelector.Pick> selected = new ArrayList<>();
      Map<String, LabelStudioExporter.Draft> drafts = new LinkedHashMap<>();
      Map<String, String> notes = new LinkedHashMap<>();
      Map<String, List<PreTagger.PreTag>> pretags = new LinkedHashMap<>();
      Map<String, List<PreTagger.ActTag>> acts = new LinkedHashMap<>();
      Map<String, PreTagger.Extras> extras = new LinkedHashMap<>();
      Map<String, Integer> blocks = new LinkedHashMap<>();
      int jatsUsed = 0;
      for (var row : rows) {
        var work = client.work(row.workId());
        if (work == null) throw new IllegalArgumentException("No work " + row.workId() + " at " + api);
        String jats = FalseHitsSelector.usesText(work) ? null
            : client.jats(work.path("doi").asString(null));
        if (jats != null) jatsUsed++;
        CuratedSelector.Pick p = FalseHitsSelector.pick(work, jats, row, api, maxBlocks, maxReferences);
        if (p == null) throw new IllegalArgumentException("Work " + row.workId() + " has no title and abstract or text to read");
        selected.add(p);
        var result = pipeline.find(p.document(), withRejected);
        var production = org.catalogueoflife.garrulus.eval.curated.LiveSelector.mainSubjects(work);
        drafts.put(p.docId(), FalseHitsSelector.draftTags(p.document(), result, row, production));
        notes.put(p.docId(), FalseHitsSelector.reviewNote(row));
        PreTagger.PreTags tags = PreTagger.pretagAll(p.document(), pretaggers);
        pretags.put(p.docId(), tags.names().stream().filter(x -> x.score() >= minScore).toList());
        acts.put(p.docId(), tags.acts());
        extras.put(p.docId(), PreTagger.extras(p.document(), result, production));
        blocks.put(p.docId(), p.document().blocks().size());
      }
      selected.sort(java.util.Comparator.comparing(CuratedSelector.Pick::split).thenComparing(CuratedSelector.Pick::stratum)
          .thenComparing(CuratedSelector.Pick::docId));
      Files.createDirectories(out);
      CuratedManifest.of(selected).write(out.resolve("manifest.tsv"));
      writePicks(picks, selected);
      LabelStudioExporter.write(selected, drafts, notes, pretags, acts, extras, tasks);

      Map<String, Long> counts = new java.util.TreeMap<>();
      for (CuratedSelector.Pick p : selected) {
        counts.merge(p.stratum() + " / " + p.split(), 1L, Long::sum);
        counts.merge("licence " + p.license() + (p.textRetained() ? " (text stored)" : " (text re-fetched)"), 1L, Long::sum);
      }
      counts.forEach((k, v) -> System.out.println("  " + k + ": " + v));
      for (CuratedSelector.Pick p : selected) {
        System.out.printf(Locale.ROOT, "  %-18s %-14s %-5s %-4s %3d blocks, draft %2d names, pretag %2d names%n", p.docId(), p.stratum(),
            p.split(), p.license(), blocks.get(p.docId()), drafts.get(p.docId()).names().size(), pretags.get(p.docId()).size());
      }
      System.out.printf(Locale.ROOT, "%d documents, %d blocks, %d abstracts from Crossref's JATS%n", selected.size(),
          blocks.values().stream().mapToInt(Integer::intValue).sum(), jatsUsed);
      System.out.println("Wrote " + out.resolve("manifest.tsv") + ", " + picks + " and " + tasks);
      return 0;
    }
  }

  @Command(name = "curated-add-acts", mixinStandardHelpOptions = true,
      description = "Adds the ACTS stratum to the curated set: act-rich excerpts of open-licensed PDFs (via GROBID) and one abstract with acts per journal. Appends to manifest.tsv and the picks file and writes the new picks on their own for ls-export")
  public static class CuratedAddActs implements Callable<Integer> {
    @Option(names = "--pdf", description = "path|docId|doi|licence|language|source of an open-licensed PDF; repeat") List<String> pdfs = new ArrayList<>();
    @Option(names = "--journal", description = "OpenAlex source id, optionally with a language (S189988577:es); repeat") List<String> journals = new ArrayList<>();
    @Option(names = "--seed", defaultValue = "42", description = "seed, default ${DEFAULT-VALUE}") long seed;
    @Option(names = "--dev-each", defaultValue = "2", description = "PDF excerpts and abstracts that go to dev, each, default ${DEFAULT-VALUE}") int devEach;
    @Option(names = "--out", defaultValue = "eval/corpus/curated", description = "corpus directory with manifest.tsv, default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--picks", defaultValue = "eval/work/curated-picks.jsonl.gz", description = "picks file to append to, default ${DEFAULT-VALUE}") Path picks;
    @Option(names = "--new-picks", defaultValue = "eval/work/curated-picks-acts.jsonl.gz", description = "the new picks alone, default ${DEFAULT-VALUE}") Path newPicks;
    @Option(names = "--tei-cache", defaultValue = "eval/work/acts-tei", description = "GROBID TEI per document, reused on reruns, default ${DEFAULT-VALUE}") Path teiCache;
    @Option(names = "--dictionary", description = "COL dictionary for TEI de-hyphenation, default $FINDER_DICTIONARY (optional)") Path dictionary;

    @Override
    public Integer call() throws Exception {
      Path manifestFile = out.resolve("manifest.tsv");
      CuratedManifest manifest = CuratedManifest.read(manifestFile);
      java.util.Set<String> known = new java.util.HashSet<>();
      manifest.rows().forEach(r -> known.add(r.docId()));

      Path dictFile = dictionary != null ? dictionary : (System.getenv("FINDER_DICTIONARY") == null ? null : Path.of(System.getenv("FINDER_DICTIONARY")));
      Predicate<String> isKnownWord = dictFile == null ? w -> false : PipelineFactory.readDictionary(dictFile)::isKnownWord;
      List<CuratedSelector.Pick> pdfPicks = new ArrayList<>();
      Files.createDirectories(teiCache);
      for (String spec : pdfs) {
        String[] c = spec.split("\\|", -1);
        if (c.length != 6) throw new IllegalArgumentException("--pdf needs path|docId|doi|licence|language|source: " + spec);
        Path tei = teiCache.resolve(c[1].replaceAll("[^A-Za-z0-9._-]+", "_") + ".tei.xml");
        if (!Files.exists(tei)) {
          System.err.println("GROBID: " + c[1]);
          Files.writeString(tei, grobid().processFulltext(Files.readAllBytes(Path.of(c[0]))));
        }
        Document full = new TeiConverter().convert(Files.newInputStream(tei), c[1], isKnownWord);
        pdfPicks.add(ActsSelector.pdfPick(full, c[1], c[2], c[3], c[4], c[5]));
      }
      HttpClient http = PensoftFetcher.defaultClient();
      OpenAlexClient oa = new OpenAlexClient(http, System.getenv("OPENALEX_API_KEY"));
      List<CuratedSelector.Pick> abstractPicks = new ArrayList<>();
      for (String j : journals) {
        String[] c = j.split(":", 2);
        CuratedSelector.Pick p = ActsSelector.abstractPick(oa, c[0], c.length > 1 ? c[1] : null, seed);
        if (p == null) System.err.println("No abstract with an act marker in " + j);
        else abstractPicks.add(p);
      }
      List<CuratedSelector.Pick> added = ActsSelector.split(pdfPicks, abstractPicks, devEach);
      for (CuratedSelector.Pick p : added) {
        if (!known.add(p.docId())) throw new IllegalStateException(p.docId() + " is already in " + manifestFile);
      }
      List<CuratedManifest.Row> rows = new ArrayList<>(manifest.rows());
      rows.addAll(CuratedManifest.of(added).rows());
      new CuratedManifest(rows).write(manifestFile);
      List<CuratedSelector.Pick> all = new ArrayList<>(readPicks(picks));
      all.addAll(added);
      writePicks(picks, all);
      writePicks(newPicks, added);
      for (CuratedSelector.Pick p : added) {
        System.out.printf(Locale.ROOT, "  %-45s %-4s %-3s %-14s %6d cp, %3d act markers%n", p.docId(), p.split(), p.language(),
            p.license(), p.document().blocks().stream().mapToInt(b -> CodePoints.length(b.text())).sum(), ActsSelector.markers(p.document()));
      }
      System.out.println(added.size() + " ACTS documents added to " + manifestFile + ", " + picks + " and " + newPicks);
      return 0;
    }
  }

  static List<CuratedSelector.Pick> readPicks(Path picks) throws IOException {
    List<CuratedSelector.Pick> out = new ArrayList<>();
    try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
        new java.util.zip.GZIPInputStream(Files.newInputStream(picks)), java.nio.charset.StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        if (!line.isBlank()) out.add(FinderJson.mapper().readValue(line, CuratedSelector.Pick.class));
      }
    }
    return out;
  }

  @Command(name = "ls-export", mixinStandardHelpOptions = true,
      description = "Pre-tags the picks of curated-select with name finders (their union, rejected pipeline candidates included) and writes the Label Studio tasks file")
  public static class LsExport implements Callable<Integer> {
    @Option(names = "--picks", defaultValue = "eval/work/curated-picks.jsonl.gz", description = "default ${DEFAULT-VALUE}") Path picks;
    @Option(names = "--finders", split = ",", defaultValue = "italics,gnfinder,pipeline", description = "pre-tagging finders, default ${DEFAULT-VALUE}") List<String> finders;
    @Option(names = "--dictionary", description = "COL dictionary file for the pipeline finder, default $FINDER_DICTIONARY") Path dictionary;
    @Option(names = "--out", defaultValue = "eval/work/curated-tasks.json", description = "default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--min-score", defaultValue = "0.1", description = "name pre-tags scoring below this are left out (rejected common words such as \"The\"), default ${DEFAULT-VALUE}") double minScore;

    @Override
    public Integer call() throws Exception {
      List<CuratedSelector.Pick> selected = readPicks(picks);
      List<NameFinder> fs = finders.stream().map(f -> FinderFactory.create(f, dictionary)).toList();
      Map<String, List<PreTagger.PreTag>> pretags = new LinkedHashMap<>();
      Map<String, List<PreTagger.ActTag>> acts = new LinkedHashMap<>();
      int total = 0;
      int low = 0;
      int actCount = 0;
      for (CuratedSelector.Pick p : selected) {
        PreTagger.PreTags all = PreTagger.pretagAll(p.document(), fs);
        List<PreTagger.PreTag> ms = all.names().stream().filter(t -> t.score() >= minScore).toList();
        pretags.put(p.docId(), ms);
        acts.put(p.docId(), all.acts());
        actCount += all.acts().size();
        total += ms.size();
        low += (int) ms.stream().filter(t -> t.score() < 0.5).count();
        if (pretags.size() % 25 == 0) System.err.println(pretags.size() + "/" + selected.size() + " pre-tagged");
      }
      LabelStudioExporter.write(selected, pretags, acts, out);
      System.out.println(selected.size() + " tasks, " + total + " pre-tag regions (" + String.join(" + ", finders)
          + ", rejected pipeline candidates scoring at least " + minScore + " included); " + low + " with a score below 0.5; "
          + actCount + " acts");
      Map<String, Integer> byStratum = new java.util.TreeMap<>();
      for (CuratedSelector.Pick p : selected) byStratum.merge(p.stratum(), pretags.get(p.docId()).size(), Integer::sum);
      byStratum.forEach((k, v) -> System.out.println("  " + k + ": " + v + " regions"));
      System.out.println("Wrote " + out);
      return 0;
    }
  }

  @Command(name = "ls-import", mixinStandardHelpOptions = true,
      description = "Reads a Label Studio JSON export and prints the gold documents, optionally writing them to a gold.jsonl.gz")
  public static class LsImport implements Callable<Integer> {
    @Option(names = "--export", required = true, description = "the Label Studio JSON export") Path export;
    @Option(names = "--out", description = "gold.jsonl.gz to write, e.g. eval/corpus/curated/gold.jsonl.gz") Path out;
    @Option(names = "--manifest", defaultValue = "eval/corpus/curated/manifest.tsv", description = "curated manifest whose text hashes the documents must match, default ${DEFAULT-VALUE}") Path manifest;

    @Option(names = "--strict", description = "infer nothing: a missing act_type, act_of link or context ranks fails") boolean strict;
    @Option(names = "--dictionary", description = "COL dictionary for context ranks, default $FINDER_DICTIONARY if set") Path dictionary;
    @Option(names = "--inferred", defaultValue = "eval/work/ls-import-inferred.tsv", description = "where the inferred values are listed, default ${DEFAULT-VALUE}") Path inferredOut;

    @Override
    public Integer call() throws Exception {
      LabelStudioImporter.Options opts = LabelStudioImporter.Options.STRICT;
      if (!strict) {
        Path dict = dictionary;
        if (dict == null && System.getenv("FINDER_DICTIONARY") != null && !System.getenv("FINDER_DICTIONARY").isBlank()) {
          dict = Path.of(System.getenv("FINDER_DICTIONARY"));
        }
        opts = LabelStudioImporter.Options.inferring(dict == null ? null : ColDictionaryIO.read(dict));
        if (dict == null) System.out.println("No dictionary: context ranks fall back to suffix rules only");
      }
      List<GoldDocument> docs = LabelStudioImporter.read(export, opts);
      if (!strict) {
        List<LabelStudioImporter.Inferred> inf = opts.inferred();
        StringBuilder sb = new StringBuilder("docId\tregionId\tkind\tregionText\tinferred\tgap\n");
        for (var i : inf) {
          sb.append(String.join("\t", i.docId(), i.regionId(), i.kind(), tsv(i.regionText()), tsv(i.value()), tsv(i.gap()))).append('\n');
        }
        if (inferredOut.getParent() != null) java.nio.file.Files.createDirectories(inferredOut.getParent());
        java.nio.file.Files.writeString(inferredOut, sb.toString());
        for (String kind : List.of("act_type", "act_of", "ranks")) {
          System.out.println("Inferred " + kind + ": " + inf.stream().filter(i -> i.kind().equals(kind)).count());
        }
        System.out.println("Inferred values listed in " + inferredOut);
      }
      CuratedManifest.read(manifest).check(docs);
      int names = 0, acts = 0, contexts = 0, subjects = 0;
      for (GoldDocument d : docs) {
        names += d.names().size();
        acts += d.acts().size();
        contexts += d.contexts().stream().mapToInt(c -> c.ranks().size()).sum();
        subjects += d.mainSubjectNames().size();
      }
      System.out.println(docs.size() + " gold documents: " + names + " names, " + acts + " acts, " + contexts
          + " context ranks, " + subjects + " main subject names");
      for (GoldDocument d : docs) {
        System.out.println("  " + d.docId() + " [" + d.split() + "]: " + d.names().size() + " names, " + d.acts().size() + " acts");
      }
      if (out != null) {
        CorpusStore.write(out, docs);
        System.out.println("Wrote " + out);
      }
      return 0;
    }

    private static String tsv(String s) {
      return s == null ? "" : s.replaceAll("[\\t\\r\\n]+", " ");
    }
  }

  @Command(name = "gold-fix", mixinStandardHelpOptions = true,
      description = "Applies a corpus's list of hand fixes (gold-fixes.tsv next to it) to its gold and writes the gold back; "
          + "run it again after every ls-import of that corpus")
  public static class GoldFix implements Callable<Integer> {
    @Option(names = "--corpus", defaultValue = "eval/corpus/curated", description = "corpus directory, default ${DEFAULT-VALUE}") Path corpus;
    @Option(names = "--fixes", description = "the fix list, default <corpus>/gold-fixes.tsv") Path fixes;
    @Option(names = "--annotated", description = "the Label Studio export the gold was imported from: a document whose source "
        + "text changed since (OpenAlex rebuilt the abstract) is rebased from its task text onto the new text") Path annotated;
    @Option(names = "--dry-run", description = "check and count, write nothing") boolean dryRun;

    @Override
    public Integer call() throws Exception {
      Path gold = corpus.resolve("gold.jsonl.gz");
      Path list = fixes != null ? fixes : corpus.resolve("gold-fixes.tsv");
      List<GoldDocument> stored = CorpusStore.readStored(gold);
      Map<String, String> flats = new HashMap<>();
      if (annotated != null) {
        for (var task : FinderJson.mapper().readTree(annotated.toFile())) {
          flats.put(task.path("data").path("docId").asString(), task.path("data").path("text").asString());
        }
      }
      // a document whose source text changed and that cannot be rebased is written back as stored; a fix for it fails
      List<GoldDocument> docs = org.catalogueoflife.garrulus.eval.corpus.GoldRebase.withTexts(stored, refetcher(), flats,
          m -> System.out.println("  " + m));
      List<org.catalogueoflife.garrulus.eval.corpus.GoldFixes.Fix> fx;
      try (var r = java.nio.file.Files.newBufferedReader(list)) {
        fx = org.catalogueoflife.garrulus.eval.corpus.GoldFixes.read(r);
      }
      var result = org.catalogueoflife.garrulus.eval.corpus.GoldFixes.apply(docs, fx);
      result.applied().forEach(a -> System.out.println("  applied " + a));
      result.skipped().forEach(s -> System.out.println("  in effect already " + s));
      int before = docs.stream().mapToInt(d -> d.names().size()).sum();
      int after = result.docs().stream().mapToInt(d -> d.names().size()).sum();
      System.out.printf("%d fixes: %d applied, %d in effect already; names %d -> %d%n", fx.size(), result.applied().size(),
          result.skipped().size(), before, after);
      if (dryRun) return 0;
      Map<String, GoldDocument> fixed = new HashMap<>();
      for (GoldDocument d : result.docs()) fixed.put(d.docId(), d);
      List<GoldDocument> out = stored.stream().map(s -> {
        GoldDocument f = fixed.get(s.docId());
        return f == null ? s : s.textRetained() ? f : f.withoutText();
      }).toList();
      CorpusStore.write(gold, out);
      System.out.println("Wrote " + gold);
      return 0;
    }
  }

  @Command(name = "ls-provisional", mixinStandardHelpOptions = true,
      description = "Makes a provisional gold for wiring tests from an export with unresolved acts: removes those Act regions and the Authorship regions that follow no Name, then imports with inference")
  public static class LsProvisional implements Callable<Integer> {
    @Option(names = "--export", required = true, description = "the Label Studio JSON export") Path export;
    @Option(names = "--out-export", defaultValue = "eval/work/ls-export-provisional.json", description = "the cleaned copy of the export, default ${DEFAULT-VALUE}") Path outExport;
    @Option(names = "--dictionary", description = "COL dictionary for context ranks, default $FINDER_DICTIONARY if set") Path dictionary;
    @Option(names = "--out", defaultValue = "eval/work/curated-provisional/gold.jsonl.gz", description = "gold.jsonl.gz to write; the manifest is copied next to it, default ${DEFAULT-VALUE}") Path out;
    @Option(names = "--manifest", defaultValue = "eval/corpus/curated/manifest.tsv", description = "curated manifest, default ${DEFAULT-VALUE}") Path manifest;

    @Override
    public Integer call() throws Exception {
      Path dict = dictionary;
      if (dict == null && System.getenv("FINDER_DICTIONARY") != null && !System.getenv("FINDER_DICTIONARY").isBlank()) {
        dict = Path.of(System.getenv("FINDER_DICTIONARY"));
      }
      var res = ProvisionalGold.run(export, outExport,
          dict == null ? null : ColDictionaryIO.read(dict), manifest, out);
      var byLabel = res.removed().stream().collect(Collectors.groupingBy(r -> r.label(), TreeMap::new, Collectors.counting()));
      System.out.println("Removed " + res.removed().size() + " regions " + byLabel);
      for (var r : res.removed()) {
        System.out.println("  " + r.docId() + " " + r.label() + " " + r.regionId() + " '" + r.regionText().replace('\n', ' ') + "': " + r.reason());
      }
      int names = 0, acts = 0;
      for (GoldDocument d : res.documents()) {
        names += d.names().size();
        acts += d.acts().size();
      }
      System.out.println("PROVISIONAL gold (not for results): " + res.documents().size() + " documents, " + names + " names, " + acts + " acts");
      System.out.println("Wrote " + outExport + " and " + out);
      return 0;
    }
  }
}
