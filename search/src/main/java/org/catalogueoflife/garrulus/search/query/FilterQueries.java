package org.catalogueoflife.garrulus.search.query;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.query_dsl.ChildScoreMode;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import java.util.ArrayList;
import java.util.List;
import org.catalogueoflife.garrulus.store.search.WorkFilter;
import org.jspecify.annotations.Nullable;

/**
 * A {@link WorkFilter} as an Elasticsearch query: the {@code where} fragment of {@code SearchMapper.xml}, one method per
 * {@code <if>} there, in its order. {@code SearchMapper.workMatches} stays the oracle ({@code WorkSearchAgreementIT}):
 * change both together.
 *
 * <p>The index holds listed works only (the fragment's first line). "Nested" is one {@code nested} query on
 * {@code names}, whose conditions all hold for the same name, like the SQL's {@code EXISTS} over {@code work_name}; the
 * nested names are the rows outside the references (references are the plain list {@code refNames}), so every nested
 * condition carries the SQL's {@code NOT wn.only_reference}. The index relies on two invariants of the indexer: a name
 * only in the references is never a main subject, and a work's {@code taxgroups} hold the groups of its main subjects
 * with their ancestors.
 */
final class FilterQueries {

  static final String NAMES = "names";

  private final JournalFacts facts;

  FilterQueries(JournalFacts facts) {
    this.facts = facts;
  }

  /** Every clause of the filter, AND-ed (match_all for none). */
  Query of(WorkFilter f) {
    List<Query> clauses = new ArrayList<>();
    for (Query q : new Query[] {code(f), taxgroup(f), taxgroupNone(f), subfield(f), level(f), oa(f), country(f),
        source(f), collection(f), yearFrom(f), yearTo(f), hasActs(f), hasActsOnTarget(f), hasNames(f), hasSpecies(f),
        actType(f), actTypeOnTarget(f), identifier(f), languages(f), q(f), taxon(f), name(f), mainOrParts(f)}) {
      if (q != null) clauses.add(q);
    }
    if (clauses.isEmpty()) return Query.of(x -> x.matchAll(m -> m));
    return and(clauses);
  }

  @Nullable Query code(WorkFilter f) {
    return f.code() == null ? null : term("codes", f.code());
  }

  /** With mentionedIn and no taxon or name, the group is tested on the name with the part ({@link #mainOrParts}). */
  @Nullable Query taxgroup(WorkFilter f) {
    if (f.taxgroup() == null || !(f.mentionedIn().isEmpty() || f.taxon() != null || f.name() != null)) return null;
    return term("taxgroups", f.taxgroup());
  }

  /** No main subject has a group: the work's {@code taxgroups} are empty. */
  @Nullable Query taxgroupNone(WorkFilter f) {
    return f.taxgroupNone() ? not(Query.of(x -> x.exists(e -> e.field("taxgroups")))) : null;
  }

  @Nullable Query subfield(WorkFilter f) {
    String v = f.subfield();
    return v == null ? null : sourceIn(facts.ids(r -> r.subfields().contains(v)));
  }

  /**
   * Exact levels, OR-ed; {@code ''} selects the works whose journal has no measured level above NONE, works without a
   * journal included (the SQL's LEFT JOIN).
   */
  @Nullable Query level(WorkFilter f) {
    if (f.level().isEmpty()) return null;
    List<Query> any = new ArrayList<>();
    List<String> named = f.level().stream().filter(l -> !l.isEmpty()).toList();
    if (!named.isEmpty()) {
      List<String> ids = new ArrayList<>();
      for (String l : named) ids.addAll(facts.levelIds(l));
      any.add(sourceIn(ids)); // a level no journal has: nothing
    }
    if (f.levelNone()) any.add(levelNone());
    return or(any);
  }

  /**
   * The works of level {@code ''}: of a journal measured NONE or not at all, or of no journal. Of its two forms, the
   * works of no measured journal or the works of an unmeasured one plus those without a journal, the one with the
   * shorter list of journals (a terms query costs per term). They agree but for a journal whose first work was listed
   * since the last refresh and that is not followed (it is in neither list for up to a minute: the first form counts its
   * works, the second does not).
   */
  Query levelNone() {
    JournalFacts.Levels l = facts.levels();
    if (l.unmeasured().size() < l.measured().size()) {
      return or(List.of(sourceIn(l.unmeasured()), not(Query.of(x -> x.exists(e -> e.field("source"))))));
    }
    return not(sourceIn(l.measured()));
  }

  @Nullable Query oa(WorkFilter f) {
    String v = f.oa();
    return v == null ? null : sourceIn(facts.ids(r -> v.equals(r.oaModel())));
  }

  @Nullable Query country(WorkFilter f) {
    String v = f.country();
    return v == null ? null : sourceIn(facts.ids(r -> v.equals(r.country())));
  }

  @Nullable Query source(WorkFilter f) {
    return f.source() == null ? null : term("source", f.source().toString());
  }

  /** The works of the journals in the collection (the facts' member lists); none for an unknown or empty one. */
  @Nullable Query collection(WorkFilter f) {
    String v = f.collection();
    return v == null ? null : sourceIn(facts.ids(r -> r.collections().contains(v)));
  }

  @Nullable Query yearFrom(WorkFilter f) {
    Integer v = f.yearFrom();
    return v == null ? null : Query.of(x -> x.range(r -> r.number(n -> n.field("year").gte(v.doubleValue()))));
  }

  @Nullable Query yearTo(WorkFilter f) {
    Integer v = f.yearTo();
    return v == null ? null : Query.of(x -> x.range(r -> r.number(n -> n.field("year").lte(v.doubleValue()))));
  }

  /** Without a taxon, name or group: an act of the work's own anywhere. */
  @Nullable Query hasActs(WorkFilter f) {
    return f.hasActs() == null || f.actTarget() ? null : term("hasActs", f.hasActs());
  }

  /** With a taxon, name or group: an act on a name of it ({@link #actsOnNames}); false negates it. */
  @Nullable Query hasActsOnTarget(WorkFilter f) {
    if (f.hasActs() == null || !f.actTarget()) return null;
    return f.hasActs() ? actsOnNames(f) : not(actsOnNames(f));
  }

  @Nullable Query hasNames(WorkFilter f) {
    return f.hasNames() == null ? null : term("hasNames", f.hasNames());
  }

  /** A species-level name in the title or abstract (outside the references); false negates it. */
  @Nullable Query hasSpecies(WorkFilter f) {
    if (f.hasSpecies() == null) return null;
    Query species = nested(and(List.of(
        or(List.of(term(NAMES + ".title", true), term(NAMES + ".abstract", true))),
        term(NAMES + ".species", true))));
    return f.hasSpecies() ? species : not(species);
  }

  /** Without a target: any mention with the act (references included). */
  @Nullable Query actType(WorkFilter f) {
    return f.actType() == null || f.actTarget() ? null : term("actTypes", f.actType());
  }

  @Nullable Query actTypeOnTarget(WorkFilter f) {
    return f.actType() == null || !f.actTarget() ? null : actsOnNames(f);
  }

  @Nullable Query identifier(WorkFilter f) {
    var id = f.identifier();
    return id == null ? null : term("identifiers", id.scheme() + ":" + id.value());
  }

  /** Decided languages, OR-ed; {@code ''} selects the undecided (no language). */
  @Nullable Query languages(WorkFilter f) {
    if (f.languages().isEmpty()) return null;
    List<Query> any = new ArrayList<>();
    if (!f.languageCodes().isEmpty()) any.add(terms("language", f.languageCodes()));
    if (f.languageNone()) any.add(not(Query.of(x -> x.exists(e -> e.field("language")))));
    return or(any);
  }

  @Nullable Query q(WorkFilter f) {
    return f.q() == null ? null : QueryText.parse(f.q());
  }

  /** A name under the taxon, outside the references, meeting the main-subject and part conditions. */
  @Nullable Query taxon(WorkFilter f) {
    if (f.taxon() == null) return null;
    return nested(and(nonNull(term(NAMES + ".path", f.taxon()), main(f), parts(f))));
  }

  /**
   * Without mentionedIn the name also counts in the references only (the SQL leaves {@code only_reference} out),
   * unless a main subject is asked for: a name only in the references never is one.
   */
  @Nullable Query name(WorkFilter f) {
    if (f.name() == null) return null;
    String id = f.name().toString();
    Query inText = nested(and(nonNull(term(NAMES + ".name", id), main(f), parts(f))));
    if (!f.mentionedIn().isEmpty() || f.mainSubjectOnly()) return inText;
    return or(List.of(inText, term("refNames", id)));
  }

  /**
   * Main subject or parts without a taxon or name: a name that is a main subject (when asked, or with parts and a
   * group), of the group (with parts and a group), in the parts.
   */
  @Nullable Query mainOrParts(WorkFilter f) {
    if (!(f.mainSubjectOnly() || !f.mentionedIn().isEmpty()) || f.taxon() != null || f.name() != null) return null;
    boolean groupOnName = !f.mentionedIn().isEmpty() && f.taxgroup() != null;
    List<Query> on = new ArrayList<>();
    if (f.mainSubjectOnly() || groupOnName) on.add(term(NAMES + ".main", true));
    if (groupOnName) on.add(terms(NAMES + ".group", f.taxgroupMembers()));
    Query p = parts(f);
    if (p != null) on.add(p);
    return nested(and(on));
  }

  /**
   * An act of the work's own ({@code hasActs}) on a name of the filter's target, outside the references: under the
   * taxon, the name itself, or (neither given) a main subject of the group; with the act type when given, a main
   * subject when asked, in the parts. The SQL's {@code actsOnNames}.
   */
  Query actsOnNames(WorkFilter f) {
    List<Query> on = new ArrayList<>();
    on.add(Query.of(x -> x.exists(e -> e.field(NAMES + ".acts"))));
    if (f.actType() != null) on.add(term(NAMES + ".acts", f.actType()));
    if (f.taxon() != null) on.add(term(NAMES + ".path", f.taxon()));
    if (f.name() != null) on.add(term(NAMES + ".name", f.name().toString()));
    if (f.taxon() == null && f.name() == null) {
      on.add(term(NAMES + ".main", true));
      on.add(terms(NAMES + ".group", f.taxgroupMembers()));
    }
    if (f.mainSubjectOnly()) on.add(term(NAMES + ".main", true));
    Query p = parts(f);
    if (p != null) on.add(p);
    return and(List.of(term("hasActs", true), nested(and(on))));
  }

  /** The request's parts, OR-ed on one name; null for anywhere. */
  @Nullable Query parts(WorkFilter f) {
    List<Query> any = new ArrayList<>();
    if (f.mentionedIn().contains("TITLE")) any.add(term(NAMES + ".title", true));
    if (f.mentionedIn().contains("ABSTRACT")) any.add(term(NAMES + ".abstract", true));
    if (f.mentionedIn().contains("BODY")) any.add(term(NAMES + ".body", true));
    return any.isEmpty() ? null : or(any);
  }

  private @Nullable Query main(WorkFilter f) {
    return f.mainSubjectOnly() ? term(NAMES + ".main", true) : null;
  }

  /** The works of these journals; none for an empty list. */
  Query sourceIn(List<String> ids) {
    return ids.isEmpty() ? Query.of(x -> x.matchNone(m -> m)) : terms("source", ids);
  }

  static Query term(String field, String value) {
    return Query.of(x -> x.term(t -> t.field(field).value(value)));
  }

  static Query term(String field, boolean value) {
    return Query.of(x -> x.term(t -> t.field(field).value(value)));
  }

  static Query terms(String field, List<String> values) {
    List<FieldValue> v = values.stream().map(FieldValue::of).toList();
    return Query.of(x -> x.terms(t -> t.field(field).terms(s -> s.value(v))));
  }

  static Query nested(Query q) {
    return Query.of(x -> x.nested(n -> n.path(NAMES).query(q).scoreMode(ChildScoreMode.None)));
  }

  static Query and(List<Query> all) {
    if (all.size() == 1) return all.getFirst();
    return Query.of(x -> x.bool(b -> b.filter(all)));
  }

  static Query or(List<Query> any) {
    if (any.size() == 1) return any.getFirst();
    return Query.of(x -> x.bool(b -> b.should(any).minimumShouldMatch("1")));
  }

  static Query not(Query q) {
    return Query.of(x -> x.bool(b -> b.mustNot(q)));
  }

  private static List<Query> nonNull(@Nullable Query... qs) {
    List<Query> out = new ArrayList<>();
    for (Query q : qs) if (q != null) out.add(q);
    return out;
  }
}
