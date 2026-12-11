import { useEffect, useState } from 'react';
import { Alert, Button, VisuallyHidden } from '@mantine/core';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getAdminServices, testAdminService, type ServiceStatus } from '../../api';
import classes from './admin.module.css';
import { QueryState, errMessage } from './adminUi';

const SLOW_POLL_MS = 30_000;
const FAST_POLL_MS = 3_000;

const STATE_WORD: Record<ServiceStatus['state'], string> = { UP: 'Up', DOWN: 'Down', UNKNOWN: '—' };

/** A compact local time: the clock for today, "Dec 10 07:41" for other days. */
export function timeText(iso: string | null | undefined, now = new Date()): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  const clock = d.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
  if (d.toDateString() === now.toDateString()) return clock;
  return `${d.toLocaleDateString('en', { month: 'short', day: 'numeric' })} ${clock}`;
}

/** How long ago, as in "12m", "1h 37m", "3d"; `now` is the caller's clock reading in ms. */
export function durationText(iso: string | null | undefined, now: number): string {
  if (!iso) return '';
  const s = Math.max(0, Math.floor((now - Date.parse(iso)) / 1000));
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  if (m < 60) return `${m}m`;
  const h = Math.floor(m / 60);
  if (h < 24) return m % 60 === 0 ? `${h}h` : `${h}h ${m % 60}m`;
  return `${Math.floor(h / 24)}d`;
}

/**
 * The services the indexer depends on, down ones first: state, since when (with the duration while down), the last
 * success, when a down service is asked again, and the last error (on a row that is not down, with the time of that
 * failure: history). "Test now" asks the indexer for an immediate test; the row waits for the indexer, showing when
 * the test was requested, until its `testedAt` changes.
 */
export function ServicesSection({ fastPollMs = FAST_POLL_MS, slowPollMs = SLOW_POLL_MS }: {
  fastPollMs?: number; slowPollMs?: number;
}) {
  const client = useQueryClient();
  // Services a test was requested for here, with the `testedAt` they had then: waiting until it changes.
  const [asked, setAsked] = useState<Record<string, string | null>>({});
  const [problem, setProblem] = useState<string | null>(null);
  const isWaiting = (r: ServiceStatus) =>
    r.testRequestedAt != null || (r.id in asked && (r.testedAt ?? null) === asked[r.id]);
  const q = useQuery({
    queryKey: ['admin', 'services'],
    queryFn: getAdminServices,
    refetchInterval: (query) => {
      const rows = query.state.data ?? [];
      return Object.keys(asked).length > 0 || rows.some((r) => r.testRequestedAt != null) ? fastPollMs : slowPollMs;
    },
  });
  // Forget a request once the indexer answered it (testedAt changed and nothing pending).
  useEffect(() => {
    if (!q.data) return;
    const byId = new Map(q.data.map((r) => [r.id, r]));
    // Answered (testedAt changed, nothing pending) or no longer listed.
    const done = Object.keys(asked).filter((id) => {
      const r = byId.get(id);
      return !r || (r.testRequestedAt == null && (r.testedAt ?? null) !== asked[id]);
    });
    if (done.length === 0) return;
    setAsked((a) => {
      const next = { ...a };
      done.forEach((id) => delete next[id]);
      return next;
    });
  }, [q.data, asked]);
  const test = useMutation({
    mutationFn: (r: ServiceStatus) => testAdminService(r.id),
    onMutate: (r) => setAsked((a) => ({ ...a, [r.id]: r.testedAt ?? null })),
    onSuccess: () => { setProblem(null); client.invalidateQueries({ queryKey: ['admin', 'services'] }); },
    onError: (e, r) => {
      setAsked((a) => { const next = { ...a }; delete next[r.id]; return next; });
      setProblem(errMessage(e));
    },
  });
  const now = new Date();
  const nowMs = now.getTime();
  const rowOf = (r: ServiceStatus) => {
    const waiting = isWaiting(r);
    const greyed = !r.inRegister;
    const down = r.state === 'DOWN';
    return [
      <tr key={r.id} data-testid="service-row" data-greyed={greyed ? 'true' : undefined}
        className={`${greyed ? classes.greyed : ''} ${r.testResult && r.testedAt ? classes.tight : ''}`}>
        <th scope="row" title={r.url}>{r.name}</th>
        <td className={down ? classes.down : undefined}>{r.state === 'UNKNOWN' ? '—' : STATE_WORD[r.state]}</td>
        <td>{r.state === 'UNKNOWN' ? 'not used yet'
          : <>{timeText(r.since, now)}{down && r.since ? ` (${durationText(r.since, nowMs)})` : ''}</>}</td>
        <td>{timeText(r.lastOkAt, now)}</td>
        <td data-testid="next-try">{down ? timeText(r.nextTry, now) : ''}</td>
        <td className={classes.mono}>{r.lastError == null ? '' : down || !r.lastFailureAt ? r.lastError
          : <><span className={classes.muted} data-testid="last-failure-at">
            last failure {timeText(r.lastFailureAt, now)}:</span> {r.lastError}</>}</td>
        <td>
          {greyed ? null : waiting
            ? <><Button size="compact-xs" variant="default" disabled>Test now</Button>{' '}
              <span className={classes.muted} aria-live="polite">Waiting for the indexer…{r.testRequestedAt
                ? ` (requested ${timeText(r.testRequestedAt, now)})` : ''}</span></>
            : <Button size="compact-xs" variant="default" disabled={test.isPending && test.variables?.id === r.id}
              onClick={() => test.mutate(r)}>Test now</Button>}
        </td>
      </tr>,
      r.testResult && r.testedAt ? (
        <tr key={`${r.id}:result`} className={`${classes.subRow} ${greyed ? classes.greyed : ''}`}>
          <td colSpan={7} data-testid="test-result">last test {timeText(r.testedAt, now)}: {r.testResult}</td>
        </tr>
      ) : null,
    ];
  };
  return (
    <section className={classes.section}>
      <h2>Services</h2>
      <p className={classes.muted}>The services the indexer depends on. A service found down is not asked again until its
        next try; "Test now" asks the indexer to test it at once.</p>
      {problem && <Alert color="red">{problem}</Alert>}
      <QueryState query={q}>
        {q.data && (q.data.length === 0 ? <p className={classes.muted}>No services registered yet.</p> : (
          <div className={classes.tableWrap}><table className={classes.table}>
            <thead><tr><th>Service</th><th>State</th><th>Since</th><th>Last OK</th><th>Next try</th><th>Last error</th><th><VisuallyHidden>Actions</VisuallyHidden></th></tr></thead>
            <tbody>{q.data.flatMap(rowOf)}</tbody>
          </table></div>
        ))}
      </QueryState>
    </section>
  );
}
