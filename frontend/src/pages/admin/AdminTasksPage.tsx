import { useState } from 'react';
import { Button, Group, NativeSelect, TextInput } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import { listAdminTasks, type AdminTask, type AdminTaskFilter, type TaskState } from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { QueryState } from './adminUi';

const PAGE = 50;
const STATES: TaskState[] = ['DEAD', 'QUEUED', 'RUNNING', 'DONE'];
const when = (s?: string | null) => (s ? s.replace('T', ' ').slice(0, 19) : '–');

function filterOf(p: URLSearchParams): AdminTaskFilter {
  const state = p.get('state') as TaskState | null;
  return { type: p.get('type') || undefined, state: state && STATES.includes(state) ? state : 'DEAD',
    error: p.get('error') ?? undefined, limit: PAGE, offset: Number(p.get('offset')) || 0 };
}

/** The query with k set to v (null or blank: removed); a new filter starts at the first page, a new type or state with all errors. */
function withParam(old: URLSearchParams, k: string, v: string | null): URLSearchParams {
  const n = new URLSearchParams(old);
  if (v !== null && (v !== '' || k === 'error')) n.set(k, v); else n.delete(k);
  if (k !== 'offset') n.delete('offset');
  if (k === 'type' || k === 'state') n.delete('error');
  return n;
}

/** A queued task's run time: "due" when it may run now, else the time it waits for (a deferral or a planned recheck). */
const runsAfter = (s: string, now: number) => (Date.parse(s) <= now ? 'due' : when(s));

function Row({ t, queued, now }: { t: AdminTask; queued: boolean; now: number }) {
  return (
    <tr>
      <td className={classes.num}>{t.id}</td>
      <td>{t.type}<div className={classes.muted}>{t.priority}</div></td>
      <td className={classes.mono}>{JSON.stringify(t.payload)}</td>
      <td className={classes.num}>{t.attempts}</td>
      <td>{when(t.created)}</td>
      <td>{queued ? runsAfter(t.runAfter, now) : when(t.finished)}</td>
      <td className={classes.mono}>{t.lastError ?? ''}</td>
    </tr>
  );
}

/**
 * Tasks of a state (DEAD by default) with their last error, grouped by kind of error (digits written #); a group
 * filters the list. The status page links here from its task counts.
 */
export function AdminTasksPage() {
  usePageTitle('Admin: tasks');
  const [params, setParams] = useSearchParams();
  const f = filterOf(params);
  const [type, setType] = useState(f.type ?? '');
  const set = (k: string, v: string | null) => setParams((old) => withParam(old, k, v), { replace: true });
  const q = useQuery({ queryKey: ['admin', 'tasks', f], queryFn: () => listAdminTasks(f) });
  const offset = f.offset ?? 0;
  const queued = f.state === 'QUEUED';
  const now = Date.now();
  return (
    <div>
      <h1 className={styles.pageTitle}>Tasks</h1>
      <p className={classes.muted}>Tasks with their last error, newest first. DEAD tasks are kept, DONE ones are purged after 14 days. A
        QUEUED task runs after its time: a deferral (outage, budget) or a planned recheck waits, only a due one is
        claimed.</p>
      <div className={classes.filters}>
        <NativeSelect label="State" value={f.state} onChange={(e) => set('state', e.target.value)} data={STATES} />
        <TextInput label="Type" placeholder="Any, e.g. FIND_NAMES" value={type} w={220}
          onChange={(e) => setType(e.target.value)} onBlur={() => set('type', type.trim())}
          onKeyDown={(e) => { if (e.key === 'Enter') set('type', type.trim()); }} />
        {f.error !== undefined && <Button variant="default" onClick={() => set('error', null)}>All errors</Button>}
      </div>
      <QueryState query={q}>
        {q.data && (
          <>
            <section className={classes.section}>
              <h2>Errors</h2>
              {q.data.errors.length === 0 ? <p className={classes.muted}>None.</p> : (
                <div className={classes.tableWrap}><table className={classes.table}>
                  <thead><tr><th className={classes.num}>Tasks</th><th>Error (digits as #)</th></tr></thead>
                  <tbody>{q.data.errors.map((g) => (
                    <tr key={g.error}>
                      <td className={classes.num}>{g.n}</td>
                      <td className={classes.mono}>
                        {g.error === f.error ? <strong>{g.error || '(no error)'}</strong> : (
                          <Link to={{ search: withParam(params, 'error', g.error).toString() }}>{g.error || '(no error)'}</Link>
                        )}
                      </td>
                    </tr>))}</tbody>
                </table></div>
              )}
            </section>
            <section className={classes.section}>
              <h2>{q.data.total} {f.state} tasks{f.type ? ` of ${f.type}` : ''}{f.error !== undefined ? ' with this error' : ''}</h2>
              <div className={classes.tableWrap}><table className={classes.table}>
                <thead><tr><th className={classes.num}>Id</th><th>Type</th><th>Payload</th><th className={classes.num}>Attempts</th>
                  <th>Created</th><th>{queued ? 'Runs after' : 'Ended'}</th><th>Last error</th></tr></thead>
                <tbody>{q.data.items.map((t) => <Row key={t.id} t={t} queued={queued} now={now} />)}</tbody>
              </table></div>
              <Group mt="md">
                <Button disabled={offset === 0} onClick={() => set('offset', String(Math.max(0, offset - PAGE)))}>Previous</Button>
                <Button disabled={offset + PAGE >= q.data.total} onClick={() => set('offset', String(offset + PAGE))}>Next</Button>
              </Group>
            </section>
          </>
        )}
      </QueryState>
    </div>
  );
}
