import { useState, type ReactNode } from 'react';
import { Alert, Button, Checkbox, NativeSelect, Textarea, TextInput } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import {
  ApiError, addAdminCollectionMember, addAdminRoute, changeAdminZobodatSeries, discoverAdminFeeds, getAdminSource, listAdminCollections, listAdminSources,
  patchAdminSource, removeAdminCollectionMember, sampleAdminSource,
  type AdminLevel, type AdminPatch, type AdminSample, type AdminSource, type AdminSourceDetail, type FeedDiscoveryOutcome, type LookupFeed,
} from '../../api';
import { ConfirmButton } from '../../components/ConfirmButton';
import { useDisciplines } from '../../disciplines';
import styles from '../../ui/pages.module.css';
import { NotFound, retryUnlessNotFound } from '../../ui/NotFound';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { CONFIG_EXAMPLE, OptOut, QueryState, ROUTE_LAYERS, SafeUrl, errMessage } from './adminUi';
import { PinnedBadge, SampleTitles, flagsOf, levelFigures, proposalWords } from './AdminJournalsPage';
import { MergeDialog, sideOfSource, type MergeSide } from './MergeDialog';
import { MIN_YEAR, SuccessorDialog, yearProblem } from './SuccessorDialog';
import { RouteActions } from './RouteActions';
import { countryName } from '../../countries';
import { levelLabel, tierLabel, tierWord } from '../../ui/tierLabel';

const when = (s?: string | null) => (s ? s.slice(0, 10) : '–');
/** The reasons the server accepts (SourceStatusService), in words. */
const CEASED_REASONS = [
  { value: 'STOPPED', label: 'Stopped publishing' },
  { value: 'TITLE_CHANGE', label: 'Continued under a new title' },
  { value: 'MERGED', label: 'Merged into another journal' },
  { value: 'UNKNOWN', label: 'Unknown' },
];
const reasonLabel = (r: string) => CEASED_REASONS.find((x) => x.value === r)?.label ?? r;
/** The server's bounds for the last issue year. */
const Section = ({ title, children }: { title: string; children: ReactNode }) => (
  <section className={classes.section}><h2>{title}</h2>{children}</section>
);

/** One detail value as text: scalars as they are, objects as compact JSON. */
const show = (v: unknown) => (typeof v === 'string' ? v : JSON.stringify(v));
const KeyValues = ({ o }: { o: Record<string, unknown> }) => (
  <ul>{Object.entries(o).map(([k, v]) => <li key={k}>{k}: {k === 'url' || (typeof v === 'string' && /^https?:\/\//.test(v)) ? <SafeUrl value={v} /> : show(v)}</li>)}</ul>
);

function SampleLine({ s }: { s: AdminSample }) {
  const groups = Object.entries(s.taxgroups ?? {}).sort((a, b) => b[1] - a[1]).slice(0, 3).map(([g, n]) => `${g} ${n}`).join(', ');
  return (
    <li>{when(s.sampledAt)} ({s.route ?? 'no route'}): {s.articles} articles, {s.withAbstract} with abstract, {s.speciesPerArticle != null ? `${s.speciesPerArticle.toFixed(1)} species per article, ` : ''}{`${s.namesPerArticle?.toFixed(2) ?? '–'} names per article`}, acts {Math.round((s.actShare ?? 0) * 100)}%{groups ? `, ${groups}` : ''}
      {s.titles && s.titles.length > 0 && <details><summary>{s.titles.length} article titles</summary><SampleTitles titles={s.titles} /></details>}
    </li>
  );
}

function RoutesSection({ d }: { d: AdminSourceDetail }) {
  const id = d.source.id;
  const client = useQueryClient();
  const refresh = () => client.invalidateQueries({ queryKey: ['admin', 'source', String(id)] });
  const [layer, setLayer] = useState('OAI');
  const [config, setConfig] = useState('{}');
  const [problem, setProblem] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const add = useMutation({ mutationFn: (cfg: unknown) => addAdminRoute(id, layer, cfg), onSuccess: () => { setProblem(null); refresh(); }, onError: (e) => setProblem(errMessage(e)) });
  const onDone = (msg?: string) => { setProblem(null); if (msg) setNote(msg); else refresh(); };
  const onError = (e: unknown) => { setNote(null); setProblem(errMessage(e)); };
  const submit = () => {
    let parsed: unknown;
    try { parsed = JSON.parse(config); } catch { setProblem('The config is not valid JSON.'); return; }
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) { setProblem('The config must be a JSON object.'); return; }
    add.mutate(parsed);
  };
  const s = d.source;
  const usable = d.routes.some((r) => ['PENDING', 'VERIFIED', 'ACTIVE'].includes(r.status));
  const nothingToHarvest = s.tier === 'FOLLOWED' && !s.openalexId && !s.issnL && s.issns.length === 0 && !usable;
  return (
    <Section title="Routes">
      {nothingToHarvest && <Alert color="orange">Nothing will be harvested: this journal has no ISSN, no OpenAlex id and no route. Add a route or an ISSN.</Alert>}
      {d.routes.length === 0 ? <p className={classes.muted}>No routes.</p> : (
        <div className={classes.tableWrap}><table className={classes.table}>
          <thead><tr><th>Layer</th><th>Status</th><th>Origin</th><th>Config</th><th>Last ok</th><th>Last error</th><th /></tr></thead>
          <tbody>{d.routes.map((r) => (
            <tr key={r.id}>
              <td>{r.layer}</td><td>{r.status}<OptOut value={r.optOut} /></td><td>{r.origin}</td>
              <td><KeyValues o={r.config} /></td><td>{when(r.lastOk)}</td><td>{r.lastError ?? ''}</td>
              <td><RouteActions sourceId={id} route={r} onDone={onDone} onError={onError} /></td>
            </tr>))}</tbody>
        </table></div>
      )}
      <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
        <NativeSelect label="Layer" value={layer} onChange={(e) => setLayer(e.target.value)} data={ROUTE_LAYERS} />
        <Textarea label="Config (JSON)" value={config} onChange={(e) => setConfig(e.target.value)} autosize minRows={1} w={360}
          description={`e.g. ${CONFIG_EXAMPLE[layer]}`} />
        <Button loading={add.isPending} onClick={submit}>Add route</Button>
      </div>
      {problem && <Alert color="red">{problem}</Alert>}
      {note && <Alert>{note}</Alert>}
    </Section>
  );
}

/** What a discovery outcome means, in words. */
const OUTCOMES: Record<FeedDiscoveryOutcome, string> = {
  ROUTE_ADDED: 'a feed that belongs to the journal was added as a route',
  NO_FEED: 'no feed found',
  NONE_BELONGS: 'feeds found, none belongs to this journal',
  UNCONFIRMED: 'feeds found, none with evidence that it belongs (or the journal has that route already): add one by hand if it is the journal’s',
  REFUSED: 'the site refuses to be read (robots.txt, search=no, an excluded or not public host)',
  NO_HOMEPAGE: 'no homepage: discovery needs one (set the homepage, or look the site up)',
};
const pct = (x: number) => `${Math.round(x * 100)}%`;
const belongsText = (b?: string) => (b === 'YES' ? 'belongs ✓' : b === 'NO' ? 'belongs ✗' : 'no evidence');
/** Two feed URLs are the same route when they differ only in case of scheme and host or a trailing slash. */
const sameUrl = (a: string, b: string) => {
  const norm = (u: string) => u.trim().replace(/\/+$/, '').replace(/^[a-z]+:\/\/[^/]+/i, (m) => m.toLowerCase());
  return norm(a) === norm(b);
};

function CandidateFeed({ f, d, onAdded, onError }: {
  f: LookupFeed; d: AdminSourceDetail; onAdded: (id: number) => void; onError: (e: unknown) => void;
}) {
  const id = d.source.id;
  const belongs = f.belongs[String(id)];
  const add = useMutation({ mutationFn: () => addAdminRoute(id, 'FEED', { url: f.url }), onSuccess: ({ id: r }) => onAdded(r), onError });
  const readable = !!f.format && !f.problem && f.items > 0;
  const has = d.routes.some((r) => r.layer === 'FEED' && typeof r.config.url === 'string' && sameUrl(r.config.url, f.url));
  return (
    <li>
      {f.recommended ? '★ ' : ''}<SafeUrl value={f.url} /> <span className={classes.chip}>{f.origin}</span>
      {f.format && <div className={classes.muted}>{`${f.format} · ${f.items} items · DOIs ${pct(f.doiShare)} · abstracts ${pct(f.abstractShare)}${f.newest ? ` · newest ${f.newest}` : ''}`}</div>}
      {f.multiJournal && <div className={classes.muted}>items of several journals (publisher feed)</div>}
      {readable && <div className={classes.muted}>{belongsText(belongs)}</div>}
      {f.problem && <div className={classes.flagRed}>{f.problem}</div>}
      {readable && belongs !== 'NO' && !f.multiJournal && (
        <Button size="xs" loading={add.isPending} disabled={has || add.isSuccess} onClick={() => add.mutate()}>Add as feed route</Button>
      )}
    </li>
  );
}

/** The journal's last feed discovery (DISCOVER_FEEDS) with its candidates, and "Discover now". */
function FeedDiscoverySection({ d }: { d: AdminSourceDetail }) {
  const id = d.source.id;
  const client = useQueryClient();
  const [problem, setProblem] = useState<string | null>(null);
  const [note, setNote] = useState<string | null>(null);
  const onError = (e: unknown) => { setNote(null); setProblem(errMessage(e)); };
  const discover = useMutation({
    mutationFn: () => discoverAdminFeeds(id),
    onSuccess: () => { setProblem(null); setNote('Feed discovery is queued; it runs for a followed journal without a feed route. Reload the page later for the outcome.'); },
    onError,
  });
  const f = d.feedDiscovery;
  return (
    <Section title="Feed discovery">
      {f ? <p>{when(f.runAt)}: {OUTCOMES[f.outcome] ?? f.outcome}.</p> : <p className={classes.muted}>Not run yet.</p>}
      {f && f.candidates.length > 0 && (
        <ul>{f.candidates.map((c) => (
          <CandidateFeed key={c.url} f={c} d={d} onError={onError}
            onAdded={(r) => { setProblem(null); setNote(`Route ${r} added (pending: the indexer checks it).`); client.invalidateQueries({ queryKey: ['admin', 'source', String(id)] }); }} />
        ))}</ul>
      )}
      <div className={classes.actions}>
        <Button variant="outline" loading={discover.isPending} onClick={() => discover.mutate()}>Discover now</Button>
      </div>
      {problem && <Alert color="red">{problem}</Alert>}
      {note && <Alert>{note}</Alert>}
    </Section>
  );
}

function DisciplinesSection({ d, patch }: { d: AdminSourceDetail; patch: (p: AdminPatch) => void }) {
  const vocab = useDisciplines();
  const [chosen, setChosen] = useState<string[]>(d.disciplines);
  const options = (vocab.data ?? []).filter((x) => !x.replacedBy).sort((a, b) => a.sortOrder - b.sortOrder);
  return (
    <Section title="Disciplines">
      <p>Set by {d.disciplineSetBy}{d.disciplineSource ? ` (${d.disciplineSource})` : ''}.</p>
      <Checkbox.Group value={chosen} onChange={setChosen} aria-label="Disciplines">
        {options.map((o) => <Checkbox key={o.code} value={o.code} label={o.label} mb={4} />)}
      </Checkbox.Group>
      <div className={classes.actions}>
        <Button onClick={() => patch({ disciplines: chosen })}>Save override</Button>
        <Button variant="outline" onClick={() => patch({ releaseDisciplines: true })}>Release to derived</Button>
      </div>
    </Section>
  );
}

const PIN_LEVELS: AdminLevel[] = ['TAXONOMIC', 'SPECIES', 'BROAD', 'NONE'];

/** Pins the level, which the nightly measurement then leaves alone, or gives it back to the measurement. */
function LevelSection({ d, patch }: { d: AdminSourceDetail; patch: (p: AdminPatch) => void }) {
  const s = d.source;
  const [chosen, setChosen] = useState<AdminLevel>(s.level ?? 'SPECIES');
  const pinned = s.levelSetBy === 'ADMIN';
  return (
    <Section title="Level">
      <p>{pinned ? 'Pinned by an admin: the measurement leaves it alone.' : 'Measured; the nightly measurement may change it.'}</p>
      <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
        <NativeSelect label="Pin level" value={chosen} onChange={(e) => setChosen(e.target.value as AdminLevel)}
          data={PIN_LEVELS.map((l) => ({ value: l, label: levelLabel(l) }))} />
        <Button onClick={() => patch({ level: chosen })}>Pin</Button>
        <Button variant="outline" disabled={!pinned} onClick={() => patch({ releaseLevel: true })}>Release pin</Button>
      </div>
    </Section>
  );
}

const ORIGIN_WORDS: Record<string, string> = {
  ADMIN: 'added by an admin', RULE: 'added by a rule', DOMAIN: 'follows the journal’s website', ZOBODAT: 'added by the ZOBODAT job',
};

/**
 * The collections the journal is in, with the origin of each membership. A website collection follows the journal's
 * homepage and is not edited by hand; a curated one can be left, and the journal added to another. Removing a member
 * a rule or the ZOBODAT job added excludes it from them.
 */
function CollectionsSection({ d }: { d: AdminSourceDetail }) {
  const id = d.source.id;
  const client = useQueryClient();
  const [chosen, setChosen] = useState('');
  const [problem, setProblem] = useState<string | null>(null);
  const curated = useQuery({ queryKey: ['admin', 'collections', 'CURATED'], queryFn: () => listAdminCollections('CURATED') });
  const refresh = () => {
    setProblem(null);
    client.invalidateQueries({ queryKey: ['admin', 'source', String(id)] });
    client.invalidateQueries({ queryKey: ['admin', 'collection'] });
    client.invalidateQueries({ queryKey: ['admin', 'collections'] });
  };
  const add = useMutation({ mutationFn: (slug: string) => addAdminCollectionMember(slug, id), onSuccess: () => { setChosen(''); refresh(); }, onError: (e) => setProblem(errMessage(e)) });
  const remove = useMutation({ mutationFn: (slug: string) => removeAdminCollectionMember(slug, id), onSuccess: refresh, onError: (e) => setProblem(errMessage(e)) });
  const mine = d.collections ?? [];
  const options = (curated.data ?? []).filter((c) => !mine.some((m) => m.slug === c.slug));
  return (
    <section className={classes.section} aria-label="Collections">
      <h2>Collections</h2>
      {mine.length === 0 ? <p className={classes.muted}>In no collection.</p> : (
        <ul>{mine.map((c) => (
          <li key={c.slug} className={classes.actions}>
            <Link to={`/admin/collections?open=${encodeURIComponent(c.slug)}`}>{c.title}</Link>
            <span className={classes.muted}>{c.kind === 'DOMAIN' ? 'website' : 'curated'}, {ORIGIN_WORDS[c.origin ?? ''] ?? c.origin?.toLowerCase() ?? 'member'}</span>
            {c.kind === 'CURATED' && (
              <ConfirmButton size="xs" variant="subtle" color="red" confirmLabel="Yes, remove" loading={remove.isPending && remove.variables === c.slug}
                onConfirm={() => remove.mutate(c.slug)}
                question={<>Remove this journal from {c.title}? A member that a rule or the ZOBODAT job added is excluded. It will not be re-added automatically.</>}>
                Remove from {c.title}
              </ConfirmButton>
            )}
          </li>
        ))}</ul>
      )}
      {options.length > 0 && (
        <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
          <NativeSelect label="Add to a collection" value={chosen} onChange={(e) => setChosen(e.target.value)}
            data={[{ value: '', label: 'Choose a collection' }, ...options.map((c) => ({ value: c.slug, label: c.title }))]} />
          <Button loading={add.isPending} disabled={chosen === ''} onClick={() => add.mutate(chosen)}>Add to collection</Button>
        </div>
      )}
      {problem && <Alert color="red">{problem}</Alert>}
    </section>
  );
}

/**
 * The ZOBODAT series mapped to the journal, with a link to each on zobodat.at (for the admin to open, Garrulus does not
 * call it from here) and the years of the volumes read. "Move" re-points a series to another journal (its route and the
 * ZOBODAT membership go along); "Detach" frees it and pauses its route. Both are the admin's decision and stay: the weekly
 * series job does not map the series again, a detached one is not even read; "Release" gives it back to the job's rules.
 */
function ZobodatSection({ d }: { d: AdminSourceDetail }) {
  const id = d.source.id;
  const client = useQueryClient();
  const [target, setTarget] = useState('');
  const [problem, setProblem] = useState<string | null>(null);
  const change = useMutation({
    mutationFn: (c: Parameters<typeof changeAdminZobodatSeries>[1]) => changeAdminZobodatSeries(id, c),
    onSuccess: () => {
      setProblem(null); setTarget('');
      client.invalidateQueries({ queryKey: ['admin', 'source'] });
      client.invalidateQueries({ queryKey: ['admin', 'collection'] });
      client.invalidateQueries({ queryKey: ['admin', 'collections'] });
    },
    onError: (e) => setProblem(errMessage(e)),
  });
  const list = d.zobodatSeries ?? [];
  if (list.length === 0) return null;
  const targetId = /^\d+$/.test(target.trim()) ? Number(target.trim()) : null;
  return (
    <section className={classes.section} aria-label="ZOBODAT">
      <h2>ZOBODAT</h2>
      <ul>{list.map((z) => (
        <li key={z.seriesId}>
          <a href={z.url} target="_blank" rel="noreferrer noopener">Series {z.seriesId}</a>: {z.title}
          <div className={classes.muted}>
            {z.volumes} {z.volumes === 1 ? 'volume' : 'volumes'}{z.years.length > 0 ? `, years ${z.years.join(', ')}` : ''}
            {z.outcome ? `, found by ${z.outcome}` : ''}{z.ceaseProposed ? ', no volume since the first year' : ''}
            {z.error ? `, last read failed: ${z.error}` : ''}
            {z.adminSet ? ', fixed here by an admin' : ''}
          </div>
          <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
            <TextInput label="Move to journal (id)" value={target} w={200} onChange={(e) => setTarget(e.target.value)} />
            {targetId === null ? <Button variant="outline" disabled>Move series…</Button> : (
              <ConfirmButton variant="outline" confirmLabel="Yes, move" loading={change.isPending}
                onConfirm={() => change.mutate({ seriesId: z.seriesId, action: 'MOVE', targetId })}
                question={<>Move series {z.seriesId} with its route and its ZOBODAT membership to journal {targetId}? The weekly job will keep it there, whatever its ISSN says.</>}>
                Move series…
              </ConfirmButton>
            )}
            <ConfirmButton variant="outline" color="red" confirmLabel="Yes, detach" loading={change.isPending}
              onConfirm={() => change.mutate({ seriesId: z.seriesId, action: 'DETACH' })}
              question={<>Detach series {z.seriesId}? Its route is paused and the weekly job will not map or read the series again until you release it. The journal and its works stay; it leaves the ZOBODAT collection (and is not added again) when no other series is mapped to it.</>}>
              Detach series…
            </ConfirmButton>
            {z.adminSet && (
              <Button variant="subtle" loading={change.isPending} onClick={() => change.mutate({ seriesId: z.seriesId, action: 'RESET' })}>
                Release series
              </Button>
            )}
          </div>
        </li>
      ))}</ul>
      {problem && <Alert color="red">{problem}</Alert>}
    </section>
  );
}

function StatusSection({ d, patch, busy }: { d: AdminSourceDetail; patch: (p: AdminPatch) => void; busy: boolean }) {
  const s = d.source;
  const [reason, setReason] = useState('');
  const [year, setYear] = useState('');
  const yearNum = year.trim() === '' ? undefined : Number(year);
  const yearBad = yearProblem(yearNum);
  const ceased = s.publicationStatus === 'CEASED';
  return (
    <Section title="Publication status">
      <p>{ceased ? `Ceased${d.lastIssueYear ? `, last issue ${d.lastIssueYear}` : ''}${d.ceasedReason ? `: ${reasonLabel(d.ceasedReason).toLowerCase()}` : ''}` : 'Active'}.
        {d.continuedBy && <> Continued as <Link to={`/admin/journals/${d.continuedBy.id}`}>{d.continuedBy.title}</Link>.</>}</p>
      {s.dormant && (
        <div>
          <p>Marked dormant since {when(d.dormantSince)}.</p>
          {d.dormantEvidence && <KeyValues o={d.dormantEvidence} />}
          <Button variant="outline" onClick={() => patch({ dismissDormant: true })}>Dismiss dormant</Button>
        </div>
      )}
      {s.revival && <p>Signs of life since it ceased: check the signals, then reactivate if they hold.</p>}
      {ceased ? (
        <Button loading={busy} onClick={() => patch({ publicationStatus: 'ACTIVE' })}>Reactivate</Button>
      ) : (
        <div>
          <NativeSelect label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} required w={280}
            data={[{ value: '', label: 'Choose a reason' }, ...CEASED_REASONS]} />
          <TextInput label="Last issue year" value={year} onChange={(e) => setYear(e.target.value)} inputMode="numeric"
            error={yearBad ? `A year from ${MIN_YEAR} to this year` : undefined} w={220} />
          <p className={classes.muted}>A journal that goes on under another title or in another journal: use "Continued by…" below.</p>
          <div className={classes.actions}>
            <ConfirmButton question={`Mark ${s.title} as ceased?`} confirmLabel="Yes, cease" color="red" loading={busy}
              disabled={reason === '' || yearBad}
              onConfirm={() => patch({ publicationStatus: 'CEASED', ceasedReason: reason, lastIssueYear: yearNum })}>
              Cease
            </ConfirmButton>
          </div>
        </div>
      )}
    </Section>
  );
}

/** The journal's homepage as a link with an edit form, and its ISSNs with add and remove: the admin's values are kept by the seeding. */
function IdentitySection({ d, patch, busy }: { d: AdminSourceDetail; patch: (p: AdminPatch) => void; busy: boolean }) {
  const s = d.source;
  const [editing, setEditing] = useState(false);
  const [url, setUrl] = useState(s.homepage ?? '');
  const [issn, setIssn] = useState('');
  return (
    <Section title="Homepage and ISSNs">
      {!editing ? (
        <div className={classes.actions}>
          <span>{s.homepage ? <SafeUrl value={s.homepage} asLink /> : <span className={classes.muted}>No homepage</span>}</span>
          <Button size="xs" variant="outline" onClick={() => { setUrl(s.homepage ?? ''); setEditing(true); }}>Edit homepage</Button>
        </div>
      ) : (
        <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
          <TextInput label="Homepage" placeholder="https://…" value={url} onChange={(e) => setUrl(e.target.value)} maxLength={2000} w={520} />
          <Button loading={busy} disabled={url.trim() === (s.homepage ?? '')}
            onClick={() => { patch({ homepage: url.trim() === '' ? null : url.trim() }); setEditing(false); }}>Save homepage</Button>
          <Button variant="subtle" onClick={() => setEditing(false)}>Cancel</Button>
        </div>
      )}
      <p className={classes.muted}>A public http(s) address. What you set here is kept by the monthly seeding; empty it to have none.</p>
      <ul>
        {s.issns.map((i) => (
          <li key={i} className={classes.actions}>
            <span>{i}{i === s.issnL ? ' (ISSN-L)' : ''}</span>
            <ConfirmButton size="xs" variant="subtle" color="red" question={`Remove ${i}?`} confirmLabel="Yes, remove" loading={busy}
              onConfirm={() => patch({ removeIssns: [i] })}>
              Remove {i}
            </ConfirmButton>
          </li>
        ))}
        {s.issns.length === 0 && <li className={classes.muted}>No ISSN.</li>}
      </ul>
      <div className={classes.actions} style={{ alignItems: 'flex-end' }}>
        <TextInput label="Add an ISSN" placeholder="0253-116X" value={issn} onChange={(e) => setIssn(e.target.value)} w={160} />
        <Button loading={busy} disabled={issn.trim() === ''} onClick={() => { patch({ addIssns: [issn.trim()] }); setIssn(''); }}>Add ISSN</Button>
      </div>
      <p className={classes.muted}>A new ISSN queues the journal's identification again (Crossref, OpenAlex, DOAJ).</p>
    </Section>
  );
}

/** The journal's title, with a rename form: an admin's title is kept by the monthly seeding. */
function Title({ title, save, busy }: { title: string; save: (t: string) => void; busy: boolean }) {
  const [editing, setEditing] = useState(false);
  const [value, setValue] = useState(title);
  if (!editing) {
    return (
      <div className={classes.actions}>
        <h1 className={styles.pageTitle} style={{ margin: 0 }}>{title}</h1>
        <Button size="xs" variant="outline" onClick={() => { setValue(title); setEditing(true); }}>Rename</Button>
      </div>
    );
  }
  const trimmed = value.trim();
  return (
    <div className={classes.actions}>
      <TextInput label="Title" value={value} onChange={(e) => setValue(e.target.value)} maxLength={500} w={520} />
      <Button loading={busy} disabled={trimmed === '' || trimmed === title} onClick={() => { save(trimmed); setEditing(false); }}>Save title</Button>
      <Button variant="subtle" onClick={() => setEditing(false)}>Cancel</Button>
    </div>
  );
}

/** A numeric search that finds no journal: unknown, or merged away (then the survivor is named). */
function noSuchJournal(id: number, e: unknown): ReactNode {
  const into = e instanceof ApiError ? (e.body as { mergedInto?: number } | undefined)?.mergedInto : undefined;
  return into !== undefined
    ? <>Journal {id} was merged into <Link to={`/admin/journals/${into}`}>{`journal ${into}`}</Link>.</>
    : `No journal with id ${id}: it does not exist, or was merged away.`;
}

/**
 * "Merge or successor": a journal by id or a search, then either the merge confirmation with both journals side by side
 * or "Continued by…" (this journal ceased, the other one goes on; "Change successor…" once it has ceased).
 */
function MergeSection({ d }: { d: AdminSourceDetail }) {
  const s = d.source;
  const [text, setText] = useState('');
  const [target, setTarget] = useState<AdminSource | null>(null);
  const [sides, setSides] = useState<{ from: MergeSide; into: MergeSide } | null>(null);
  const [continued, setContinued] = useState(false);
  const ceased = s.publicationStatus === 'CEASED';
  const t = text.trim();
  const byId = /^\d+$/.test(t) ? Number(t) : null;
  const found = useQuery({ queryKey: ['admin', 'merge-target', t], enabled: t.length >= 3 && byId === null,
    queryFn: () => listAdminSources({ q: t, limit: 8 }) });
  const withId = useQuery({ queryKey: ['admin', 'source', t], enabled: byId !== null, retry: false,
    queryFn: () => getAdminSource(t) });
  const options = (byId !== null ? (withId.data ? [withId.data.source] : []) : found.data?.items ?? []).filter((x) => x.id !== s.id);
  const open = () => { if (target) setSides({ from: sideOfSource(s), into: sideOfSource(target) }); };
  return (
    <Section title="Merge or successor">
      <p className={classes.muted}>
        Merge: for a journal that Garrulus holds twice. This journal is removed and its works, routes and follows move to the one you
        choose. Continued by: this journal ceased and goes on under the one you choose (a new title, or merged into it); both stay.
      </p>
      <TextInput label="Journal to merge into, or the successor (id or title)" value={text} w={420}
        onChange={(e) => { setText(e.target.value); setTarget(null); }} />
      {options.length > 0 && (
        <fieldset style={{ border: 0, padding: 0, margin: '8px 0' }}>
          <legend>The other journal</legend>
          {options.map((o) => (
            <label key={o.id} style={{ display: 'block' }}>
              <input type="radio" name="merge-target" checked={target?.id === o.id} onChange={() => setTarget(o)} />{' '}
              {o.title} <span className={classes.muted}>(id {o.id}, {tierWord(o.tier)}{o.issns.length ? `, ${o.issns.join(' ')}` : ''})</span>
            </label>
          ))}
        </fieldset>
      )}
      {byId !== null && withId.isError && <p className={classes.muted}>{noSuchJournal(byId, withId.error)}</p>}
      {byId === s.id && <p className={classes.muted}>That is this journal.</p>}
      {t.length >= 3 && byId === null && found.data && options.length === 0 && <p className={classes.muted}>No journal found.</p>}
      <div className={classes.actions}>
        <Button variant="outline" disabled={!target} onClick={open}>Merge…</Button>
        <Button variant="outline" disabled={!target} onClick={() => setContinued(true)}>
          {ceased ? 'Change successor…' : 'Continued by…'}
        </Button>
      </div>
      {continued && target && (
        <SuccessorDialog old={s} successor={target} reason={d.ceasedReason} lastIssueYear={d.lastIssueYear}
          onClose={() => setContinued(false)} />
      )}
      {sides && (
        <MergeDialog from={sides.from} into={sides.into} onClose={() => setSides(null)}
          onSwap={() => setSides({ from: sides.into, into: sides.from })} />
      )}
    </Section>
  );
}

export function AdminJournalPage() {
  const { id = '' } = useParams();
  // keyed by the id: messages, half-filled forms and open questions of one journal never carry over to the next
  return <AdminJournalView key={id} id={id} />;
}

function AdminJournalView({ id }: { id: string }) {
  const client = useQueryClient();
  const key = ['admin', 'source', id];
  const q = useQuery({ queryKey: key, queryFn: () => getAdminSource(id), retry: retryUnlessNotFound });
  const [problem, setProblem] = useState<ReactNode>(null);
  const [note, setNote] = useState<string | null>(null);
  const patchM = useMutation({
    mutationFn: (p: AdminPatch) => patchAdminSource(Number(id), p),
    onSuccess: () => { setProblem(null); client.invalidateQueries({ queryKey: key }); client.invalidateQueries({ queryKey: ['admin', 'sources'] }); },
    onError: (e) => {
      const held = e instanceof ApiError && e.status === 409 ? e.body as { sourceId?: number; title?: string } | undefined : undefined;
      setProblem(held?.sourceId
        ? <>This ISSN is already held by <Link to={`/admin/journals/${held.sourceId}`}>{held.title ?? `journal ${held.sourceId}`}</Link>.</>
        : errMessage(e));
    },
  });
  const sampleM = useMutation({ mutationFn: () => sampleAdminSource(Number(id)), onSuccess: () => { setProblem(null); setNote('A new sample is queued.'); }, onError: (e) => setProblem(errMessage(e)) });
  usePageTitle(q.data?.source.title ? `Admin: ${q.data.source.title}` : 'Admin: journal');
  const mergedInto = q.error instanceof ApiError && q.error.status === 404 ? (q.error.body as { mergedInto?: number } | undefined)?.mergedInto : undefined;
  if (mergedInto !== undefined) {
    return (
      <div>
        <p><Link to="/admin/journals">All journals</Link></p>
        <h1 className={styles.pageTitle}>Merged journal</h1>
        <p>This journal (id {id}) was merged into <Link to={`/admin/journals/${mergedInto}`}>{`journal ${mergedInto}`}</Link>.</p>
      </div>
    );
  }
  if (q.isError && (q.error as { status?: number }).status === 404) return <NotFound title="No such journal">There is no journal with this id.</NotFound>;
  const d = q.data;
  const s = d?.source;
  const patch = (p: AdminPatch) => patchM.mutate(p);
  return (
    <QueryState query={q}>
      {d && s && (
        <div>
          <p>
            <Link to="/admin/journals">All journals</Link>{' · '}
            {s.tier === 'FOLLOWED' && s.active
              ? <Link to={`/source/${s.id}`}>Public page: its works, with filters</Link>
              : <span className={classes.muted}>No public page: only an active followed journal has one</span>}
          </p>
          <Title key={s.title} title={s.title} save={(t) => patch({ title: t })} busy={patchM.isPending} />
          <p>
            {[s.issns.join(', '), s.publisher, s.country && `${countryName(s.country)} (${s.country})`].filter(Boolean).join(' · ')}<br />
            Tier {tierLabel(s.tier)}{s.active ? '' : ' (inactive)'} · status {s.publicationStatus} · origin {s.origin}
            {s.candidateScore != null && ` · score ${s.candidateScore.toFixed(2)}`}
          </p>
          {d.aliases && d.aliases.length > 0 && (
            <p>
              OpenAlex aliases:{' '}
              {d.aliases.map((a, i) => (
                <span key={a}>{i > 0 && ', '}<a href={`https://openalex.org/${encodeURIComponent(a)}`} target="_blank" rel="noreferrer">{a}</a></span>
              ))}
              . Their works are harvested under this journal.
            </p>
          )}
          <p>{flagsOf(s).map((f) => <span key={f.t} className={f.red ? classes.flagRed : classes.flag}>{f.t}</span>)}</p>
          <p>
            Level: {levelFigures(s)} <PinnedBadge s={s} />{s.levelMeasuredAt && s.level ? ` · measured ${when(s.levelMeasuredAt)}` : ''}
          </p>
          {s.proposal && <p>Proposal: {proposalWords(s.proposal)}. Nothing is applied until you act below.</p>}
          <div className={classes.actions}>
            {/* only the actions that change something: Follow also reactivates an inactive followed journal */}
            {!(s.tier === 'FOLLOWED' && s.active) && (
              <Button loading={patchM.isPending} onClick={() => patch({ tier: 'FOLLOWED', active: true })}>Follow</Button>
            )}
            {s.tier !== 'CANDIDATE' && (
              <ConfirmButton variant="outline" question="Stop following this journal? A candidate is sampled but not harvested." confirmLabel="Yes, make candidate"
                loading={patchM.isPending} onConfirm={() => patch({ tier: 'CANDIDATE' })}>Make candidate</ConfirmButton>
            )}
            {s.tier !== 'EXCLUDED' && (
              <ConfirmButton question="Exclude this journal? An excluded journal is neither sampled nor harvested." confirmLabel="Yes, exclude" color="red"
                loading={patchM.isPending} onConfirm={() => patch({ tier: 'EXCLUDED' })}>Exclude</ConfirmButton>
            )}
            <Button variant="outline" loading={sampleM.isPending} onClick={() => sampleM.mutate()}>Sample now</Button>
          </div>
          {problem && <Alert color="red">{problem}</Alert>}
          {note && <Alert>{note}</Alert>}

          <Section title="Signals">
            {d.signals.length === 0 ? <p className={classes.muted}>None.</p> : (
              <ul>{d.signals.map((g, i) => <li key={i}>{g.origin}, first seen {when(g.firstSeen)}, last seen {when(g.lastSeen)}<KeyValues o={g.detail} /></li>)}</ul>
            )}
            {d.registrations.length > 0 && (
              <>
                <h3>Registrations</h3>
                <ul>{d.registrations.map((r) => <li key={r.id}>{r.kind} {r.input} ({r.state}){r.userDisplayName ? `, by ${r.userDisplayName}` : ''}{r.note ? `: ${r.note}` : ''}</li>)}</ul>
              </>
            )}
          </Section>
          <Section title="Samples">
            {d.samples.length === 0 ? <p className={classes.muted}>No sample yet.</p> : <ul>{d.samples.map((x, i) => <SampleLine key={i} s={x} />)}</ul>}
          </Section>
          <IdentitySection key={`${s.homepage ?? ''}|${s.issns.join()}`} d={d} patch={patch} busy={patchM.isPending} />
          <RoutesSection d={d} />
          <FeedDiscoverySection d={d} />
          <LevelSection key={`${s.level ?? ''}|${s.levelSetBy ?? ''}`} d={d} patch={patch} />
          <DisciplinesSection key={d.disciplines.join()} d={d} patch={patch} />
          <CollectionsSection d={d} />
          <ZobodatSection d={d} />
          <StatusSection key={s.publicationStatus} d={d} patch={patch} busy={patchM.isPending} />
          <MergeSection key={s.id} d={d} />
        </div>
      )}
    </QueryState>
  );
}
