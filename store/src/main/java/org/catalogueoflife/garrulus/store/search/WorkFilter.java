package org.catalogueoflife.garrulus.store.search;

import java.util.List;
import org.catalogueoflife.garrulus.store.ident.Identifier;
import org.jspecify.annotations.Nullable;

/**
 * The filters shared by work search, its count and its facets. Null means "no restriction". {@code taxon} is a CLB
 * usage id and matches works that name it or any descendant (via work_name.taxon_path); {@code name} is a name_string
 * id; {@code taxgroup} is hierarchical because work.taxgroups already holds the ancestor groups, {@code taxgroupNone}
 * selects the works whose main subjects have no group (work.taxgroups empty); {@code hasNames} selects works with
 * (true) or without (false) a main-subject name outside the references (work.has_names); {@code hasSpecies} selects
 * works with (true) or without (false) a species-level name (binomial, trinomial, abbreviated) in the title or abstract
 * outside the references, the names the journal levels count; {@code identifier}
 * is a normalised external identifier the work holds (work_identifier); {@code collection} is a collection's slug and
 * selects the works of its member journals (collection_source). Build it with {@link #builder()}: new filters
 * add a setter, not a constructor argument at every call site.
 */
public record WorkFilter(
    @Nullable String taxon,
    @Nullable Long name,
    @Nullable String code,
    @Nullable String taxgroup,
    @Nullable String subfield,
    List<String> level,
    @Nullable String oa,
    @Nullable String country,
    @Nullable Long source,
    @Nullable String collection,
    @Nullable Integer yearFrom,
    @Nullable Integer yearTo,
    @Nullable Boolean hasActs,
    @Nullable Boolean hasNames,
    @Nullable Boolean hasSpecies,
    @Nullable String actType,
    boolean mainSubjectOnly,
    @Nullable String q,
    @Nullable Identifier identifier,
    List<String> mentionedIn,
    List<String> languages,
    boolean taxgroupNone,
    List<String> taxgroupMembers) {

  /** The default list of the web app: every work with a scientific name. */
  public static final WorkFilter NAMED = builder().hasNames(true).build();

  public WorkFilter {
    mentionedIn = mentionedIn == null ? List.of() : mentionedIn;
    languages = languages == null ? List.of() : languages;
    level = level == null ? List.of() : level;
    // with mentionedIn the group is tested on the same name row as the part, like a follow does
    taxgroupMembers = taxgroup == null ? List.of() : MentionedIn.groupMembers(taxgroup);
  }

  /** The same filter with other parts (an empty list: anywhere). */
  public WorkFilter withMentionedIn(List<String> parts) {
    return new WorkFilter(taxon, name, code, taxgroup, subfield, level, oa, country, source, collection, yearFrom, yearTo,
        hasActs, hasNames, hasSpecies, actType, mainSubjectOnly, q, identifier, parts, languages, taxgroupNone, null);
  }

  /** Whether the filter selects works of journals without a level. */
  /**
   * Whether {@code hasActs} and {@code actType} ask for an act on a name of the filter's target (a name under the taxon, the name, a main
   * subject of the group) rather than anywhere in the work, as a follow's "new names only" does.
   */
  public boolean actTarget() {
    return taxon != null || name != null || taxgroup != null;
  }

  public boolean levelNone() {
    return level.contains("");
  }

  /** The language codes of the filter, without the {@code ''} that selects works without a decision. */
  public List<String> languageCodes() {
    return languages.stream().filter(l -> !l.isEmpty()).toList();
  }

  /** Whether the filter selects works without a decided language. */
  public boolean languageNone() {
    return languages.contains("");
  }

  public static Builder builder() {
    return new Builder();
  }

  /** Unset means no restriction. */
  public static final class Builder {
    private @Nullable String taxon;
    private @Nullable Long name;
    private @Nullable String code;
    private @Nullable String taxgroup;
    private @Nullable String subfield;
    private List<String> level = List.of();
    private @Nullable String oa;
    private @Nullable String country;
    private @Nullable Long source;
    private @Nullable String collection;
    private @Nullable Integer yearFrom;
    private @Nullable Integer yearTo;
    private @Nullable Boolean hasActs;
    private @Nullable Boolean hasNames;
    private @Nullable Boolean hasSpecies;
    private @Nullable String actType;
    private boolean mainSubjectOnly;
    private @Nullable String q;
    private @Nullable Identifier identifier;
    private List<String> mentionedIn = List.of();
    private List<String> languages = List.of();
    private boolean taxgroupNone;

    public Builder taxon(@Nullable String v) {
      this.taxon = v;
      return this;
    }

    public Builder name(@Nullable Long v) {
      this.name = v;
      return this;
    }

    public Builder code(@Nullable String v) {
      this.code = v;
      return this;
    }

    public Builder taxgroup(@Nullable String v) {
      this.taxgroup = v;
      return this;
    }

    public Builder subfield(@Nullable String v) {
      this.subfield = v;
      return this;
    }

    /**
     * Exact journal levels ({@code TAXONOMIC}, {@code SPECIES}, {@code BROAD}), OR-ed; {@code ''} selects works of
     * journals without a level (none measured, or {@code NONE}).
     */
    public Builder level(@Nullable List<String> v) {
      this.level = v == null ? List.of() : v;
      return this;
    }

    public Builder oa(@Nullable String v) {
      this.oa = v;
      return this;
    }

    public Builder country(@Nullable String v) {
      this.country = v;
      return this;
    }

    public Builder source(@Nullable Long v) {
      this.source = v;
      return this;
    }

    /** Only works of the journals in the collection with this slug; an unknown or empty collection matches nothing. */
    public Builder collection(@Nullable String v) {
      this.collection = v;
      return this;
    }

    public Builder yearFrom(@Nullable Integer v) {
      this.yearFrom = v;
      return this;
    }

    public Builder yearTo(@Nullable Integer v) {
      this.yearTo = v;
      return this;
    }

    public Builder hasActs(@Nullable Boolean v) {
      this.hasActs = v;
      return this;
    }

    /** Works with (true) or without (false) a main-subject name outside the references. */
    public Builder hasNames(@Nullable Boolean v) {
      this.hasNames = v;
      return this;
    }

    /** Works with (true) or without (false) a species-level name in the title or abstract outside the references. */
    public Builder hasSpecies(@Nullable Boolean v) {
      this.hasSpecies = v;
      return this;
    }

    public Builder actType(@Nullable String v) {
      this.actType = v;
      return this;
    }

    public Builder mainSubjectOnly(boolean v) {
      this.mainSubjectOnly = v;
      return this;
    }

    public Builder q(@Nullable String v) {
      this.q = v;
      return this;
    }

    public Builder identifier(@Nullable Identifier v) {
      this.identifier = v;
      return this;
    }

    /** Parts of a work the name must occur in ({@code TITLE}, {@code ABSTRACT}, {@code BODY}); empty means anywhere. */
    public Builder mentionedIn(@Nullable List<String> v) {
      this.mentionedIn = v == null ? List.of() : v;
      return this;
    }

    /** Decided work languages (ISO 639-1, already normalised), OR-ed; {@code ''} selects works without a decision. */
    public Builder languages(@Nullable List<String> v) {
      this.languages = v == null ? List.of() : v;
      return this;
    }

    /** Only works whose main subjects have no taxonomic group; give no {@code taxgroup} with it. */
    public Builder taxgroupNone(boolean v) {
      this.taxgroupNone = v;
      return this;
    }

    public WorkFilter build() {
      return new WorkFilter(taxon, name, code, taxgroup, subfield, level, oa, country, source, collection, yearFrom, yearTo, hasActs, hasNames, hasSpecies, actType, mainSubjectOnly, q, identifier, mentionedIn, languages, taxgroupNone,
          null);
    }
  }
}
