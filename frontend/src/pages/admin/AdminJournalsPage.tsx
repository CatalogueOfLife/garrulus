import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Alert, Button, Checkbox, Group, NativeSelect, SegmentedControl, Switch, Textarea, TextInput } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import {
  ApiError, addAdminSource, bulkCollectionAdminSources, bulkTierAdminSources, dismissAdminDuplicates, findAdminDuplicates, getAdminSampleStats,
  listAdminCollections, listAdminDuplicates, listAdminSources, patchAdminSource, undismissAdminDuplicates,
  type AdminSource, type AdminSourceFilter, type BulkCollectionAction, type DuplicateGroup, type DuplicateSource, type Tier,
} from '../../api';
import { CommitInput } from '../../ui/CommitInput';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { LookupBox } from './LookupBox';
import { MergeDialog, sideOfDuplicate, type MergeSide } from './MergeDialog';
import { CONFIG_EXAMPLE, QueryState, ROUTE_LAYERS, errMessage, type JournalPrefill } from './adminUi';
import { levelLabel, tierLabel, tierWord } from '../../ui/tierLabel';

const PAGE = 50;
const ORIGINS = ['SEED_TOPIC', 'SEED_LIST', 'DISCOVERED', 'MANUAL', 'DOAJ', 'PKP_BEACON', 'PLAZI', 'COL_REFERENCES', 'BLR', 'REGISTERED', 'FEED', 'ZOBODAT'];
const TIERS = ['CANDIDATE', 'FOLLOWED', 'EXCLUDED'];
/** The URL value of the "any tier" choice: no tier filter (dormancy and revival proposals are not candidates). */
const ANY_TIER = 'ANY';
/**
 * A proposal in words. The server's UNFOLLOW (a followed journal measured NONE) reads "stop following": the admin settles it
 * with "Make candidate" or "Exclude", and "unfollow" is what a user does with their own alerts.
 */
export const proposalWords = (p: string) => ({ FOLLOW: 'follow', EXCLUDE: 'exclude', UNFOLLOW: 'stop following', CEASE: 'cease' } as Record<string, string>)[p] ?? p.toLowerCase();
const capital = (t: string) => t.charAt(0).toUpperCase() + t.slice(1);
/**
 * The proposal filter: `1` any proposal, else one value (a candidate's FOLLOW or EXCLUDE, a followed journal's UNFOLLOW, and
 * CEASE for an active journal of any tier whose ZOBODAT series all ended before the first year).
 */
const PROPOSALS = [
  { value: '', label: 'Any' }, { value: '1', label: 'Any proposal' },
  ...['FOLLOW', 'EXCLUDE', 'UNFOLLOW', 'CEASE'].map((v) => ({ value: v, label: capital(proposalWords(v)) })),
];
/** The tier a proposal is made for: a candidate follows or is excluded, a followed journal is unfollowed, any tier ceases. */
const PROPOSAL_TIER: Record<string, string> = { FOLLOW: 'CANDIDATE', EXCLUDE: 'CANDIDATE', UNFOLLOW: 'FOLLOWED', CEASE: ANY_TIER };
/** The level filter; `UNMEASURED` is a journal with no level. */
const LEVELS = [
  { value: '', label: 'Any' }, { value: 'TAXONOMIC', label: 'Taxonomic' }, { value: 'SPECIES', label: 'Species' },
  { value: 'BROAD', label: 'Broad' }, { value: 'NONE', label: 'None' }, { value: 'UNMEASURED', label: 'Not measured' },
];
/** The list's orders; without a choice the server lists candidates by score, other tiers by id (the order added). */
const SORTS = [
  { value: 'score', label: 'Score' }, { value: 'title', label: 'Title' }, { value: 'works', label: 'Works held' },
  { value: 'acts', label: 'Act share' }, { value: 'id', label: 'Added' },
];
const sortOf = (p: URLSearchParams) => p.get('sort') ?? (tierOf(p) === 'CANDIDATE' ? 'score' : 'id');

/** The tiers the bulk action sets, with the button's label. */
const BULK: { tier: Tier; label: string }[] = [
  { tier: 'FOLLOWED', label: 'Follow' }, { tier: 'CANDIDATE', label: 'Make candidate' }, { tier: 'EXCLUDED', label: 'Exclude' },
];
/** What setting a tier means, for the confirmation. */
const BULK_EFFECT: Record<Tier, string> = {
  FOLLOWED: 'A followed journal is onboarded and harvested.',
  CANDIDATE: 'A candidate is sampled but not harvested.',
  EXCLUDED: 'Excluded journals are neither sampled nor harvested.',
};

const fmt = (n?: number | null, d = 1) => (n === null || n === undefined ? '–' : n.toFixed(d));

/** The tier filter in the URL; without one, candidates, unless a search looks for a journal in any tier. */
const tierOf = (p: URLSearchParams) => p.get('tier') ?? (p.get('q') ? ANY_TIER : 'CANDIDATE');

/** The URL value of the "any status" choice. */
const ANY_STATUS = 'any';
/**
 * The status filter in the URL. Without one, active journals only (ceased ones would flood the list), unless a search,
 * the revival filter (ceased journals) or a collection is set: then any status.
 */
const statusOf = (p: URLSearchParams) =>
  p.get('status') ?? (p.get('q') || p.get('revival') === '1' || p.get('collection') ? ANY_STATUS : 'ACTIVE');

/** A minimum score as the filter takes it: a number from 0 to 1 (more is 1), with a point or a comma; '' for no number. */
const scoreText = (v: string) => {
  const n = v.trim() ? Number(v.trim().replace(',', '.')) : NaN;
  return n >= 0 ? String(Math.min(n, 1)) : '';
};

function filterOf(p: URLSearchParams): AdminSourceFilter {
  const status = statusOf(p);
  const tier = tierOf(p);
  const minScore = scoreText(p.get('minScore') ?? '');
  return {
    tier: tier === ANY_TIER ? undefined : tier, origin: p.get('origin') || undefined, country: p.get('country') || undefined,
    publicationStatus: status === 'ACTIVE' || status === 'CEASED' ? status : undefined,
    collection: p.get('collection') || undefined,
    dormant: status === 'dormant' ? true : undefined,
    registered: p.get('registered') === '1' ? true : undefined,
    proposal: p.get('proposal') === '1' ? true : PROPOSALS.some((x) => x.value.length > 1 && x.value === p.get('proposal')) ? p.get('proposal')! : undefined,
    level: LEVELS.some((x) => x.value && x.value === p.get('level')) ? p.get('level')! : undefined,
    minScore: minScore ? Number(minScore) : undefined,
    revival: p.get('revival') === '1' ? true : undefined,
    missingRoute: p.get('missing') || undefined,
    homepage: p.get('homepage') === 'yes' ? true : p.get('homepage') === 'no' ? false : undefined,
    q: p.get('q') || undefined, limit: PAGE, offset: Number(p.get('offset')) || 0,
  };
}

export const flagsOf = (s: AdminSource) => [
  s.dormant && { t: 'dormant', red: false },
  s.revival && { t: 'revival', red: false },
  s.publicationStatus === 'CEASED' && { t: 'ceased', red: true },
  s.proposal && { t: `${proposalWords(s.proposal)} proposal`, red: false },
].filter(Boolean) as { t: string; red: boolean }[];

/**
 * A journal's level with the figures it was measured from ("Species · 1.4 species/work · 2.05 names/work · acts 2% · index,
 * 120 works"; names of any rank with two decimals, Broad's threshold being 0.1),
 * "Not measured" without a level.
 */
export function levelFigures(s: Pick<AdminSource, 'level' | 'speciesPerWork' | 'namesPerWork' | 'actShare' | 'levelBasis' | 'levelWorks'>): string {
  if (!s.level) return levelLabel(null);
  if (s.speciesPerWork == null) return levelLabel(s.level);
  const basis = s.levelBasis === 'SAMPLE' ? 'sample' : 'index';
  const unit = s.levelBasis === 'SAMPLE' ? 'articles' : 'works';
  const names = s.namesPerWork != null ? ` · ${fmt(s.namesPerWork, 2)} names/work` : '';
  return `${levelLabel(s.level)} · ${fmt(s.speciesPerWork)} species/work${names} · acts ${fmt((s.actShare ?? 0) * 100, 0)}% · ${basis}${s.levelWorks != null ? `, ${s.levelWorks} ${unit}` : ''}`;
}

/** "Pinned" beside a level an admin set, which the measurement leaves alone. */
export const PinnedBadge = ({ s }: { s: Pick<AdminSource, 'levelSetBy'> }) =>
  s.levelSetBy === 'ADMIN' ? <span className={classes.flag}>Pinned</span> : null;

/** A sample's article titles, newest first: each with the names the finder found and whether it found an act. */
export function SampleTitles({ titles }: { titles: { title: string; names: number; act: boolean }[] }) {
  return (
    <ol className={classes.sampleTitles}>
      {titles.map((t, i) => (
        <li key={i}>{t.title || <span className={classes.muted}>(no title)</span>}{' '}
          <span className={classes.muted}>· {t.names} {t.names === 1 ? 'name' : 'names'}{t.act ? ' · act' : ''}</span></li>
      ))}
    </ol>
  );
}

const COLUMNS = 11;

function Row({ s, selected, onSelect }: { s: AdminSource; selected: boolean; onSelect: (on: boolean) => void }) {
  const [open, setOpen] = useState(false);
  const sm = s.sample;
  const top = sm ? Object.entries(sm.taxgroups ?? {}).sort((a, b) => b[1] - a[1])[0]?.[0] : undefined;
  const titles = sm?.titles ?? [];
  return (
    <>
      <tr>
        <td><Checkbox aria-label={`Select ${s.title}`} checked={selected} onChange={(e) => onSelect(e.currentTarget.checked)} /></td>
        <td><Link to={`/admin/journals/${s.id}`}>{s.title}</Link></td>
        <td>{s.country ?? '–'}</td>
        <td>{s.origin}</td>
        <td>{s.signalOrigins.map((o) => <span key={o} className={classes.chip}>{o}</span>)}</td>
        <td>
          {sm ? `${sm.speciesPerArticle != null ? `${fmt(sm.speciesPerArticle)} species/article · ` : ''}${fmt(sm.namesPerArticle, 2)} names/article · acts ${fmt((sm.actShare ?? 0) * 100, 0)}%${top ? ` · ${top}` : ''}`
            : <span className={classes.muted}>no sample</span>}
          {titles.length > 0 && <>{' '}<Button variant="subtle" size="compact-xs" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? 'Hide titles' : `${titles.length} titles`}</Button></>}
        </td>
        <td>{s.level ? <>{levelFigures(s)} <PinnedBadge s={s} /></> : <span className={classes.muted}>{levelLabel(null)}</span>}</td>
        <td>{Object.entries(s.routes).map(([k, n]) => <span key={k} className={classes.chip}>{k}:{n}</span>)}</td>
        <td className={classes.num}>{s.works ?? '–'}</td>
        <td className={classes.num}>{fmt(s.candidateScore, 2)}</td>
        <td>{flagsOf(s).map((f) => <span key={f.t} className={f.red ? classes.flagRed : classes.flag}>{f.t}</span>)}</td>
      </tr>
      {open && <tr><td /><td colSpan={COLUMNS - 1}><SampleTitles titles={titles} /></td></tr>}
    </>
  );
}

const LEVEL_COLUMNS = ['TAXONOMIC', 'SPECIES', 'BROAD', 'NONE', 'UNMEASURED'] as const;

/**
 * The calibration of the levels: per follow state the species per article of the newest samples (percentiles), how many
 * have acts at the taxonomic share, the journals by level and by proposal, so the thresholds can be checked. Read only when opened.
 */
function SampleCalibration({ open }: { open: boolean }) {
  const q = useQuery({ queryKey: ['admin', 'sample-stats'], queryFn: getAdminSampleStats, enabled: open });
  if (!open) return null;
  return (
    <section className={classes.section} aria-label="Sample calibration">
      {open && (
        <QueryState query={q}>
          {q.data && (
            <>
              <p className={classes.muted}>
                Proposals now: follow {q.data.proposals.FOLLOW ?? 0} candidates, exclude {q.data.proposals.EXCLUDE ?? 0} candidates,
                stop following {q.data.proposals.UNFOLLOW ?? 0} followed journals.
              </p>
              <div className={classes.tableWrap}>
                <table className={classes.table}>
                  <thead><tr><th>Tier</th><th className={classes.num}>Journals</th><th className={classes.num}>Sampled</th>
                    <th className={classes.num}>p10</th><th className={classes.num}>p25</th><th className={classes.num}>Median</th>
                    <th className={classes.num}>p75</th><th className={classes.num}>p90</th><th className={classes.num}>With acts</th>
                    {LEVEL_COLUMNS.map((l) => <th key={l} className={classes.num}>{levelLabel(l === 'UNMEASURED' ? null : l)}</th>)}</tr></thead>
                  <tbody>{q.data.tiers.map((x) => (
                    <tr key={x.tier}><td>{tierLabel(x.tier)}</td><td className={classes.num}>{x.journals}</td><td className={classes.num}>{x.sampled}</td>
                      <td className={classes.num}>{fmt(x.p10, 2)}</td><td className={classes.num}>{fmt(x.p25, 2)}</td><td className={classes.num}>{fmt(x.p50, 2)}</td>
                      <td className={classes.num}>{fmt(x.p75, 2)}</td><td className={classes.num}>{fmt(x.p90, 2)}</td><td className={classes.num}>{x.withActs}</td>
                      {LEVEL_COLUMNS.map((l) => <td key={l} className={classes.num}>{x.levels?.[l] ?? 0}</td>)}</tr>
                  ))}</tbody>
                </table>
              </div>
              <p className={classes.muted}>Species-level names per article in the titles and abstracts of each journal's newest sample, and the journals of each follow state by level. Queue SAMPLE_FOLLOWED to sample more followed journals.</p>
            </>
          )}
        </QueryState>
      )}
    </section>
  );
}

/**
 * The tier change of the ticked journals: asks first (a followed tier starts the harvest), then sends one PATCH per
 * journal in turn and reports those that failed.
 */
function BulkTier({ selected, onDone }: { selected: Map<number, string>; onDone: () => void }) {
  const client = useQueryClient();
  const [asking, setAsking] = useState<Tier | null>(null);
  const [progress, setProgress] = useState<string | null>(null);
  const [result, setResult] = useState<ReactNode>(null);
  const apply = async (tier: Tier) => {
    setAsking(null);
    setResult(null);
    const failed: string[] = [];
    const ids = [...selected.keys()];
    for (let i = 0; i < ids.length; i++) {
      setProgress(`Setting ${i + 1} of ${ids.length}…`);
      try { await patchAdminSource(ids[i], { tier }); } catch (e) { failed.push(`${selected.get(ids[i])}: ${errMessage(e)}`); }
    }
    setProgress(null);
    const done = ids.length - failed.length;
    setResult(failed.length === 0
      ? <Alert>{done} {done === 1 ? 'journal' : 'journals'} set to {tierLabel(tier)}.</Alert>
      : <Alert color="red">{done} set to {tierLabel(tier)}; {failed.length} failed: {failed.join('; ')}</Alert>);
    client.invalidateQueries({ queryKey: ['admin', 'sources'] });
    client.invalidateQueries({ queryKey: ['admin', 'sample-stats'] });
    onDone();
  };
  if (selected.size === 0) return result;
  return (
    <div>
      <Group mt="sm">
        <span>{selected.size} selected</span>
        {BULK.map((b) => <Button key={b.tier} variant="outline" disabled={progress !== null} onClick={() => setAsking(b.tier)}>{b.label}</Button>)}
        <Button variant="subtle" disabled={progress !== null} onClick={onDone}>Clear selection</Button>
        {progress && <span>{progress}</span>}
      </Group>
      {asking && (
        <Alert color="orange" mt="sm">
          Set {selected.size} {selected.size === 1 ? 'journal' : 'journals'} to {tierLabel(asking)}?{' '}
          {BULK_EFFECT[asking]}
          <Group mt="xs">
            <Button onClick={() => apply(asking)}>Set to {tierLabel(asking)}</Button>
            <Button variant="subtle" onClick={() => setAsking(null)}>Cancel</Button>
          </Group>
        </Alert>
      )}
      {result}
    </div>
  );
}

/** The most journals "Apply to all" changes at once (the server's limit). */
const MAX_BULK = 5000;

/**
 * "Apply to all": the tier change of every journal of the filter, on all pages. Asks first, naming the number; the
 * server refuses when the filter no longer holds that number (journals changed meanwhile) and changes nothing.
 */
function BulkAll({ filter, total }: { filter: AdminSourceFilter; total: number }) {
  const client = useQueryClient();
  const [asking, setAsking] = useState<Tier | null>(null);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<ReactNode>(null);
  const apply = async (tier: Tier) => {
    setAsking(null);
    setResult(null);
    setBusy(true);
    try {
      const r = await bulkTierAdminSources(filter, tier, total);
      const set = `${r.changed} ${r.changed === 1 ? 'journal' : 'journals'} set to ${tierLabel(tier)}`;
      const same = r.unchanged > 0 ? `; ${r.unchanged} already were` : '';
      setResult(r.failed.length === 0
        ? <Alert mt="sm">{set}{same}.</Alert>
        : <Alert color="red" mt="sm">{set}{same}; {r.failed.length} failed: {r.failed.map((x) => `${x.title}: ${x.error}`).join('; ')}</Alert>);
    } catch (e) {
      const now = e instanceof ApiError && e.status === 409 ? (e.body as { total?: number } | undefined)?.total : undefined;
      setResult(<Alert color="red" mt="sm">{now !== undefined
        ? `Nothing changed: the filter now holds ${now} journals, not ${total}. Check the list and try again.`
        : errMessage(e)}</Alert>);
    } finally {
      setBusy(false);
      client.invalidateQueries({ queryKey: ['admin', 'sources'] });
      client.invalidateQueries({ queryKey: ['admin', 'sample-stats'] });
    }
  };
  if (total === 0) return result;
  if (total > MAX_BULK) return <p className={classes.muted}>Narrow the filter to {MAX_BULK} journals or fewer to change them all at once.</p>;
  return (
    <div>
      <Group mt="sm">
        <span>All {total} {total === 1 ? 'journal' : 'journals'} of this filter:</span>
        {BULK.map((b) => <Button key={b.tier} variant="outline" disabled={busy} onClick={() => setAsking(b.tier)}>{b.label}</Button>)}
        {busy && <span>Setting {total} journals…</span>}
      </Group>
      {asking && (
        <Alert color="orange" mt="sm">
          Set all {total} {total === 1 ? 'journal' : 'journals'} of this filter, on every page, to {tierLabel(asking)}?{' '}
          {BULK_EFFECT[asking]}
          <Group mt="xs">
            <Button onClick={() => apply(asking)}>Set all {total} to {tierLabel(asking)}</Button>
            <Button variant="subtle" onClick={() => setAsking(null)}>Cancel</Button>
          </Group>
        </Alert>
      )}
      {result}
    </div>
  );
}

/** The collection filter: every collection by title (website collections as such), the chosen one even before the list loads. */
function CollectionSelect({ value, onChange }: { value: string; onChange: (slug: string) => void }) {
  const q = useQuery({ queryKey: ['admin', 'collections'], queryFn: () => listAdminCollections() });
  const all = q.data ?? [];
  const known = all.some((c) => c.slug === value);
  const curated = all.filter((c) => c.kind === 'CURATED');
  const sites = all.filter((c) => c.kind === 'DOMAIN');
  return (
    <NativeSelect label="Collection" value={value} onChange={(e) => onChange(e.target.value)}
      data={[
        { value: '', label: 'Any' },
        ...(value && !known ? [{ value, label: value }] : []),
        ...(curated.length ? [{ group: 'Collections', items: curated.map((c) => ({ value: c.slug, label: c.title })) }] : []),
        ...(sites.length ? [{ group: 'Websites', items: sites.map((c) => ({ value: c.slug, label: c.title })) }] : []),
      ]} />
  );
}

/**
 * "Add to collection…" and "Remove from collection…" for the ticked journals, or for every journal of the filter when
 * none is ticked (the server refuses when the filter no longer holds the total shown). Only curated collections take
 * members by hand. Asks first; removing a member that a rule or the ZOBODAT job added excludes it.
 */
function BulkCollection({ selected, filter, total, onDone }: {
  selected: Map<number, string>; filter: AdminSourceFilter; total: number; onDone: () => void;
}) {
  const client = useQueryClient();
  const q = useQuery({ queryKey: ['admin', 'collections', 'CURATED'], queryFn: () => listAdminCollections('CURATED') });
  const [slug, setSlug] = useState('');
  const [asking, setAsking] = useState<BulkCollectionAction | null>(null);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<ReactNode>(null);
  const collections = q.data ?? [];
  const chosen = collections.find((c) => c.slug === slug);
  const ticked = selected.size > 0;
  const count = ticked ? selected.size : total;
  const noun = count === 1 ? 'journal' : 'journals';
  const apply = async (action: BulkCollectionAction) => {
    if (!chosen) return;
    setAsking(null);
    setResult(null);
    setBusy(true);
    try {
      const r = await bulkCollectionAdminSources(ticked
        ? { collection: chosen.slug, action, ids: [...selected.keys()] }
        : { collection: chosen.slug, action, filter, expected: total });
      const done = `${r.changed} ${r.changed === 1 ? 'journal' : 'journals'} changed${r.unchanged > 0 ? `; ${r.unchanged} already were` : ''}`;
      setResult(r.failed.length === 0
        ? <Alert mt="sm">{done}.</Alert>
        : <Alert color="red" mt="sm">{done}; {r.failed.length} failed: {r.failed.map((x) => `${x.title}: ${x.error}`).join('; ')}</Alert>);
      if (ticked) onDone();
    } catch (e) {
      const now = e instanceof ApiError && e.status === 409 ? (e.body as { total?: number } | undefined)?.total : undefined;
      setResult(<Alert color="red" mt="sm">{now !== undefined
        ? `Nothing changed: the filter now holds ${now} journals, not ${total}. Check the list and try again.`
        : errMessage(e)}</Alert>);
    } finally {
      setBusy(false);
      client.invalidateQueries({ queryKey: ['admin', 'sources'] });
      client.invalidateQueries({ queryKey: ['admin', 'collection'] });
      client.invalidateQueries({ queryKey: ['admin', 'collections'] });
    }
  };
  if (collections.length === 0 || (total === 0 && !ticked) || (!ticked && total > MAX_BULK)) return result;
  const scope = ticked ? `${count} selected ${noun}` : `all ${count} ${noun} of this filter, on every page,`;
  return (
    <div>
      <Group mt="sm" align="flex-end">
        <NativeSelect label="Add to or remove from" value={slug} onChange={(e) => { setSlug(e.target.value); setAsking(null); }}
          data={[{ value: '', label: 'Choose a collection' }, ...collections.map((c) => ({ value: c.slug, label: c.title }))]} />
        <Button variant="outline" disabled={!chosen || busy} onClick={() => setAsking('ADD')}>Add to collection…</Button>
        <Button variant="outline" disabled={!chosen || busy} onClick={() => setAsking('REMOVE')}>Remove from collection…</Button>
        {busy && <span>Changing {count} {noun}…</span>}
      </Group>
      {asking && chosen && (
        <Alert color="orange" mt="sm">
          {asking === 'ADD' ? `Add ${scope} to ${chosen.title}?` : `Remove ${scope} from ${chosen.title}?`}{' '}
          {asking === 'REMOVE' && 'A member that a rule or the ZOBODAT job added is excluded. It will not be re-added automatically.'}
          <Group mt="xs">
            <Button onClick={() => apply(asking)}>
              {asking === 'ADD' ? `Add ${ticked ? '' : 'all '}${count} to ${chosen.title}` : `Remove ${ticked ? '' : 'all '}${count} from ${chosen.title}`}
            </Button>
            <Button variant="subtle" onClick={() => setAsking(null)}>Cancel</Button>
          </Group>
        </Alert>
      )}
      {result}
    </div>
  );
}

const similarLinks = (js: { id: number; title: string; tier: string; issns?: string[] }[]) => js.map((x, i) => (
  <span key={x.id}>{i > 0 && ', '}<Link to={`/admin/journals/${x.id}`}>{x.title}</Link> ({tierWord(x.tier)}{x.issns?.length ? `, ${x.issns.join(' ')}` : ''})</span>
));

/**
 * Adds a journal: from its website (the site lookup, whose result offers a new journal prefilled here, a route for a
 * known journal or a publisher feed), by its OpenAlex id, by ISSN and title for one OpenAlex does not have, or by title
 * and homepage for one with neither, with an optional harvest route (ADD_SOURCE in the indexer). A journal that already
 * holds the ISSN, or the title and homepage host, is named with a link instead.
 */
function AddJournal({ onQueued, prefill }: { onQueued: (search: string) => void; prefill?: JournalPrefill }) {
  const client = useQueryClient();
  const [open, setOpen] = useState(prefill !== undefined);
  const [by, setBy] = useState<'website' | 'issn' | 'openalex' | 'site'>(prefill?.by ?? 'website');
  const [issn, setIssn] = useState(prefill?.by === 'issn' ? prefill.issn : '');
  const [title, setTitle] = useState(prefill?.title ?? '');
  const [openalexId, setOpenalexId] = useState('');
  const [homepage, setHomepage] = useState(prefill?.by === 'site' ? prefill.homepage : '');
  const [layer, setLayer] = useState(prefill?.by === 'site' ? prefill.layer ?? '' : '');
  const [config, setConfig] = useState(prefill?.by === 'site' && prefill.config ? JSON.stringify(prefill.config) : '{}');
  const [tier, setTier] = useState('FOLLOWED');
  const [result, setResult] = useState<ReactNode>(null);
  const [similar, setSimilar] = useState<DuplicateSource[]>([]);
  const asked = useRef(0);
  /** On leaving the title of a journal with an ISSN or without: the journals Garrulus already holds under that title. Never blocks the form. */
  const lookSimilar = () => {
    const text = title.trim();
    const n = ++asked.current;
    if (by === 'openalex' || text === '') { setSimilar([]); return; }
    findAdminDuplicates(text).then((g) => { if (n === asked.current) setSimilar(g.flatMap((x) => x.sources)); })
      .catch(() => { if (n === asked.current) setSimilar([]); });
  };
  const add = useMutation({
    mutationFn: (route: Record<string, unknown> | null) => addAdminSource(by === 'issn'
      ? { issn: issn.trim(), title: title.trim(), tier }
      : by === 'site'
        ? { title: title.trim(), homepage: homepage.trim(), tier, route: layer ? { layer, config: route ?? {} } : null }
        : { openalexId: openalexId.trim(), tier }),
    onSuccess: (r) => {
      const search = by === 'openalex' ? openalexId.trim() : by === 'issn' ? issn.trim() : title.trim();
      setResult(r.similar && r.similar.length > 0
        ? <Alert color="orange">Queued. Journals with the same title: {similarLinks(r.similar)}. The journal is listed once the indexer has added it; the list now searches for {search}.</Alert>
        : <Alert>Queued. The journal is listed once the indexer has added it; the list now searches for {search}.</Alert>);
      setIssn(''); setTitle(''); setOpenalexId(''); setHomepage(''); setLayer(''); setConfig('{}'); setSimilar([]);
      asked.current++; // a lookup still in flight must not bring its warning back after the reset
      client.invalidateQueries({ queryKey: ['admin', 'sources'] });
      onQueued(search);
    },
    onError: (e) => {
      const held = e instanceof ApiError && e.status === 409 ? e.body as { sourceId?: number; title?: string } | undefined : undefined;
      setResult(held?.sourceId
        ? <Alert color="red">{by === 'site' ? 'A journal with this title and website is' : 'This ISSN is'} already in the registry: <Link to={`/admin/journals/${held.sourceId}`}>{held.title ?? `journal ${held.sourceId}`}</Link>.</Alert>
        : <Alert color="red">{errMessage(e)}</Alert>);
    },
  });
  if (!open) return <Button variant="outline" onClick={() => setOpen(true)}>Add a journal</Button>;
  const ready = by === 'issn' ? issn.trim() !== '' && title.trim() !== ''
    : by === 'site' ? homepage.trim() !== '' && title.trim() !== '' : openalexId.trim() !== '';
  const submit = () => {
    setResult(null);
    if (by !== 'site' || !layer) { add.mutate(null); return; }
    let parsed: unknown;
    try { parsed = JSON.parse(config); } catch { setResult(<Alert color="red">The route config is not valid JSON.</Alert>); return; }
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) { setResult(<Alert color="red">The route config must be a JSON object.</Alert>); return; }
    add.mutate(parsed as Record<string, unknown>);
  };
  return (
    <section className={classes.section} aria-label="Add a journal">
      <h2>Add a journal</h2>
      <SegmentedControl value={by} onChange={(v) => { setBy(v as typeof by); setResult(null); asked.current++; setSimilar([]); }}
        data={[{ value: 'website', label: 'Website' }, { value: 'issn', label: 'ISSN and title' }, { value: 'openalex', label: 'OpenAlex id' },
          { value: 'site', label: 'No ISSN' }]} />
      {by === 'website' ? (
        <>
          <LookupBox onClose={() => { setOpen(false); setResult(null); }} />
          <p className={classes.muted}>
            The site lookup reads the page and its feeds and names the journals Garrulus knows for it. From its result: a new
            journal (prefilled here), a feed or other route for a known journal, or a publisher feed of several journals.
          </p>
        </>
      ) : (<>
      <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
        {by === 'issn' ? (
          <>
            <TextInput label="ISSN" placeholder="0253-116X" value={issn} onChange={(e) => setIssn(e.target.value)} w={130} />
            <TextInput label="Title" value={title} onChange={(e) => { setTitle(e.target.value); asked.current++; setSimilar([]); }} onBlur={lookSimilar} maxLength={500} w={360} />
          </>
        ) : by === 'site' ? (
          <>
            <TextInput label="Title" value={title} onChange={(e) => { setTitle(e.target.value); asked.current++; setSimilar([]); }} onBlur={lookSimilar} maxLength={500} w={300} />
            <TextInput label="Homepage" placeholder="https://…" value={homepage} onChange={(e) => setHomepage(e.target.value)} maxLength={2000} w={300} />
          </>
        ) : (
          <TextInput label="OpenAlex id" placeholder="S4393913985" value={openalexId} onChange={(e) => setOpenalexId(e.target.value)} w={260} />
        )}
        <NativeSelect label="Tier" value={tier} onChange={(e) => setTier(e.target.value)} data={[{ value: 'FOLLOWED', label: tierLabel('FOLLOWED') }, { value: 'CANDIDATE', label: tierLabel('CANDIDATE') }]} />
        <Button loading={add.isPending} disabled={!ready} onClick={submit}>Add</Button>
        <Button variant="subtle" onClick={() => { setOpen(false); setResult(null); }}>Close</Button>
      </div>
      {by === 'site' && (
        <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
          <NativeSelect label="Route layer" value={layer} onChange={(e) => setLayer(e.target.value)} data={[{ value: '', label: 'No route' }, ...ROUTE_LAYERS]} />
          {layer && (
            <Textarea label="Route config (JSON)" value={config} onChange={(e) => setConfig(e.target.value)} autosize minRows={1} w={360}
              description={`e.g. ${CONFIG_EXAMPLE[layer]}`} />
          )}
        </div>
      )}
      <p className={classes.muted}>
        {by === 'issn'
          ? 'For a journal OpenAlex does not have. Add its harvest route on the journal\'s page; a followed journal without a route is onboarded through Crossref.'
          : by === 'site'
            ? 'For a journal with neither ISSN nor OpenAlex id. The route is optional, but without a route (and without an ISSN) nothing is harvested: there is no Crossref pass to fall back on. Add one on the journal\'s page later. A route is verified once the journal is followed, and its onboarding pass onboards the journal.'
            : 'The journal is read from OpenAlex, with its ISSNs and title.'}
      </p>
      </>)}
      {by !== 'openalex' && similar.length > 0 && (
        <Alert color="orange">
          Garrulus already has:{' '}
          {similarLinks(similar)}
          . You can still add this one.
        </Alert>
      )}
      {result}
    </section>
  );
}

const hasOpenalex = (s: DuplicateSource) => (s.openalexId ? 1 : 0);
/** Which journal of a group stays by default: the one with an OpenAlex id, else the one with more works, else the older id. */
export const defaultKept = (g: DuplicateGroup): number =>
  [...g.sources].sort((a, b) => hasOpenalex(b) - hasOpenalex(a) || b.works - a.works || a.id - b.id)[0].id;

function DuplicateGroupView({ g, dismissed, onMerge, onDismiss, busy }: {
  g: DuplicateGroup; dismissed: boolean; onMerge: (from: MergeSide, into: MergeSide) => void; onDismiss: (ids: number[]) => void; busy: boolean;
}) {
  const [kept, setKept] = useState(defaultKept(g));
  const keptSource = g.sources.find((x) => x.id === kept) ?? g.sources[0];
  return (
    <section className={classes.section} aria-label={g.titleKey}>
      <Group justify="space-between">
        <h3>{g.titleKey}</h3>
        <Button size="xs" variant="outline" loading={busy} onClick={() => onDismiss(g.sources.map((x) => x.id))}>
          {dismissed ? 'Undo' : 'Not duplicates'}
        </Button>
      </Group>
      <div className={classes.tableWrap}>
        <table className={classes.table}>
          <thead><tr><th>Keep</th><th>Journal</th><th>Tier</th><th>Status</th><th>ISSNs</th><th>OpenAlex id</th><th className={classes.num}>Works</th><th /></tr></thead>
          <tbody>{g.sources.map((x) => (
            <tr key={x.id}>
              <td><input type="radio" name={`keep-${g.titleKey}`} aria-label={`Keep ${x.title} (id ${x.id})`} checked={kept === x.id} onChange={() => setKept(x.id)} /></td>
              <td><Link to={`/admin/journals/${x.id}`}>{x.title}</Link></td>
              <td>{tierLabel(x.tier)}</td><td>{x.publicationStatus}</td>
              <td>{x.issns.join(', ')}</td><td>{x.openalexId ?? ''}</td><td className={classes.num}>{x.works}</td>
              <td>{!dismissed && x.id !== keptSource.id && (
                <Button size="xs" variant="outline" aria-label={`Merge ${x.title} (${x.id}) into ${keptSource.title} (${keptSource.id})`} onClick={() => onMerge(sideOfDuplicate(x), sideOfDuplicate(keptSource))}>Merge…</Button>
              )}</td>
            </tr>
          ))}</tbody>
        </table>
      </div>
    </section>
  );
}

/**
 * Journals that share a title key (every tier and status): open on demand, a merge per journal into the one that stays,
 * "Not duplicates" per group (it leaves the list), and "Show dismissed" to list those groups again with "Undo" only
 * (a group marked as not duplicates offers no merge).
 */
function PossibleDuplicates({ open }: { open: boolean }) {
  const client = useQueryClient();
  const [dismissed, setDismissed] = useState(false);
  const [sides, setSides] = useState<{ from: MergeSide; into: MergeSide } | null>(null);
  const [problem, setProblem] = useState<ReactNode>(null);
  const q = useQuery({ queryKey: ['admin', 'duplicates', dismissed], queryFn: () => listAdminDuplicates(dismissed), enabled: open });
  const mark = useMutation({
    mutationFn: (ids: number[]) => (dismissed ? undismissAdminDuplicates(ids) : dismissAdminDuplicates(ids)),
    onSuccess: () => { setProblem(null); client.invalidateQueries({ queryKey: ['admin', 'duplicates'] }); },
    onError: (e) => setProblem(errMessage(e)),
  });
  if (!open) return null;
  return (
    <section className={classes.section} aria-label="Possible duplicates">
      <Switch label="Show dismissed" checked={dismissed} onChange={(e) => { setDismissed(e.currentTarget.checked); setProblem(null); }} />
      {open && (
        <QueryState query={q}>
          {q.data && (q.data.length === 0
            ? <p className={classes.muted}>{dismissed ? 'No dismissed groups.' : 'No possible duplicates: no two journals share a title.'}</p>
            : <>
              <p className={classes.muted}>
                {dismissed
                  ? `${q.data.length} groups marked as not duplicates. Undo puts a group back in the list.`
                  : `${q.data.length} groups of journals with the same title. Choose which one stays, then merge the others into it, or mark the group as not duplicates.`}
              </p>
              {problem && <Alert color="red">{problem}</Alert>}
              {q.data.map((g) => (
                <DuplicateGroupView key={g.titleKey} g={g} dismissed={dismissed} busy={mark.isPending && mark.variables?.join() === g.sources.map((x) => x.id).join()}
                  onMerge={(from, into) => setSides({ from, into })} onDismiss={(ids) => mark.mutate(ids)} />
              ))}
            </>)}
        </QueryState>
      )}
      {sides && <MergeDialog from={sides.from} into={sides.into} onClose={() => setSides(null)} onSwap={() => setSides({ from: sides.into, into: sides.from })} />}
    </section>
  );
}

export function AdminJournalsPage() {
  usePageTitle('Admin: journals');
  const [params, setParams] = useSearchParams();
  const prefill = (useLocation().state as { prefill?: JournalPrefill } | null)?.prefill;
  const f = filterOf(params);
  const [duplicatesOpen, setDuplicatesOpen] = useState(false);
  const [calibrationOpen, setCalibrationOpen] = useState(false);
  const set = (k: string, v: string | null) => setParams((old) => {
    const n = new URLSearchParams(old);
    if (v) n.set(k, v); else n.delete(k);
    if (k !== 'offset') n.delete('offset');
    return n;
  }, { replace: true });
  // a proposal is made for one tier: choosing it lists that tier
  const chooseProposal = (v: string) => setParams((old) => {
    const n = new URLSearchParams(old);
    if (v) n.set('proposal', v); else n.delete('proposal');
    if (PROPOSAL_TIER[v]) n.set('tier', PROPOSAL_TIER[v]);
    n.delete('offset');
    return n;
  }, { replace: true });
  // the sort stays out of the filter: a bulk action and a selection never depend on it
  const sort = params.get('sort') ?? (f.tier === 'CANDIDATE' ? 'score' : undefined);
  const q = useQuery({ queryKey: ['admin', 'sources', f, sort], queryFn: () => listAdminSources({ ...f, sort }) });
  const offset = f.offset ?? 0;
  const [selected, setSelected] = useState<Map<number, string>>(new Map());
  // a selection belongs to one filter (it may span its pages): a bulk action never changes journals no longer listed
  const filterKey = JSON.stringify({ ...f, offset: undefined });
  useEffect(() => { setSelected(new Map()); }, [filterKey]);
  const select = (items: AdminSource[], on: boolean) => setSelected((old) => {
    const n = new Map(old);
    for (const s of items) { if (on) n.set(s.id, s.title); else n.delete(s.id); }
    return n;
  });
  const pageItems = q.data?.items ?? [];
  const allOnPage = pageItems.length > 0 && pageItems.every((s) => selected.has(s.id));
  return (
    <div>
      <h1 className={styles.pageTitle}>Journals</h1>
      <AddJournal prefill={prefill} onQueued={(search) => set('q', search)} />
      <Group mt="md">
        <Button variant="outline" aria-expanded={duplicatesOpen} onClick={() => setDuplicatesOpen(!duplicatesOpen)}>Possible duplicates</Button>
        <Button variant="outline" aria-expanded={calibrationOpen} onClick={() => setCalibrationOpen(!calibrationOpen)}>Sample calibration</Button>
      </Group>
      <PossibleDuplicates open={duplicatesOpen} />
      <SampleCalibration open={calibrationOpen} />
      <div className={classes.filters} style={{ marginBottom: 'var(--gr-space-2)' }}>
        <CommitInput label="Search" placeholder="Title, ISSN, OpenAlex id, homepage or route URL" value={f.q ?? ''} w={340} onCommit={(v) => set('q', v)} />
        <Checkbox label="Registered only" checked={params.get('registered') === '1'} onChange={(e) => set('registered', e.target.checked ? '1' : null)}
          title="Journals a user asked for: added by a registration, or with one that is not withdrawn" />
        <Checkbox label="Revival proposals only" checked={params.get('revival') === '1'} onChange={(e) => set('revival', e.target.checked ? '1' : null)}
          title="Ceased journals with signs of life since, and excluded ones a user registered again in the last 90 days" />
      </div>
      <div className={classes.filters}>
        <NativeSelect label="Tier" value={tierOf(params)} onChange={(e) => set('tier', e.target.value)}
          data={[...TIERS.map((t) => ({ value: t, label: tierLabel(t) })), { value: ANY_TIER, label: 'Any' }]} />
        <NativeSelect label="Level" value={f.level ?? ''} onChange={(e) => set('level', e.target.value)} data={LEVELS} />
        <CommitInput label="Minimum score" value={f.minScore === undefined ? '' : String(f.minScore)} inputMode="decimal" maxLength={6} w={130}
          placeholder="0 to 1" title="Journals with at least this score; those without a score are left out"
          clean={(v) => v.replace(/[^0-9.,]/g, '')} normal={scoreText} onCommit={(v) => set('minScore', v)} />
        <NativeSelect label="Proposal" value={params.get('proposal') ?? ''} onChange={(e) => chooseProposal(e.target.value)} data={PROPOSALS} />
        <NativeSelect label="Origin" value={f.origin ?? ''} onChange={(e) => set('origin', e.target.value)}
          data={[{ value: '', label: 'Any' }, ...ORIGINS]} />
        <CommitInput label="Country" value={f.country ?? ''} maxLength={2} w={90} clean={(v) => v.toUpperCase()} onCommit={(v) => set('country', v)} />
        <NativeSelect label="Status" value={statusOf(params)} onChange={(e) => set('status', e.target.value)}
          data={[{ value: ANY_STATUS, label: 'Any' }, { value: 'ACTIVE', label: 'Active' }, { value: 'CEASED', label: 'Ceased' }, { value: 'dormant', label: 'Dormant' }]} />
        <CollectionSelect value={params.get('collection') ?? ''} onChange={(v) => set('collection', v)} />
        <NativeSelect label="Without a working route" value={params.get('missing') ?? ''}
          onChange={(e) => set('missing', e.target.value)} data={[{ value: '', label: '–' }, ...ROUTE_LAYERS]} />
        <NativeSelect label="Has a homepage" value={params.get('homepage') ?? ''} onChange={(e) => set('homepage', e.target.value)}
          data={[{ value: '', label: 'Any' }, { value: 'yes', label: 'Yes' }, { value: 'no', label: 'No' }]} />
        <NativeSelect label="Sort by" value={sortOf(params)} onChange={(e) => set('sort', e.target.value)} data={SORTS} />
      </div>
      <QueryState query={q}>
        {q.data && (
          <>
            <p>{q.data.total} journals</p>
            <BulkTier selected={selected} onDone={() => setSelected(new Map())} />
            {selected.size === 0 && <BulkAll filter={f} total={q.data.total} />}
            <BulkCollection selected={selected} filter={f} total={q.data.total} onDone={() => setSelected(new Map())} />
            <div className={classes.tableWrap}>
              <table className={classes.table}>
                <thead><tr>
                  <th><Checkbox aria-label="Select all on this page" checked={allOnPage} onChange={(e) => select(pageItems, e.currentTarget.checked)} /></th>
                  <th>Title</th><th>Country</th><th>Origin</th><th>Signals</th><th>Sample</th><th>Level</th><th>Routes</th><th className={classes.num}>Works</th><th className={classes.num}>Score</th><th>Flags</th>
                </tr></thead>
                <tbody>{q.data.items.map((s) => <Row key={s.id} s={s} selected={selected.has(s.id)} onSelect={(on) => select([s], on)} />)}</tbody>
              </table>
            </div>
            <Group mt="md">
              <Button disabled={offset === 0} onClick={() => set('offset', String(Math.max(0, offset - PAGE)) || null)}>Previous</Button>
              <Button disabled={offset + PAGE >= q.data.total} onClick={() => set('offset', String(offset + PAGE))}>Next</Button>
            </Group>
          </>
        )}
      </QueryState>
    </div>
  );
}
