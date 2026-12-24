import { useEffect, useState } from 'react';
import { Alert, Button, Group, Modal, NativeSelect, TextInput } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  LICENCE_CODES, confirmLicencePage, getLicencePageRead, licencePageEvents, readLicencePage, removeLicencePage,
  saveLicencePage, type LicencePage,
} from '../../api';
import classes from './admin.module.css';
import { GIVE_UP_MS, POLL_MS } from './AdminLookupPage';
import { QueryState, SafeUrl, errMessage } from './adminUi';

/** A page URL as the server keys it: lower case, without scheme, query, fragment and trailing slashes. */
export function pageKey(url: string): string {
  let u = url.trim().toLowerCase().replace(/^[a-z]+:\/\//, '');
  const cut = [u.indexOf('?'), u.indexOf('#')].filter((i) => i >= 0);
  if (cut.length) u = u.slice(0, Math.min(...cut));
  return u.replace(/\/+$/, '');
}

export interface DiffWord { word: string; kind: 'same' | 'added' | 'removed' }

/** The words of `before` and `after`, those only in `before` removed and those only in `after` added (longest common subsequence). */
export function wordDiff(before: string, after: string): DiffWord[] {
  const a = before.split(/\s+/).filter(Boolean);
  const b = after.split(/\s+/).filter(Boolean);
  if (a.length * b.length > 4_000_000) {
    return [...a.map((word) => ({ word, kind: 'removed' as const })), ...b.map((word) => ({ word, kind: 'added' as const }))];
  }
  // lcs[i][j]: the common words of a[i..] and b[j..]
  const lcs = Array.from({ length: a.length + 1 }, () => new Array<number>(b.length + 1).fill(0));
  for (let i = a.length - 1; i >= 0; i--) {
    for (let j = b.length - 1; j >= 0; j--) {
      lcs[i][j] = a[i] === b[j] ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
    }
  }
  const out: DiffWord[] = [];
  let i = 0;
  let j = 0;
  while (i < a.length && j < b.length) {
    if (a[i] === b[j]) {
      out.push({ word: a[i], kind: 'same' });
      i++;
      j++;
    } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
      out.push({ word: a[i++], kind: 'removed' });
    } else {
      out.push({ word: b[j++], kind: 'added' });
    }
  }
  while (i < a.length) out.push({ word: a[i++], kind: 'removed' });
  while (j < b.length) out.push({ word: b[j++], kind: 'added' });
  return out;
}

function Diff({ before, after }: { before: string; after: string }) {
  return (
    <p className={classes.policyText}>
      {wordDiff(before, after).map((w, i) => {
        const sep = i === 0 ? '' : ' ';
        if (w.kind === 'removed') return <span key={i}>{sep}<del>{w.word}</del></span>;
        if (w.kind === 'added') return <span key={i}>{sep}<ins>{w.word}</ins></span>;
        return <span key={i}>{sep}{w.word}</span>;
      })}
    </p>
  );
}

function useInvalidate() {
  const client = useQueryClient();
  return () => {
    client.invalidateQueries({ queryKey: ['admin', 'licence-pages'] });
    client.invalidateQueries({ queryKey: ['admin', 'licences'] });
  };
}

/**
 * Maps a page (`url`: the deposited licence value) or edits a mapped one (`page`): the indexer reads the page, the
 * admin reads the policy text it found, picks a code and saves; the text becomes the confirmed policy. Saving needs a
 * finished read. The read is polled every `pollMs` for up to 3 minutes.
 */
export function LicencePageDialog({ url, page, onClose, pollMs = POLL_MS }: {
  url?: string | null; page?: LicencePage | null; onClose: () => void; pollMs?: number;
}) {
  const invalidate = useInvalidate();
  const [deposited, setDeposited] = useState(page ? page.readUrl : url ?? '');
  const [readFrom, setReadFrom] = useState(page ? page.readUrl : url ?? '');
  const [readFromTouched, setReadFromTouched] = useState(Boolean(page));
  const [selector, setSelector] = useState(page?.selector ?? '');
  const [code, setCode] = useState(page?.code ?? '');
  const [note, setNote] = useState(page?.note ?? '');
  const [readId, setReadId] = useState<number | null>(null);
  const [since, setSince] = useState(0);
  const [gaveUp, setGaveUp] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  const start = useMutation({
    mutationFn: () => readLicencePage(readFrom.trim(), selector.trim() || null),
    onSuccess: (r) => {
      setProblem(null);
      setGaveUp(false);
      setSince(Date.now());
      setReadId(r.id);
    },
    onError: (e) => setProblem(errMessage(e)),
  });
  const read = useQuery({
    queryKey: ['admin', 'licence-page-read', readId],
    queryFn: () => getLicencePageRead(readId as number),
    enabled: readId !== null,
    refetchInterval: (q) => {
      const s = q.state.data?.state;
      return (s === undefined || s === 'QUEUED' || s === 'RUNNING') && !gaveUp ? pollMs : false;
    },
  });
  const r = read.data;
  const waiting = readId !== null && (!r || r.state === 'QUEUED' || r.state === 'RUNNING');
  useEffect(() => {
    if (!waiting) return undefined;
    const t = setTimeout(() => setGaveUp(true), Math.max(0, GIVE_UP_MS - (Date.now() - since)));
    return () => clearTimeout(t);
  }, [waiting, since]);

  const key = page ? page.pageKey : pageKey(deposited);
  const save = useMutation({
    mutationFn: () => saveLicencePage({ page: key, code, readId: readId as number, note: note.trim() || null }),
    onSuccess: () => {
      invalidate();
      onClose();
    },
    onError: (e) => setProblem(errMessage(e)),
  });
  const done = r?.state === 'DONE';

  return (
    <Modal opened onClose={onClose} title={page ? `Edit ${page.pageKey}` : 'Map a licence page'} size="xl">
      {!page && (
        <TextInput label="Page (as deposited)" value={deposited} onChange={(e) => {
          setDeposited(e.currentTarget.value);
          if (!readFromTouched) setReadFrom(e.currentTarget.value);
        }} />
      )}
      <TextInput label="Read from" description="The page that shows the policy, when the deposited URL does not"
        value={readFrom} onChange={(e) => {
          setReadFromTouched(true);
          setReadFrom(e.currentTarget.value);
        }} />
      <TextInput label="CSS selector" description="Optional: only when the policy is read wrong without it"
        value={selector} onChange={(e) => setSelector(e.currentTarget.value)} />
      <div className={classes.actions}>
        <Button size="compact-sm" onClick={() => start.mutate()} disabled={!readFrom.trim() || start.isPending || waiting}>
          Read
        </Button>
        {waiting && (gaveUp ? <span>The indexer has not read the page within 3 minutes. Is it running?</span>
          : <span>Waiting for the indexer…</span>)}
      </div>
      {problem && <Alert color="red">{problem}</Alert>}
      {r?.state === 'FAILED' && <Alert color="red">The page could not be read: {r.reason}</Alert>}
      {done && (
        <>
          <p>Read from <SafeUrl value={r.finalUrl ?? r.url} asLink />; page key <span className={classes.mono}>{key}</span></p>
          <blockquote className={classes.policyText}>{r.policyText}</blockquote>
        </>
      )}
      <NativeSelect label="Code" value={code} onChange={(e) => setCode(e.currentTarget.value)}
        data={[{ value: '', label: 'Pick the licence the page grants' }, ...LICENCE_CODES.map((c) => ({ value: c, label: c }))]} />
      <TextInput label="Note" value={note} onChange={(e) => setNote(e.currentTarget.value)} />
      <Group justify="flex-end" mt="md">
        <Button variant="default" onClick={onClose}>Cancel</Button>
        <Button onClick={() => save.mutate()} disabled={!done || !code || !key || save.isPending}>Save</Button>
      </Group>
    </Modal>
  );
}

/**
 * A page a check found changed, without policy or unreachable: the confirmed text beside the one the check read (words
 * removed and added marked); Confirm makes the new text the policy, Change code opens the edit dialog.
 */
export function ReviewDialog({ page, onClose, onEdit }: { page: LicencePage; onClose: () => void; onEdit: () => void }) {
  const invalidate = useInvalidate();
  const [problem, setProblem] = useState<string | null>(null);
  const confirm = useMutation({
    mutationFn: () => confirmLicencePage(page.pageKey),
    onSuccess: () => {
      invalidate();
      onClose();
    },
    onError: (e) => setProblem(errMessage(e)),
  });
  const remove = useRemove(page, onClose, setProblem);
  return (
    <Modal opened onClose={onClose} title={`Review ${page.pageKey}`} size="xl">
      <p>Last check {page.lastCheckAt?.slice(0, 10) ?? ''}: {outcomeWord(page.lastCheckOutcome)}.{' '}
        Read from <SafeUrl value={page.readUrl} asLink /></p>
      {page.lastCheckText ? <Diff before={page.policyText} after={page.lastCheckText} />
        : <p className={classes.muted}>No text was read from the page.</p>}
      {problem && <Alert color="red">{problem}</Alert>}
      <Group justify="flex-end" mt="md">
        <Button variant="default" onClick={onClose}>Close</Button>
        <Button variant="default" color="red" onClick={() => remove.mutate()} disabled={remove.isPending}>Remove</Button>
        <Button variant="default" onClick={onEdit}>Change code</Button>
        <Button onClick={() => confirm.mutate()} disabled={!page.lastCheckText || confirm.isPending}>Confirm</Button>
      </Group>
    </Modal>
  );
}

/** The page's changes, oldest first. */
export function HistoryDialog({ page, onClose }: { page: LicencePage; onClose: () => void }) {
  const q = useQuery({ queryKey: ['admin', 'licence-pages', 'events', page.pageKey], queryFn: () => licencePageEvents(page.pageKey) });
  return (
    <Modal opened onClose={onClose} title={`History of ${page.pageKey}`} size="lg">
      <QueryState query={q}>
        {q.data && (
          <div className={classes.tableWrap}><table className={classes.table}>
            <thead><tr><th>When</th><th>Who</th><th>What</th><th>Code</th><th>Note</th></tr></thead>
            <tbody>{q.data.map((e) => (
              <tr key={e.id}><td>{e.at.slice(0, 16).replace('T', ' ')}</td><td>{e.actor}</td><td>{e.action.toLowerCase()}</td>
                <td>{e.oldCode && e.newCode && e.oldCode !== e.newCode ? `${e.oldCode} → ${e.newCode}` : e.newCode ?? e.oldCode ?? ''}</td>
                <td>{e.note ?? ''}</td></tr>))}</tbody>
          </table></div>
        )}
      </QueryState>
    </Modal>
  );
}

export function useRemove(page: LicencePage, onDone: () => void, onError: (m: string) => void) {
  const invalidate = useInvalidate();
  return useMutation({
    mutationFn: async () => {
      if (!window.confirm(`Remove the mapping of ${page.pageKey}? Its works lose the licence ${page.code}.`)) return false;
      await removeLicencePage(page.pageKey);
      return true;
    },
    onSuccess: (removed) => {
      if (!removed) return;
      invalidate();
      onDone();
    },
    onError: (e) => onError(errMessage(e)),
  });
}

export function outcomeWord(o: LicencePage['lastCheckOutcome']): string {
  switch (o) {
    case 'SAME': return 'same';
    case 'CHANGED': return 'changed';
    case 'NO_POLICY': return 'no policy';
    case 'UNREACHABLE': return 'unreachable';
    case 'BASELINE': return 'baseline';
    default: return 'not checked';
  }
}
