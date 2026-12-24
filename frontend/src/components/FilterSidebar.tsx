import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Group, NativeSelect, Stack, Text, TextInput } from '@mantine/core';
import { ALL_WORKS, namedOnly, TAXGROUP_NONE, TAXGROUP_NONE_LABEL, type FacetCount, type FacetName, type TaxGroup, type WorkFilter } from '../api';
import { TaxGroupIcon } from './TaxGroupIcon';
import { TaxonPicker } from './TaxonPicker';
import { TaxonTreeFacet } from './TaxonTreeFacet';
import { MentionedInFacet } from './MentionedInFacet';
import { languageName } from '../languages';
import { disciplineOptions, resolveDiscipline, useDisciplines } from '../disciplines';
import { FacetGroup } from '../ui/FacetGroup';
import { Rule } from '../ui/Rule';
import { sentence } from '../ui/sentence';
import { levelLabel } from '../ui/tierLabel';
import classes from '../ui/list.module.css';

interface Props {
  filter: WorkFilter;
  taxonLabel?: string;
  facets: Partial<Record<FacetName, FacetCount[]>>;
  taxGroups: TaxGroup[];
  onChange: (patch: WorkFilter, extra?: { taxonLabel?: string | null }) => void;
}

const LEVELS = ['TAXONOMIC', 'SPECIES', 'BROAD'];
const CODES = ['ZOOLOGICAL', 'BOTANICAL', 'BACTERIAL', 'VIRUS'];

/**
 * The filters that are on, those only a link sets included (`FilterChips`); a year range counts once, the text search is no
 * filter, and neither is the default "Has scientific names" (switching it off counts).
 */
export function activeFilterCount(f: WorkFilter): number {
  const on = [f.taxon, f.collection, f.taxgroup, f.code, f.level?.length, f.hasActs, !namedOnly(f), f.subfield, f.oa, f.yearFrom || f.yearTo, f.mentionedIn?.length, f.language?.length,
    f.name, f.mainSubjectOnly === 'true', f.source, f.country, f.hasSpecies, f.actType];
  return on.filter(Boolean).length;
}

function counts(list?: FacetCount[]): Map<string, number> {
  return new Map((list ?? []).map((f) => [f.value, f.count]));
}

/** The facet's languages with their names; the works without a decided language (facet value empty) are `none`. */
export function languageItems(list?: FacetCount[], selected: string[] = []): { value: string; label: string; count: number }[] {
  const items = (list ?? []).map((f) => (f.value === ''
    ? { value: 'none', label: 'Undecided', count: f.count }
    : { value: f.value, label: languageName(f.value), count: f.count }));
  // a selected language without a bucket stays listed (count 0) so it can be cleared
  for (const v of selected) {
    if (!items.some((i) => i.value === v)) items.push({ value: v, label: v === 'none' ? 'Undecided' : languageName(v), count: 0 });
  }
  return items;
}

/** A text input that keeps its own state while typing and commits on blur or Enter only. */
function CommitInput({ label, value, digits, onCommit }: { label: string; value: string; digits?: boolean; onCommit: (v: string) => void }) {
  const [local, setLocal] = useState(value);
  useEffect(() => setLocal(value), [value]);
  const commit = () => {
    const v = local.trim();
    if (v !== value) onCommit(v);
  };
  return (
    <TextInput
      label={label}
      value={local}
      inputMode={digits ? 'numeric' : undefined}
      onChange={(e) => setLocal(digits ? e.currentTarget.value.replace(/\D/g, '') : e.currentTarget.value)}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === 'Enter') commit();
      }}
    />
  );
}

/** Flatten the groups depth first, each under its primary parent: parents[0] is the primary one (declared order). */
export function orderGroups(groups: TaxGroup[]): { group: TaxGroup; depth: number }[] {
  const byName = new Map(groups.map((g) => [g.name, g]));
  const children = new Map<string, TaxGroup[]>();
  const roots: TaxGroup[] = [];
  for (const g of groups) {
    const p = g.parents.find((x) => byName.has(x));
    if (p) children.set(p, [...(children.get(p) ?? []), g]);
    else roots.push(g);
  }
  const out: { group: TaxGroup; depth: number }[] = [];
  const seen = new Set<string>();
  const walk = (g: TaxGroup, depth: number) => {
    if (seen.has(g.name)) return;
    seen.add(g.name);
    out.push({ group: g, depth });
    for (const c of children.get(g.name) ?? []) walk(c, depth + 1);
  };
  roots.forEach((r) => walk(r, 0));
  return out;
}

/** A titled block under a rule, for the controls that are not a list of values. */
function Field({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className={classes.field}>
      <Rule />
      <h3 className={classes.fieldTitle}>{title}</h3>
      {children}
    </section>
  );
}

/** The filters the taxon tree's nightly figures can follow: besides the focus itself only years, one journal or a collection. */
const TREE_KEYS = new Set(['taxon', 'hasNames', 'hasActs', 'offset', 'limit', 'source', 'collection', 'yearFrom', 'yearTo']);

/**
 * The scope of the taxon tree for these filters (a year range or a journal, and papers with acts), null when another
 * filter is set. The tree counts papers with an act on a name of each taxon, so it has no count of papers without acts.
 */
export function treeScope(f: WorkFilter): { source?: string; collection?: string; yearFrom?: string; yearTo?: string; acts?: boolean } | null {
  for (const [k, v] of Object.entries(f)) {
    if (v === undefined || v === '' || (Array.isArray(v) && !v.length)) continue;
    if (!TREE_KEYS.has(k)) return null;
  }
  if (((f.source || f.collection) && (f.yearFrom || f.yearTo)) || f.hasNames === 'false' || f.hasActs === 'false') return null;
  return { source: f.source, collection: f.collection, yearFrom: f.yearFrom, yearTo: f.yearTo, ...(f.hasActs === 'true' ? { acts: true } : {}) };
}

export function FilterSidebar({ filter, taxonLabel, facets, taxGroups, onChange }: Props) {
  const disciplines = useDisciplines();
  const codeCounts = counts(facets.code);
  const groupCounts = counts(facets.taxgroup);
  const levelCounts = counts(facets.level);
  const actCounts = counts(facets.hasActs);
  const nameCounts = counts(facets.hasNames);
  const groups = useMemo(() => orderGroups(taxGroups), [taxGroups]);
  const codes = Array.from(new Set([...CODES, ...codeCounts.keys()]));
  const scope = treeScope(filter);
  const set = (key: keyof WorkFilter) => (v?: string) => onChange({ [key]: v, offset: undefined });

  return (
    <Stack gap={0} component="div" role="group" aria-labelledby="filters-heading">
      {/* the outline's level 2 above the facet group headings (h3) */}
      <h2 id="filters-heading" className={classes.srOnly}>Filters</h2>
      <Field title="Taxon">
        <TaxonPicker
          label={filter.taxon ? (taxonLabel ?? filter.taxon) : undefined}
          onPick={(id, label) => onChange({ taxon: id, offset: undefined }, { taxonLabel: label })}
          onClear={() => onChange({ taxon: undefined, offset: undefined }, { taxonLabel: null })}
        />
      </Field>
      {scope
        ? <TaxonTreeFacet focus={filter.taxon} {...scope}
            onFocus={(id, label) => onChange({ taxon: id, offset: undefined }, { taxonLabel: id ? label : null })} />
        : <Text size="xs" c="dimmed" mt={4}>The taxon tree shows without filters other than years, a journal or acts.</Text>}

      {/* two toggles: named works are the default (no hasNames), switching it off lists all works */}
      <FacetGroup title="Names"
        current={[namedOnly(filter) ? 'names' : '', filter.hasActs === 'true' ? 'acts' : ''].filter(Boolean)}
        onSelect={(v, row) => onChange(row === 'names'
          ? { hasNames: v ? undefined : ALL_WORKS, offset: undefined }
          : { hasActs: v ? 'true' : undefined, offset: undefined })}
        items={[
          { value: 'names', label: 'Has scientific names', count: nameCounts.get('true') },
          { value: 'acts', label: 'Has nomenclatural acts', count: actCounts.get('true') },
        ]} />

      <FacetGroup title="Taxonomic group" current={filter.taxgroup} onSelect={set('taxgroup')}
        items={[...groups.map(({ group, depth }) => ({
          value: group.name,
          count: groupCounts.get(group.name),
          label: (
            <span className={classes.label} style={{ marginLeft: depth * 16 }}>
              <TaxGroupIcon group={group} />
              <span>{group.name}</span>
            </span>
          ),
        })), { value: TAXGROUP_NONE, label: TAXGROUP_NONE_LABEL, count: groupCounts.get('') }]} />

      <FacetGroup title="Nomenclatural code" current={filter.code} onSelect={set('code')}
        items={codes.map((c) => ({ value: c, label: sentence(c), count: codeCounts.get(c) }))} />

      {/* three levels, several at once; journals without a level are no choice (the facet's '' bucket is left out) */}
      <FacetGroup title="Journal level" current={filter.level ?? []}
        onSelect={(v, row) => {
          const rest = (filter.level ?? []).filter((l) => l !== row);
          onChange({ level: v ? [...rest, row] : rest.length ? rest : undefined, offset: undefined });
        }}
        items={LEVELS.map((t) => ({ value: t, label: levelLabel(t), count: levelCounts.get(t) }))} />

      <MentionedInFacet bare counts={facets.mentionedIn} value={filter.mentionedIn ?? []}
        onChange={(v) => onChange({ mentionedIn: v.length ? v : undefined, offset: undefined })} />

      {facets.language?.length || filter.language?.length ? (
        <FacetGroup title="Language" current={filter.language?.[0]}
          onSelect={(v) => onChange({ language: v ? [v] : undefined, offset: undefined })}
          items={languageItems(facets.language, filter.language)} />
      ) : null}

      <Field title="Discipline">
        <NativeSelect aria-label="Discipline" value={filter.subfield ? resolveDiscipline(filter.subfield, disciplines.data) : ''} onChange={(e) => onChange({ subfield: e.currentTarget.value || undefined, offset: undefined })}>
          {disciplineOptions(disciplines.data, filter.subfield).map((o) => <option key={o.value} value={o.value} title={o.value || undefined}>{o.label}</option>)}
        </NativeSelect>
        {disciplines.isError ? <Text size="sm" c="dimmed">Discipline names are not available now; codes are shown.</Text> : null}
      </Field>

      <Field title="Open access">
        <NativeSelect
          aria-label="Open access"
          value={filter.oa ?? ''}
          data={[{ value: '', label: 'Any' }, ...['DIAMOND', 'GOLD', 'HYBRID', 'CLOSED'].map((v) => ({ value: v, label: sentence(v) }))]}
          onChange={(e) => onChange({ oa: e.currentTarget.value || undefined, offset: undefined })}
        />
      </Field>

      <Field title="Years">
        <Group grow align="flex-end">
          <CommitInput label="Year from" digits value={filter.yearFrom ?? ''} onCommit={(v) => onChange({ yearFrom: v || undefined, offset: undefined })} />
          <CommitInput label="Year to" digits value={filter.yearTo ?? ''} onCommit={(v) => onChange({ yearTo: v || undefined, offset: undefined })} />
        </Group>
      </Field>
    </Stack>
  );
}
