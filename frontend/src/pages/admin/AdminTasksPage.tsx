import { useState } from 'react';
import { Button, Group, NativeSelect, Tabs, TextInput } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import { listAdminTasks, type AdminTask, type AdminTaskFilter, type TaskFlow, type TaskState } from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { QueryState } from './adminUi';
import { NestedTable, seconds, useTabParam } from './adminTables';
import { StatusAge, useAdminStatus } from './useAdminStatus';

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

/** The list of a type's tasks in a state: the target of every count. */
export const taskLink = (type: string, state: string) =>
  `/admin/tasks?${new URLSearchParams({ tab: 'list', type, state })}`;

const PRIORITIES = ['LIVE', 'REPROCESS', 'BACKGROUND', 'BACKFILL'];
const fmt = (n: number) => n.toLocaleString('en');

/**
 * Per task type: what is due now by priority (each a link to those tasks), what waits for a later time (re-checks,
 * deferrals), what finished in the last hour and day, the median and 90th percentile run time of the last hour, and
 * how long the oldest due task has waited.
 */
function TaskFlowTable({ flow }: { flow: Record<string, TaskFlow> }) {
  const now = Date.now();
  return (
    <section className={classes.section}>
      <h2>Task flow</h2>
      <p className={classes.muted}>Due: QUEUED and runnable now, by priority. Waiting: QUEUED for a later time (re-checks,
        deferrals). Run times are those of the last hour.</p>
      <div className={classes.tableWrap}><table className={classes.table}>
        <thead><tr><th />{PRIORITIES.map((p) => <th key={p} className={classes.num}>Due {p}</th>)}
          <th className={classes.num}>Waiting</th><th className={classes.num}>Done 1 h</th>
          <th className={classes.num}>Done 24 h</th><th className={classes.num}>Median</th>
          <th className={classes.num}>p90</th><th className={classes.num}>Oldest due</th></tr></thead>
        <tbody>{Object.entries(flow).map(([type, f]) => (
          <tr key={type}><th scope="row">{type}</th>
            {PRIORITIES.map((p) => (
              <td key={p} className={classes.num}>{f.due[p] ? <Link to={taskLink(type, 'QUEUED')}>{fmt(f.due[p])}</Link> : ''}</td>))}
            <td className={classes.num}>{f.waiting ? fmt(f.waiting) : ''}</td>
            <td className={classes.num}>{fmt(f.doneLastHour)}</td>
            <td className={classes.num}>{fmt(f.doneLastDay)}</td>
            <td className={classes.num}>{seconds(f.medianSeconds)}</td>
            <td className={classes.num}>{seconds(f.p90Seconds)}</td>
            <td className={classes.num}>{f.oldestDue ? seconds(Math.max(0, (now - Date.parse(f.oldestDue)) / 1000)) : ''}</td>
          </tr>))}</tbody>
      </table></div>
    </section>
  );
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

const TABS = ['types', 'flow', 'errors', 'list'] as const;
const stateWord = (s: string) => s.charAt(0) + s.slice(1).toLowerCase();

/**
 * The task queue in tabs, one shown at a time: counts by type and state (each a link to the list), the flow of each type,
 * the last errors grouped by kind (digits written #; a group opens the list of its tasks) and the tasks of a state (DEAD
 * by default) with their last error. Without a tab in the address, a filter in it opens the list, else the counts.
 */
export function AdminTasksPage() {
  usePageTitle('Admin: tasks');
  const [params, setParams] = useSearchParams();
  const filtered = params.has('type') || params.has('state') || params.has('error');
  const [tab, setTab] = useTabParam(TABS, filtered ? 'list' : 'types');
  const f = filterOf(params);
  const [type, setType] = useState(f.type ?? '');
  const set = (k: string, v: string | null) => setParams((old) => withParam(old, k, v), { replace: true });
  const listed = tab === 'errors' || tab === 'list';
  // the status answer scans the task and work tables: asked only for the counts and the flow
  const current = useAdminStatus(!listed);
  const status = current.query;
  const q = useQuery({ queryKey: ['admin', 'tasks', f], queryFn: () => listAdminTasks(f), enabled: listed });
  const offset = f.offset ?? 0;
  const queued = f.state === 'QUEUED';
  const now = Date.now();
  const errorLink = (error: string) => {
    const n = withParam(params, 'error', error);
    n.set('tab', 'list');
    return n.toString();
  };
  return (
    <div>
      <h1 className={styles.pageTitle}>Tasks</h1>
      <Tabs value={tab} onChange={setTab} keepMounted={false}>
        <Tabs.List>
          <Tabs.Tab value="types">By type</Tabs.Tab>
          <Tabs.Tab value="flow">Flow</Tabs.Tab>
          <Tabs.Tab value="errors">Errors</Tabs.Tab>
          <Tabs.Tab value="list">{stateWord(f.state ?? 'DEAD')} tasks</Tabs.Tab>
        </Tabs.List>
        {listed && (
          <div className={`${classes.filters} ${classes.section}`}>
            <NativeSelect label="State" value={f.state} onChange={(e) => set('state', e.target.value)} data={STATES} />
            <TextInput label="Type" placeholder="Any, e.g. FIND_NAMES" value={type} w={220}
              onChange={(e) => setType(e.target.value)} onBlur={() => set('type', type.trim())}
              onKeyDown={(e) => { if (e.key === 'Enter') set('type', type.trim()); }} />
            {f.error !== undefined && <Button variant="default" onClick={() => set('error', null)}>All errors</Button>}
          </div>
        )}
        <Tabs.Panel value="types">
          <QueryState query={status}>
            <StatusAge status={current} />
            {status.data && <NestedTable title="Tasks by type and state" data={status.data.tasks} link={taskLink}
              note="A count opens those tasks with their last errors." />}
          </QueryState>
        </Tabs.Panel>
        <Tabs.Panel value="flow">
          <QueryState query={status}>
            <StatusAge status={current} />
            {status.data && (status.data.taskFlow && Object.keys(status.data.taskFlow).length > 0
              ? <TaskFlowTable flow={status.data.taskFlow} /> : <p className={classes.muted}>No task flow yet.</p>)}
          </QueryState>
        </Tabs.Panel>
        <Tabs.Panel value="errors">
          <QueryState query={q}>
            {q.data && (
              <section className={classes.section}>
                <h2>Errors of {q.data.total} {f.state} tasks{f.type ? ` of ${f.type}` : ''}</h2>
                {q.data.errors.length === 0 ? <p className={classes.muted}>None.</p> : (
                  <div className={classes.tableWrap}><table className={classes.table}>
                    <thead><tr><th className={classes.num}>Tasks</th><th>Error (digits as #)</th></tr></thead>
                    <tbody>{q.data.errors.map((g) => (
                      <tr key={g.error}>
                        <td className={classes.num}>{g.n}</td>
                        <td className={classes.mono}>
                          {g.error === f.error ? <strong>{g.error || '(no error)'}</strong> : (
                            <Link to={{ search: errorLink(g.error) }}>{g.error || '(no error)'}</Link>
                          )}
                        </td>
                      </tr>))}</tbody>
                  </table></div>
                )}
              </section>
            )}
          </QueryState>
        </Tabs.Panel>
        <Tabs.Panel value="list">
          <p className={classes.muted}>Tasks with their last error, newest first. DEAD tasks are kept, DONE ones are purged after 14
            days. A QUEUED task runs after its time: a deferral (outage, budget) or a planned recheck waits, only a due one is
            claimed.</p>
          <QueryState query={q}>
            {q.data && (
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
            )}
          </QueryState>
        </Tabs.Panel>
      </Tabs>
    </div>
  );
}
