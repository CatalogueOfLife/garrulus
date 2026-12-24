package org.catalogueoflife.garrulus.finder.service;

import org.catalogueoflife.garrulus.finder.api.*;
import org.catalogueoflife.garrulus.finder.doc.JatsConverter;
import org.catalogueoflife.garrulus.finder.doc.JatsOptions;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineConfig;
import org.catalogueoflife.garrulus.finder.pipeline.PipelineNameFinder;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayInputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;

/**
 * The endpoints of {@code finder-api.yaml}, plus {@code /v1/find/text}, {@code /v1/find/jats} and {@code /v1/openapi.yaml}.
 *
 * <p>A plain text and the blocks of a JATS article may not be longer than the pipeline's {@code maxChunkCodePoints} (413):
 * the text of one block goes to gnfinder in one call. {@code /v1/find} takes blocks of any length, as the pipeline does in
 * process, so a caller gets the same answer from both.
 *
 * <p>A document whose blocks are not
 * well-formed (duplicate or missing ids, missing type or text, style spans outside their block or ending before they
 * start) is a 400, never a 500 from deep inside the finder.
 */
@RestController
@RequestMapping("/v1")
public class FindController {
  private final NameFinder finder;
  private final int maxBlockCodePoints;
  /** The calls that may run at once, null = any number. */
  private final @Nullable Semaphore places;

  public FindController(NameFinder finder, @Value("${finder.max-calls:0}") int maxCalls) {
    this.finder = finder;
    this.places = maxCalls > 0 ? new Semaphore(maxCalls) : null;
    NameFinder first = finder instanceof DictionaryFolderFinder d ? d.current() : finder;
    this.maxBlockCodePoints = first instanceof PipelineNameFinder p ? p.config().maxChunkCodePoints()
        : PipelineConfig.defaults().maxChunkCodePoints();
  }

  @GetMapping(value = "/info", produces = MediaType.APPLICATION_JSON_VALUE)
  public FinderInfo info() {
    return finder.info();
  }

  @PostMapping(value = "/find", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
  public FinderResult find(@RequestBody FindRequest request) {
    if (request == null || request.document() == null) throw new ApiErrors.BadRequest("The request needs a document", null);
    if (request.expect() != null) checkExpected(request.expect());
    validate(request.document());
    return run(request.document(), request.options() == null ? FinderOptions.defaults() : request.options());
  }

  /** Runs the finder; 429 when as many calls as allowed are running. */
  private FinderResult run(Document doc, FinderOptions options) {
    if (places == null) return finder.find(doc, options);
    if (!places.tryAcquire()) throw new ApiErrors.Busy();
    try {
      return finder.find(doc, options);
    } finally {
      places.release();
    }
  }

  /**
   * 409 when this is not the finder the caller expects. If only the dictionary differs and the folder of dictionaries has
   * the one asked for, that is loaded and the caller told to come back (503).
   */
  private void checkExpected(FinderInfo expect) {
    FinderInfo mine = finder.info();
    boolean same = !differs(expect.name(), mine.name()) && !differs(expect.version(), mine.version())
        && !differs(expect.configHash(), mine.configHash());
    if (same && !differs(expect.dictionaryKey(), mine.dictionaryKey())) return;
    if (same && finder instanceof DictionaryFolderFinder d && d.load(expect.dictionaryKey())) {
      throw new ApiErrors.Loading(expect.dictionaryKey());
    }
    throw new ApiErrors.Mismatch("This finder is " + mine + ", not the expected " + expect);
  }

  private static boolean differs(@Nullable String expected, @Nullable String mine) {
    return expected != null && !expected.equals(mine);
  }

  /** Plain text as one PARAGRAPH block {@code b1} of the document {@code text}. */
  @PostMapping(value = "/find/text", consumes = MediaType.TEXT_PLAIN_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
  public FinderResult findText(@RequestBody String text, @RequestParam(required = false) String language) {
    int length = CodePoints.length(text);
    if (length > maxBlockCodePoints) {
      throw new ApiErrors.TooLarge("The text has " + length + " code points; /v1/find/text takes at most " + maxBlockCodePoints
          + ". Split it into blocks (paragraphs) of at most that size and send them as one document to /v1/find.");
    }
    String lang = language == null || language.isBlank() ? null : language;
    Document doc = new Document("text", lang, List.of(new Block("b1", BlockType.PARAGRAPH, 0, text, List.of(), List.of())), Map.of());
    return run(doc, FinderOptions.defaults());
  }

  /** A JATS / TaxPub article. Taxon markup and italics are kept, they are strong evidence for the finder. */
  @PostMapping(value = "/find/jats", consumes = {MediaType.APPLICATION_XML_VALUE, MediaType.TEXT_XML_VALUE},
      produces = MediaType.APPLICATION_JSON_VALUE)
  public FinderResult findJats(@RequestBody byte[] xml) {
    Document doc;
    try {
      doc = new JatsConverter().convert(new ByteArrayInputStream(xml), "jats", JatsOptions.defaults()).document();
    } catch (IllegalArgumentException e) {
      throw new ApiErrors.BadRequest(e.getMessage(), e);
    }
    checkBlockSizes(doc);
    return run(doc, FinderOptions.defaults());
  }

  /** 400 for a document the finder cannot work on; offsets are code points of the block text. */
  private static void validate(Document doc) {
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < doc.blocks().size(); i++) {
      Block b = doc.blocks().get(i);
      if (b == null) throw bad("Block " + i + " is null");
      if (b.id() == null) throw bad("Block " + i + " has no id");
      if (!ids.add(b.id())) throw bad("Duplicate block id " + b.id() + "; block ids must be unique");
      if (b.type() == null) throw bad("Block " + b.id() + " has no type");
      if (b.text() == null) throw bad("Block " + b.id() + " has no text");
      int length = CodePoints.length(b.text());
      for (StyleSpan s : b.styles()) {
        if (s == null || s.style() == null) throw bad("Block " + b.id() + " has a style span without a style");
        if (s.start() > s.end()) {
          throw bad("Block " + b.id() + " has a style span whose start " + s.start() + " is after its end " + s.end());
        }
        if (s.start() < 0 || s.end() > length) {
          throw bad("Block " + b.id() + " has a style span [" + s.start() + ", " + s.end() + ") outside its text of " + length
              + " code points");
        }
      }
    }
  }

  private static ApiErrors.BadRequest bad(String message) {
    return new ApiErrors.BadRequest(message, null);
  }

  /** 413 for a block longer than one gnfinder chunk. */
  private void checkBlockSizes(Document doc) {
    for (Block b : doc.blocks()) {
      int length = CodePoints.length(b.text());
      if (length > maxBlockCodePoints) {
        throw new ApiErrors.TooLarge("Block " + b.id() + " of the converted article has " + length + " code points; a block may have at most "
            + maxBlockCodePoints + ". Split it into several blocks and send them via /v1/find.");
      }
    }
  }

  /** The contract, so that clients can fetch it. */
  @GetMapping(value = "/openapi.yaml", produces = "application/yaml")
  public ResponseEntity<Resource> openapi() {
    return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/yaml")).body(new ClassPathResource("finder-api.yaml"));
  }
}
