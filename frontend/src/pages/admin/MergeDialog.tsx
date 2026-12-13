import { useState, type ReactNode } from 'react';
import { Alert, Button, Group, Modal, SimpleGrid, Text } from '@mantine/core';
import { useMutation, useQueries, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import {
  ApiError, findAdminDuplicates, getAdminSource, mergeAdminSource, type AdminSource, type DuplicateSource,
} from '../../api';
import classes from './admin.module.css';
import { errMessage } from './adminUi';
import { tierLabel, tierWord } from '../../ui/tierLabel';

/**
 * What the confirmation shows of a journal; `works`, `routes` (by status) and `active` may be unknown: the duplicates
 * list counts works but not routes, the admin list counts routes but not works. The dialog asks for what is missing.
 */
export interface MergeSide {
  id: number; title: string; tier: string; publicationStatus: string; issns: string[];
  openalexId?: string | null; works?: number; routes?: Record<string, number>; active?: boolean;
}
export const sideOfSource = (s: AdminSource): MergeSide => ({
  id: s.id, title: s.title, tier: s.tier, publicationStatus: s.publicationStatus, issns: s.issns, openalexId: s.openalexId,
  routes: s.routes, active: s.active,
});
export const sideOfDuplicate = (s: DuplicateSource): MergeSide => ({
  id: s.id, title: s.title, tier: s.tier, publicationStatus: s.publicationStatus, issns: s.issns, openalexId: s.openalexId, works: s.works,
});

const journalLink = (id: number) => <Link to={`/admin/journals/${id}`}>{`journal ${id}`}</Link>;

/** The server's refusals of a merge, in words; a 409 that names a journal links it. */
export function mergeProblem(e: unknown, from: MergeSide, into: MergeSide): ReactNode {
  if (e instanceof ApiError) {
    const b = (e.body ?? {}) as { error?: string; into?: number; mergedInto?: number };
    if (e.status === 409 && b.into !== undefined) {
      return b.error?.startsWith('the target')
        ? <>{into.title} is itself queued to be merged into {journalLink(b.into)}. Wait until that merge has run, then try again.</>
        : <>A merge of {from.title} is already queued, into {journalLink(b.into)}. It is not changed here.</>;
    }
    if (e.status === 404 && b.mergedInto !== undefined) {
      return <>One of the journals was merged into {journalLink(b.mergedInto)} already. Reload the page.</>;
    }
    if (e.status === 404) return 'One of the journals does not exist any more. Reload the page.';
    if (e.status === 400) return 'The server refused this merge (a journal cannot be merged into itself).';
  }
  return errMessage(e);
}

/** A count that is still being read, could not be read, or is known. */
type Count = number | 'pending' | 'unknown';

/**
 * The works counts when the list the journals came from did not count them: the same-title groups of `duplicates?title=`
 * hold both journals when their titles are alike, which is the usual case of a duplicate. A journal that group does not
 * hold, or a failed read, is "unknown".
 */
function useWorks(sides: MergeSide[]): Map<number, Count> {
  const titles = [...new Set(sides.filter((x) => x.works === undefined).map((x) => x.title))];
  const found = useQueries({
    queries: titles.map((title) => ({
      queryKey: ['admin', 'duplicates', 'title', title], retry: false, queryFn: () => findAdminDuplicates(title),
    })),
  });
  const counts = new Map<number, Count>();
  for (const x of sides) {
    if (x.works !== undefined) { counts.set(x.id, x.works); continue; }
    const hit = found.flatMap((q) => q.data?.flatMap((g) => g.sources) ?? []).find((y) => y.id === x.id);
    counts.set(x.id, hit ? hit.works : found.some((q) => q.isPending) ? 'pending' : 'unknown');
  }
  return counts;
}

/** The routes and the active flag of a journal the list did not carry them for: its admin detail. */
function useFacts(sides: MergeSide[]): Map<number, { routes?: Record<string, number>; active?: boolean; failed: boolean; pending: boolean }> {
  const missing = sides.filter((x) => x.routes === undefined || x.active === undefined);
  const found = useQueries({
    queries: missing.map((x) => ({
      queryKey: ['admin', 'source', String(x.id)], retry: false, queryFn: () => getAdminSource(x.id),
    })),
  });
  const facts = new Map<number, { routes?: Record<string, number>; active?: boolean; failed: boolean; pending: boolean }>();
  for (const x of sides) {
    const q = found[missing.indexOf(x)];
    facts.set(x.id, {
      routes: x.routes ?? q?.data?.source.routes, active: x.active ?? q?.data?.source.active,
      failed: q?.isError ?? false, pending: q?.isPending ?? false,
    });
  }
  return facts;
}

const FOLLOWED = ['FOLLOWED'];
const countText = (c: Count | undefined) => (c === undefined || c === 'pending' ? 'counting…' : c === 'unknown' ? 'unknown' : c);

/** Warnings that never block: the removed journal looks like the better one to keep, or the kept one is not harvested. */
export function mergeWarnings(from: MergeSide, into: MergeSide, intoActive: boolean | undefined): string[] {
  const out: string[] = [];
  // ISSNs only when the kept journal has none at all: print/online pairs of true duplicates carry one each
  const lacks = (from.openalexId && !into.openalexId) || (from.issns.length > 0 && into.issns.length === 0);
  if (lacks) {
    out.push('The removed journal has identifiers the kept one lacks (OpenAlex id / ISSNs). Usually keep the journal with identifiers.');
  }
  if (FOLLOWED.includes(from.tier)) {
    const why = !FOLLOWED.includes(into.tier) ? tierWord(into.tier) : into.publicationStatus === 'CEASED' ? 'CEASED' : intoActive === false ? 'inactive' : null;
    if (why) {
      const fix = FOLLOWED.includes(into.tier) ? 'Activate it or change its status first.' : 'Promote it first.';
      out.push(`The kept journal is ${why}: it will not be harvested or shown publicly. ${fix}`);
    }
  }
  return out;
}

function Card({ label, side, works, routes }: { label: 'Removed' | 'Kept'; side: MergeSide; works?: Count; routes: ReactNode }) {
  const rows: [string, ReactNode][] = [
    ['Tier', tierLabel(side.tier)], ['Status', side.publicationStatus],
    ['ISSNs', side.issns.length ? side.issns.join(', ') : 'none'],
    ['OpenAlex id', side.openalexId ?? 'none'], ['Works', countText(works)], ['Routes', routes],
  ];
  return (
    <div role="group" aria-label={label} className={classes.section} style={{ marginTop: 0 }}>
      <h3 style={{ margin: 0 }}>{label}</h3>
      <p><Link to={`/admin/journals/${side.id}`}><strong>{side.title}</strong></Link> <span className={classes.muted}>(id {side.id})</span></p>
      <dl style={{ margin: 0 }}>
        {rows.map(([k, v]) => <div key={k}><dt className={classes.muted} style={{ display: 'inline' }}>{k}: </dt><dd style={{ display: 'inline', margin: 0 }}>{v}</dd></div>)}
      </dl>
    </div>
  );
}

/**
 * The confirmation of a merge: both journals side by side, what stays and what goes, and that it cannot be undone.
 * `from` is merged into `into` (MERGE_SOURCE in the indexer; its works, routes, follows and ISSNs move to `into`).
 */
export function MergeDialog({ from, into, onSwap, onClose }: {
  from: MergeSide; into: MergeSide; onSwap?: () => void; onClose: () => void;
}) {
  const client = useQueryClient();
  const works = useWorks([from, into]);
  const facts = useFacts([from, into]);
  const routesText = (x: MergeSide) => {
    const f = facts.get(x.id);
    if (f?.routes) return Object.values(f.routes).reduce((a, b) => a + b, 0);
    return f?.failed ? 'unknown' : 'counting…';
  };
  const warnings = mergeWarnings(from, into, facts.get(into.id)?.active);
  const [problem, setProblem] = useState<ReactNode>(null);
  const merge = useMutation({
    mutationFn: () => mergeAdminSource(from.id, into.id),
    onSuccess: () => { setProblem(null); client.invalidateQueries({ queryKey: ['admin'] }); },
    onError: (e) => setProblem(mergeProblem(e, from, into)),
  });
  return (
    <Modal opened onClose={onClose} title="Merge two journals" size="lg">
      <SimpleGrid cols={2} spacing="md">
        <Card label="Removed" side={from} works={works.get(from.id)} routes={routesText(from)} />
        <Card label="Kept" side={into} works={works.get(into.id)} routes={routesText(into)} />
      </SimpleGrid>
      {from.openalexId && into.openalexId && (
        <Alert mt="sm">The removed journal's OpenAlex source becomes an alias: its works are harvested under the kept journal.</Alert>
      )}
      {warnings.map((w) => <Alert key={w} color="orange" mt="sm">{w}</Alert>)}
      <Text mt="md">
        The removed journal's works, routes, follows and registrations move to the kept one, which keeps its own title,
        tier, status and disciplines. The removed journal's address then leads to the kept one.
        <strong> This cannot be undone.</strong>
      </Text>
      {problem && <Alert color="red" mt="sm">{problem}</Alert>}
      {merge.isSuccess ? (
        <>
          <Alert mt="sm">Merge queued (task {merge.data.id}). The indexer runs it shortly; the removed journal's page then names the kept one.</Alert>
          <Group mt="md"><Button onClick={onClose}>Close</Button></Group>
        </>
      ) : (
        <Group mt="md">
          <Button color="red" loading={merge.isPending} onClick={() => merge.mutate()}>Merge journals</Button>
          {onSwap && <Button variant="outline" disabled={merge.isPending} onClick={() => { setProblem(null); onSwap(); }}>Keep {from.title} instead</Button>}
          <Button variant="subtle" onClick={onClose}>Cancel</Button>
        </Group>
      )}
    </Modal>
  );
}
