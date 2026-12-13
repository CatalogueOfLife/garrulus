import { useState, type ReactNode } from 'react';
import { Alert, Button, Checkbox, Group, Modal, Radio, SimpleGrid, TextInput } from '@mantine/core';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { ApiError, patchAdminSource, type AdminSource } from '../../api';
import classes from './admin.module.css';
import { errMessage } from './adminUi';
import { tierLabel, tierWord } from '../../ui/tierLabel';

/** The server's bounds for the last issue year (SourceStatusService). */
export const MIN_YEAR = 1800;
export const yearProblem = (n: number | undefined) =>
  n !== undefined && (!Number.isInteger(n) || n < MIN_YEAR || n > new Date().getUTCFullYear());

const FOLLOWED = ['FOLLOWED'];
/** The two reasons that name a successor, in words. */
const REASONS = [
  { value: 'TITLE_CHANGE', label: 'Continued under a new title' },
  { value: 'MERGED', label: 'Merged into another journal' },
];

function Card({ label, s }: { label: string; s: AdminSource }) {
  return (
    <div role="group" aria-label={label} className={classes.section} style={{ marginTop: 0 }}>
      <h3 style={{ margin: 0 }}>{label}</h3>
      <p><Link to={`/admin/journals/${s.id}`}><strong>{s.title}</strong></Link> <span className={classes.muted}>(id {s.id})</span></p>
      <p className={classes.muted} style={{ margin: 0 }}>
        {tierLabel(s.tier)}{s.active ? '' : ' (inactive)'} · {s.publicationStatus} · ISSNs {s.issns.length ? s.issns.join(', ') : 'none'}
      </p>
    </div>
  );
}

/**
 * "Continued by…": marks `old` as CEASED with `successor` as its continuation (PATCH of `old`: status, reason, last issue
 * year, `continuedBy`, and the ISSNs both hold removed from `old`, which the successor keeps), then, when asked, gives the
 * successor `old`'s tier (a second PATCH). Unlike a merge, both journals stay: the old one keeps its title, works and page,
 * which then name the successor. Also changes the successor of a journal that has ceased already.
 */
export function SuccessorDialog({ old, successor, reason: reason0, lastIssueYear, onClose }: {
  old: AdminSource; successor: AdminSource; reason?: string | null; lastIssueYear?: number | null; onClose: () => void;
}) {
  const client = useQueryClient();
  const shared = old.issns.filter((i) => successor.issns.includes(i));
  const [reason, setReason] = useState(reason0 === 'MERGED' ? 'MERGED' : 'TITLE_CHANGE');
  const [year, setYear] = useState(lastIssueYear ? String(lastIssueYear) : '');
  const [remove, setRemove] = useState<string[]>(shared);
  const canPromote = FOLLOWED.includes(old.tier) && !FOLLOWED.includes(successor.tier)
    && successor.active && successor.publicationStatus !== 'CEASED';
  const [promote, setPromote] = useState(canPromote);
  const unharvested = FOLLOWED.includes(old.tier) && !canPromote
    && (!successor.active || successor.publicationStatus === 'CEASED' || !FOLLOWED.includes(successor.tier));
  const yearNum = year.trim() === '' ? undefined : Number(year);
  const yearBad = yearProblem(yearNum);
  const [problem, setProblem] = useState<ReactNode>(null);
  const save = useMutation({
    mutationFn: async () => {
      await patchAdminSource(old.id, {
        publicationStatus: 'CEASED', ceasedReason: reason, lastIssueYear: yearNum, continuedBy: successor.id,
        ...(remove.length ? { removeIssns: remove } : {}),
      });
      if (promote && canPromote) await patchAdminSource(successor.id, { tier: old.tier });
    },
    onSuccess: () => { setProblem(null); client.invalidateQueries({ queryKey: ['admin'] }); onClose(); },
    onError: (e) => setProblem(e instanceof ApiError && e.status === 404
      ? 'One of the journals does not exist any more. Reload the page.' : errMessage(e)),
  });
  return (
    <Modal opened onClose={onClose} title="Continued by another journal" size="lg">
      <SimpleGrid cols={2} spacing="md">
        <Card label="Ceased" s={old} />
        <Card label="Successor" s={successor} />
      </SimpleGrid>
      <Radio.Group label="Reason" value={reason} onChange={setReason} mt="md">
        {REASONS.map((r) => <Radio key={r.value} value={r.value} label={r.label} mt={4} />)}
      </Radio.Group>
      <TextInput label="Last issue year" value={year} onChange={(e) => setYear(e.target.value)} inputMode="numeric" w={220} mt="sm"
        error={yearBad ? `A year from ${MIN_YEAR} to this year` : undefined} />
      {shared.length > 0 && (
        <fieldset style={{ border: 0, padding: 0, margin: '12px 0 0' }}>
          <legend>ISSNs both journals hold: remove them from {old.title}, so that only the successor holds them</legend>
          {shared.map((i) => (
            <Checkbox key={i} label={i} mt={4} checked={remove.includes(i)}
              onChange={(e) => setRemove(e.currentTarget.checked ? [...remove, i] : remove.filter((x) => x !== i))} />
          ))}
        </fieldset>
      )}
      {canPromote && (
        <Checkbox mt="sm" checked={promote} onChange={(e) => setPromote(e.currentTarget.checked)}
          label={`Make the successor ${tierWord(old.tier)} (it is ${tierWord(successor.tier)}, so it is not harvested)`} />
      )}
      {unharvested && (
        <Alert color="orange" mt="sm">
          The successor is {successor.publicationStatus === 'CEASED' ? 'CEASED' : !successor.active ? 'inactive' : tierWord(successor.tier)}: it
          is not harvested. Change that on its page.
        </Alert>
      )}
      <p>
        {old.title} is marked as ceased, its routes are paused and Garrulus harvests nothing more for it. It keeps its title, works
        and page, which then name the successor; its followers get a note in their next digest.
      </p>
      {problem && <Alert color="red" mt="sm">{problem}</Alert>}
      <Group mt="md">
        <Button color="red" loading={save.isPending} disabled={yearBad} onClick={() => save.mutate()}>Mark as continued</Button>
        <Button variant="subtle" onClick={onClose}>Cancel</Button>
      </Group>
    </Modal>
  );
}
