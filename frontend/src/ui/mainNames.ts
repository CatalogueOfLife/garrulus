import type { NameRef } from '../api';
import { ROMAN_RANKS } from './nameStyle';

/** The ranks of a species and below it (lower case, `_` as space); any other known rank is above species. */
const SPECIES_RANKS = new Set([
  'species', 'subspecies', 'infraspecific name', 'infrasubspecific name', 'variety', 'subvariety', 'form', 'subform',
  'forma specialis', 'natio', 'proles', 'morph', 'aberration', 'lusus', 'convariety', 'grex', 'strain', 'pathovar',
  'biovar', 'serovar', 'chemovar', 'morphovar', 'phagovar', 'chemoform', 'cultivar', 'cultivar group',
]);
const UNKNOWN_RANKS = new Set(['', 'unranked', 'other']);
/** A genus (optionally a subgenus in parentheses) followed by a lower-case epithet: a binomial or longer. */
const BINOMIAL = /^[A-Z][a-z-]+(?: \([A-Z][a-z-]+\))? ×?[a-z-]{2,}/;

const norm = (r?: string | null) => (r ?? '').trim().toLowerCase().replace(/_/g, ' ');

/**
 * Whether the name is a species or below: by its rank (the COL usage's, else the parsed one), else by its shape. A lone
 * capitalised word ("Multiplex", "Xenium") is the finder's most common false hit; a binomial rarely is.
 */
export function isSpeciesLevel(n: NameRef): boolean {
  if (n.kind?.toUpperCase() === 'OTU') return false;
  for (const r of [n.usageRank, n.rank]) {
    const rank = norm(r);
    if (!UNKNOWN_RANKS.has(rank)) return SPECIES_RANKS.has(rank);
  }
  return BINOMIAL.test(n.name.trim());
}

/** The ranks of uninomials from the highest down: those above genus in name-parser order, then genus and its parts. */
const RANK_ORDER = [
  ...ROMAN_RANKS,
  'genus', 'subgenus', 'infragenus', 'supersection botany', 'section botany', 'subsection botany',
  'superseries botany', 'series botany', 'subseries botany', 'infrageneric name', 'species aggregate',
];
const RANK_INDEX = new Map(RANK_ORDER.map((r, i) => [r, i]));

/**
 * A uninomial's sort key, the most specific rank first (the usage's rank, else the parsed one): 0 for the lowest rank of
 * RANK_ORDER, growing towards the highest; unknown ranks after all known ones.
 */
function rankKey(n: NameRef): number {
  for (const r of [n.usageRank, n.rank]) {
    const i = RANK_INDEX.get(norm(r));
    if (i !== undefined) return RANK_ORDER.length - 1 - i;
  }
  return RANK_ORDER.length;
}

const byName = (a: NameRef, b: NameRef) => a.name.localeCompare(b.name);

/** The genus of a bi- or trinomial and its subgenus in parentheses, if any. */
function generaOf(name: string): string[] {
  const m = /^([A-Z][a-z-]+)(?: \(([A-Z][a-z-]+)\))?\s/.exec(name.trim());
  return m ? [m[1], m[2]].filter((g): g is string => !!g) : [];
}

export interface OrderedNames {
  /** The names with acts, then the bi- and trinomials, each group alphabetical. */
  named: NameRef[];
  /**
   * The other names (uninomials, OTUs) from the most specific rank up, alphabetical within a rank; genera already named
   * by a bi- or trinomial left out.
   */
  uninomials: NameRef[];
}

/**
 * A work's main names in the order the lists show them: names with an act first, then bi- and trinomials, then the
 * uninomials by rank, the most specific first (genus before family before order). A genus (or subgenus) that a listed
 * bi- or trinomial already names is dropped: "Collybiopsis" says nothing "Collybiopsis nigripes sp. nov." does not.
 */
export function orderMainNames(names: NameRef[]): OrderedNames {
  const acts = names.filter((n) => (n.actTypes ?? []).length > 0);
  const rest = names.filter((n) => (n.actTypes ?? []).length === 0);
  const multi = rest.filter(isSpeciesLevel);
  const named = [...acts.sort(byName), ...multi.sort(byName)];
  const genera = new Set(named.flatMap((n) => generaOf(n.name)));
  const uninomials = rest
    .filter((n) => !isSpeciesLevel(n) && !genera.has(n.name.trim()))
    .sort((a, b) => rankKey(a) - rankKey(b) || byName(a, b));
  return { named, uninomials };
}
