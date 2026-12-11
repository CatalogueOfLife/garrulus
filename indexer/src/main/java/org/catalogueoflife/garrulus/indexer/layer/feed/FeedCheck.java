package org.catalogueoflife.garrulus.indexer.layer.feed;

import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.catalogueoflife.garrulus.indexer.http.PoliteHttp;
import org.catalogueoflife.garrulus.store.ident.IdScheme;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.catalogueoflife.garrulus.store.ident.Issn;
import org.catalogueoflife.garrulus.store.ident.WorkIdentifierMapper;
import org.catalogueoflife.garrulus.store.source.JournalTitleKey;
import org.catalogueoflife.garrulus.store.source.Source;
import org.catalogueoflife.garrulus.store.work.TitleKey;
import org.catalogueoflife.garrulus.store.work.Work;
import org.catalogueoflife.garrulus.store.work.WorkMapper;
import org.jspecify.annotations.Nullable;

/**
 * Reads a feed and decides whether it belongs to a journal; shared by {@code VERIFY_ROUTE} and the site lookup and
 * feed discovery.
 *
 * <p><b>Belongs.</b> By the number of works the journal holds (counted up to {@value #WORKS_FOR_ITEM_RULE}):
 * <ul>
 *   <li>5 or more: the <em>item rule</em> decides, {@link Belongs#YES} or {@link Belongs#NO}. Of the first
 *       {@value #SAMPLE} items at least one (with fewer than {@value #SAMPLE} items at least a third) is a work of the
 *       journal, by DOI, by page URL within the journal, or by title key. When no item is a work and most dated
 *       items of the sample are newer than the journal's newest work (the feed shows issues Garrulus does not hold
 *       yet), the evidence rule may still say {@link Belongs#YES}; anything else stays {@link Belongs#NO}.</li>
 *   <li>1 to 4: the item rule, when it says yes; otherwise the evidence rule.</li>
 *   <li>none: the evidence rule.</li>
 * </ul>
 * The <em>evidence rule</em>: an item's ISSN equal to one of the journal's, or an item's journal name or the feed's
 * title with the journal's {@link JournalTitleKey} (an item name may also be a citation of it: the title, then a digit or one of {@code ; , : . (}), is
 * {@link Belongs#YES}; items that carry ISSNs or journal names without digits (a name with digits is a citation, such
 * as a {@code dc:source} "Other Journal; Vol. 3 No. 1", and says nothing), none of them the journal's, are
 * {@link Belongs#NO}; anything else is {@link Belongs#NO_EVIDENCE}.
 */
public class FeedCheck {

  /** The verdict for one journal. */
  public enum Belongs { YES, NO, NO_EVIDENCE }

  /**
   * What a feed is, summarised for the lookup.
   *
   * @param doiShare the share of all items with a DOI (0 for a feed without items)
   * @param abstractShare the share of all items with a usable abstract (a teaser or a title repeat is none)
   * @param newest the newest item date that parses to a day, null when none does
   * @param belongs per journal id
   * @param multiJournal at least two distinct journals (journal names by {@link JournalTitleKey}, or ISSN groups),
   *     each on two or more items: a publisher's feed
   */
  public record Result(URI url, Feed.Kind kind, int items, double doiShare, double abstractShare,
      @Nullable LocalDate newest, Map<Long, Belongs> belongs, boolean multiJournal) {}

  /** At most this many items of a feed are compared with the journal's works. */
  public static final int SAMPLE = 20;
  /** A journal with this many works or more is decided by the item rule alone. */
  public static final int WORKS_FOR_ITEM_RULE = 5;
  private static final int TITLES = 200;

  private final WorkMapper works;
  private final WorkIdentifierMapper identifiers;

  public FeedCheck(WorkMapper works, WorkIdentifierMapper identifiers) {
    this.works = works;
    this.identifiers = identifiers;
  }

  /**
   * Fetches and parses a feed through the crawling policy. {@code CrawlRefused}, {@code HttpProblem} and
   * {@code NotAFeedException} propagate.
   */
  public static Feed read(PoliteHttp http, URI url) {
    return read(http, url, u -> false, false);
  }

  /**
   * As {@link #read(PoliteHttp, URI)}; a hop {@code refused} names is not sent ({@code HostRefused}), and {@code once}
   * makes it a single exchange without retries ({@link FeedFetch#get(PoliteHttp, URI, Map, Predicate, boolean)}).
   */
  public static Feed read(PoliteHttp http, URI url, Predicate<URI> refused, boolean once) {
    return FeedParser.parse(FeedFetch.get(http, url, Map.of(), refused, once).body(), url);
  }

  /**
   * Whether a feed passes for a journal, the rule {@code VERIFY_ROUTE} and the site lookup share: {@code YES} passes,
   * {@code NO} fails, {@code NO_EVIDENCE} passes only for a journal without works (nothing to compare with yet).
   */
  public static boolean passes(Belongs belongs, boolean hasWorks) {
    return belongs == Belongs.YES || belongs == Belongs.NO_EVIDENCE && !hasWorks;
  }

  /** True when the journal holds any work. */
  public boolean hasWorks(long sourceId) {
    return works.countWorksUpTo(sourceId, 1) > 0;
  }

  public Belongs belongs(Feed feed, Source journal) {
    int n = works.countWorksUpTo(journal.id(), WORKS_FOR_ITEM_RULE);
    if (n >= WORKS_FOR_ITEM_RULE) {
      if (itemRule(feed, journal.id())) return Belongs.YES;
      return aheadOfWorks(feed, journal.id()) && evidence(feed, journal) == Belongs.YES ? Belongs.YES : Belongs.NO;
    }
    if (n > 0 && itemRule(feed, journal.id())) return Belongs.YES;
    return evidence(feed, journal);
  }

  public Result summarise(URI url, Feed feed, List<Source> journals) {
    List<FeedItem> items = feed.items();
    int dois = 0;
    int abstracts = 0;
    LocalDate newest = null;
    for (FeedItem item : items) {
      if (item.doi() != null) dois++;
      if (FeedAbstracts.toJats(item.abstractHtml(), item.title()) != null) abstracts++;
      LocalDate d = FeedItems.dateOf(item.date());
      if (d != null && (newest == null || d.isAfter(newest))) newest = d;
    }
    Map<Long, Belongs> belongs = new LinkedHashMap<>();
    for (Source j : journals) belongs.put(j.id(), belongs(feed, j));
    int total = items.size();
    return new Result(url, feed.kind(), total, total == 0 ? 0 : (double) dois / total,
        total == 0 ? 0 : (double) abstracts / total, newest, belongs, multiJournal(items));
  }

  // ---- the item rule ----

  private boolean itemRule(Feed feed, long sourceId) {
    List<FeedItem> items = feed.items();
    if (items.isEmpty()) return false;
    List<FeedItem> sample = items.subList(0, Math.min(SAMPLE, items.size()));
    Set<String> keys = new HashSet<>();
    for (String t : works.recentTitles(sourceId, TITLES)) {
      String k = TitleKey.of(t);
      if (k != null) keys.add(k);
    }
    int matches = 0;
    for (FeedItem item : sample) {
      if (isWork(item, sourceId, keys)) matches++;
    }
    int needed = sample.size() < SAMPLE ? (sample.size() + 2) / 3 : 1;
    return matches >= needed;
  }

  /**
   * True when more than half of the sample's dated items are newer than the journal's newest work: their absence from
   * the works says nothing then (a current issue Crossref and OpenAlex have not reached). Undated items do not count; a
   * sample without a dated item, or a journal without a dated work, is not ahead.
   */
  private boolean aheadOfWorks(Feed feed, long sourceId) {
    LocalDate newest = works.newestPublicationDate(sourceId);
    if (newest == null) return false;
    List<FeedItem> items = feed.items();
    int dated = 0;
    int newer = 0;
    for (FeedItem item : items.subList(0, Math.min(SAMPLE, items.size()))) {
      LocalDate d = FeedItems.dateOf(item.date());
      if (d == null) continue;
      dated++;
      if (d.isAfter(newest)) newer++;
    }
    return dated > 0 && newer * 2 > dated;
  }

  /** True when the item is a work of the journal: by DOI, by its page URL (within the journal), or by title key. */
  private boolean isWork(FeedItem item, long sourceId, Set<String> titleKeys) {
    List<Identifier> ids = new ArrayList<>();
    Identifier doi = IdScheme.id(IdScheme.DOI, item.doi());
    if (doi != null) ids.add(doi);
    Identifier page = item.link() == null ? null : IdScheme.id(IdScheme.URL, item.link().toString());
    if (page != null) ids.add(page);
    if (!ids.isEmpty() && !identifiers.findWorkIdsInSource(ids, sourceId).isEmpty()) return true;
    if (item.doi() != null) {
      Work w = works.findByDoi(item.doi());
      if (w != null && w.sourceId() != null && w.sourceId() == sourceId) return true;
    }
    String key = TitleKey.of(item.title());
    return key != null && titleKeys.contains(key);
  }

  // ---- the evidence rule ----

  private static Belongs evidence(Feed feed, Source journal) {
    Set<String> issns = new HashSet<>();
    for (String s : journal.issns() == null ? List.<String>of() : journal.issns()) {
      String n = Issn.normalise(s);
      if (n != null) issns.add(n);
    }
    String ownIssnL = Issn.normalise(journal.issnL());
    if (ownIssnL != null) issns.add(ownIssnL);
    String titleKey = JournalTitleKey.of(journal.title());
    if (titleKey != null && titleKey.equals(JournalTitleKey.of(feed.title()))) return Belongs.YES;
    boolean foreign = false;
    for (FeedItem item : feed.items()) {
      for (String s : item.issns()) {
        String n = Issn.normalise(s);
        if (n == null) continue;
        if (issns.contains(n)) return Belongs.YES;
        foreign = true;
      }
      String name = JournalTitleKey.of(item.journal());
      if (name != null) {
        // the journal's name, or a citation that starts with it ("Bulletin of Examples 14: e1234", dc:source)
        if (titleKey != null && (name.equals(titleKey) || citesJournal(item.journal(), titleKey))) return Belongs.YES;
        // another journal's name counts against the feed; a citation of an unknown journal (it has digits) says nothing
        if (!hasDigit(name)) foreign = true;
      }
    }
    return foreign ? Belongs.NO : Belongs.NO_EVIDENCE;
  }

  /** Longest name read for a citation; longer values are no citation of anything. */
  private static final int MAX_CITATION = 300;

  /**
   * True when the raw name starts with the journal's title (as {@link JournalTitleKey} folds case, accents and
   * punctuation) and what follows, after spaces, is a citation continuation: a digit or one of {@code ; , : . (}. So
   * "Bulletin of Examples 14: e1234" cites "Bulletin of Examples", while "Acta Zoologica Bulgarica" does not cite
   * "Acta Zoologica" (another journal).
   */
  public static boolean citesJournal(@Nullable String raw, String titleKey) {
    return citedTitleKeys(raw).contains(titleKey);
  }

  /**
   * The title keys a raw name may cite: the keys of its prefixes that are followed, after spaces, by a citation
   * continuation (a digit or one of {@code ; , : . (}), in order and without repeats. {@link #citesJournal} is
   * "the list contains the key"; computing it once per name lets a caller probe a map of title keys instead of
   * scanning every journal. Empty for null, an over-long name or one without a continuation.
   */
  public static List<String> citedTitleKeys(@Nullable String raw) {
    if (raw == null || raw.length() > MAX_CITATION) return List.of();
    String name = raw.strip();
    Set<String> keys = new LinkedHashSet<>();
    for (int i = 1; i < name.length(); i++) {
      if (!continuesCitation(name, i)) continue;
      String key = JournalTitleKey.of(name.substring(0, i));
      if (key != null) keys.add(key);
    }
    return List.copyOf(keys);
  }

  /** True when what follows position {@code i}, after spaces, is a citation continuation. */
  private static boolean continuesCitation(String name, int i) {
    int j = i;
    while (j < name.length() && Character.isWhitespace(name.charAt(j))) j++;
    return j < name.length() && (Character.isDigit(name.charAt(j)) || ";,:.(".indexOf(name.charAt(j)) >= 0);
  }

  /**
   * The journal title of a name that may be a citation: the stripped name cut at the first position where a volume
   * starts, that is a digit or {@code (} after spaces, or one of {@code ; , : .} followed by a digit or {@code (}
   * ("Some Journal 5612 (1): 1–20" gives "Some Journal"; "J. Nat. Hist. 5: 3" gives "J. Nat. Hist."; an
   * abbreviation's own full stop is no cut). A name without such a position, or an over-long one, is returned
   * stripped and whole.
   */
  public static String citedTitle(String raw) {
    String name = raw.strip();
    if (name.length() > MAX_CITATION) return name;
    for (int i = 1; i < name.length(); i++) {
      if (!continuesCitation(name, i)) continue;
      int j = i;
      while (j < name.length() && Character.isWhitespace(name.charAt(j))) j++;
      char c = name.charAt(j);
      boolean volume = Character.isDigit(c) || c == '(';
      if (!volume) {
        int k = j + 1;
        while (k < name.length() && Character.isWhitespace(name.charAt(k))) k++;
        volume = k < name.length() && (Character.isDigit(name.charAt(k)) || name.charAt(k) == '(');
      }
      if (volume) return name.substring(0, i).stripTrailing();
    }
    return name;
  }

  private static boolean hasDigit(String s) {
    return s.chars().anyMatch(Character::isDigit);
  }

  // ---- publisher feeds ----

  /**
   * Two or more journals each on two or more items. Journals are told apart by name key and by ISSN; the ISSNs of one
   * item (print and electronic) are one journal, and item ISSN sets that share an ISSN are merged.
   */
  public static boolean multiJournal(List<FeedItem> items) {
    Map<String, Integer> names = new HashMap<>();
    List<Set<String>> groups = new ArrayList<>();
    List<Integer> counts = new ArrayList<>();
    for (FeedItem item : items) {
      String name = JournalTitleKey.of(item.journal());
      if (name != null) names.merge(name, 1, Integer::sum);
      Set<String> issns = new TreeSet<>();
      for (String s : item.issns()) {
        String n = Issn.normalise(s);
        if (n != null) issns.add(n);
      }
      if (issns.isEmpty()) continue;
      Set<String> merged = new TreeSet<>(issns);
      int count = 1;
      for (int i = groups.size() - 1; i >= 0; i--) {
        if (!java.util.Collections.disjoint(groups.get(i), issns)) {
          merged.addAll(groups.remove(i));
          count += counts.remove(i);
        }
      }
      groups.add(merged);
      counts.add(count);
    }
    return names.values().stream().filter(c -> c >= 2).count() >= 2
        || counts.stream().filter(c -> c >= 2).count() >= 2;
  }
}
