import { useState } from 'react';
import { Button, Checkbox, Group, NativeSelect, Tabs, TextInput } from '@mantine/core';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import {
  ApiError, listAdminTasks, requeueAdminTask, type AdminTask, type AdminTaskFilter, type AdminTaskPage, type TaskFlow, type TaskState,
} from '../../api';
import styles from '../../ui/pages.module.css';
import { usePageTitle } from '../../usePageTitle';
import classes from './admin.module.css';
import { QueryState, errMessage, timeText } from './adminUi';
import { NestedTable, seconds, useTabParam } from './adminTables';
import { StatusAge, useAdminStatus } from './useAdminStatus';

const PAGE = 50;
const STATES: TaskState[] = ['DEAD', 'QUEUED', 'RUNNING', 'DONE'];
const PRIORITIES = ['LIVE', 'REPROCESS', 'BACKGROUND', 'BACKFILL'];
const fmt = (n: number) => n.toLocaleString('en');

function filterOf(p: URLSearchParams): AdminTaskFilter {
  const state = p.get('state') as TaskState | null;
  return { type: p.get('type') || undefined, state: state && STATES.includes(state) ? state : 'DEAD',
    priority: PRIORITIES.find((x) => x === p.get('priority')), due: p.get('due') === 'true' || undefined,
    error: p.get('error') ?? undefined, limit: PAGE, offset: Number(p.get('offset')) || 0 };
}

/** The query with k set to v (null or blank: removed); a new filter starts at the first page, with all errors; `due` is for QUEUED alone. */
function withParam(old: URLSearchParams, k: string, v: string | null): URLSearchParams {
  const n = new URLSearchParams(old);
  if (v !== null && (v !== '' || k === 'error')) n.set(k, v); else n.delete(k);
  if (k !== 'offset') n.delete('offset');
  if (k !== 'error' && k !== 'offset') n.delete('error');
  if (k === 'state') n.delete('due');
  return n;
}

/** The list of a type's tasks in a state: the target of every count. */
export const taskLink = (type: string, state: string, more: Record<string, string> = {}) =>
  `/admin/tasks?${new URLSearchParams({ tab: 'list', type, state, ...more })}`;

const DAY = 24;
/**
 * How long the due tasks of a type last at the pace of the last 24 hours, "stalled" when none was done in that time.
 * An estimate: tasks that come in meanwhile are not counted.
 */
export function timeLeft(f: TaskFlow): string {
  const due = Object.values(f.due).reduce((a, b) => a + b, 0);
  if (due === 0) return '';
  if (f.doneLastDay === 0) return 'stalled';
  const hours = (due / f.doneLastDay) * DAY;
  if (hours < 1) return 'under 1 h';
  return hours < 2 * DAY ? `${Math.round(hours)} h` : `${Math.round(hours / DAY)} days`;
}

/**
 * Per task type: what is due now by priority (each a link to those tasks), what waits for a later time (re-checks,
 * deferrals), what finished in the last hour and day, the median and 90th percentile run time of the last hour, and
 * how long the oldest due task has waited and how long the due ones last.
 */
function TaskFlowTable({ flow }: { flow: Record<string, TaskFlow> }) {
  const now = Date.now();
  return (
    <section className={classes.section}>
      <h2>Task flow</h2>
      <p className={classes.muted}>Due: QUEUED and runnable now, by priority. Waiting: QUEUED for a later time (re-checks,
        deferrals). Run times are those of the last hour. Est. left is an estimate: the due tasks at the
        pace of the last 24 hours, without those still to come; stalled: some are due and none was done in 24 hours.</p>
      <div className={classes.tableWrap}><table className={classes.table}>
        <thead><tr><th />{PRIORITIES.map((p) => <th key={p} className={classes.num}>Due {p}</th>)}
          <th className={classes.num}>Waiting</th><th className={classes.num}>Done 1 h</th>
          <th className={classes.num}>Done 24 h</th><th className={classes.num}>Median</th>
          <th className={classes.num}>p90</th><th className={classes.num}>Oldest due</th>
          <th className={classes.num}>Est. left</th></tr></thead>
        <tbody>{Object.entries(flow).map(([type, f]) => (
          <tr key={type}><th scope="row">{type}</th>
            {PRIORITIES.map((p) => (
              <td key={p} className={classes.num}>{f.due[p] ? <Link to={taskLink(type, 'QUEUED', { priority: p, due: 'true' })}>{fmt(f.due[p])}</Link> : ''}</td>))}
            <td className={classes.num}>{f.waiting ? fmt(f.waiting) : ''}</td>
            <td className={classes.num}>{fmt(f.doneLastHour)}</td>
            <td className={classes.num}>{fmt(f.doneLastDay)}</td>
            <td className={classes.num}>{seconds(f.medianSeconds)}</td>
            <td className={classes.num}>{seconds(f.p90Seconds)}</td>
            <td className={classes.num}>{f.oldestDue ? seconds(Math.max(0, (now - Date.parse(f.oldestDue)) / 1000)) : ''}</td>
            <td className={`${classes.num} ${timeLeft(f) === 'stalled' ? classes.down : ''}`}>{timeLeft(f)}</td>
          </tr>))}</tbody>
      </table></div>
    </section>
  );
}

/** A local time, with the exact one as its tooltip. */
const When = ({ at }: { at?: string | null }) => (at ? <time dateTime={at} title={at}>{timeText(at)}</time> : <>–</>);

/** The time column of a state: when a queued task runs ("due", or after a deferral or planned recheck), for how long a running one has, when it ended. */
const TIME_COLUMN: Record<TaskState, string> = { QUEUED: 'Runs after', RUNNING: 'Running for', DONE: 'Ended', DEAD: 'Ended' };
function StateTime({ t, now }: { t: AdminTask; now: number }) {
  if (t.state === 'QUEUED') return Date.parse(t.runAfter) <= now ? <>due</> : <When at={t.runAfter} />;
  if (t.state !== 'RUNNING') return <When at={t.finished} />;
  return t.started ? <time dateTime={t.started} title={`since ${t.started}`}>{seconds(Math.max(0, (now - Date.parse(t.started)) / 1000))}</time> : <>–</>;
}

/** The papers and journals a payload names, as links; the first three of a batch. */
function PayloadLinks({ t }: { t: AdminTask }) {
  const p = (t.payload ?? {}) as { workId?: number; ids?: unknown[]; sourceId?: number; sourceIds?: number[] };
  const works = p.workId !== undefined ? [p.workId] : t.type === 'LINK_WORK' && Array.isArray(p.ids) ? p.ids : [];
  const journals = p.sourceId !== undefined ? [p.sourceId] : p.sourceIds ?? [];
  const links = [
    ...works.map((id) => ({ to: `/work/${id}`, text: `paper ${id}` })),
    ...journals.map((id) => ({ to: `/admin/journals/${id}`, text: `journal ${id}` })),
  ];
  if (links.length === 0) return null;
  return (
    <div className={classes.payloadLinks}>
      {links.slice(0, 3).map((l, i) => <span key={l.to}>{i > 0 && ', '}<Link to={l.to}>{l.text}</Link></span>)}
      {links.length > 3 && ` and ${links.length - 3} more`}
    </div>
  );
}

/** Queues a dead task again. The row stays until the list is asked for again, so that its answer can be read. */
function Requeue({ id }: { id: number }) {
  const m = useMutation({ mutationFn: () => requeueAdminTask(id) });
  if (m.isSuccess) return <span role="status">Queued again.</span>;
  const status = m.error instanceof ApiError ? m.error.status : 0;
  return (
    <>
      <Button size="compact-sm" loading={m.isPending} onClick={() => m.mutate()}>Requeue</Button>
      {m.isError && (
        <div className={classes.down} role="alert">
          {status === 409 ? 'Not queued: it is no longer dead, or the same task already waits.'
            : status === 404 ? 'This task no longer exists.' : errMessage(m.error)}
        </div>
      )}
    </>
  );
}

const totalText = (d: AdminTaskPage) => `${fmt(d.total)}${d.totalCapped ? '+' : ''}`;
/** The filters in words, after "17 DEAD tasks". */
const filterText = (f: AdminTaskFilter) =>
  `${f.type ? ` of ${f.type}` : ''}${f.priority ? `, ${f.priority}` : ''}${f.due ? ', due now' : ''}`;

function Row({ t, now }: { t: AdminTask; now: number }) {
  return (
    <tr>
      <td className={classes.num}>{t.id}</td>
      <td>{t.type}<div className={classes.muted}>{t.priority}</div></td>
      <td><div className={classes.mono}>{JSON.stringify(t.payload)}</div><PayloadLinks t={t} /></td>
      <td className={classes.num}>{t.attempts}</td>
      <td className={classes.time}><When at={t.created} /></td>
      <td className={classes.time}><StateTime t={t} now={now} /></td>
      <td className={classes.mono}>{t.lastError ?? ''}</td>
      {t.state === 'DEAD' && <td><Requeue id={t.id} /></td>}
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
  const filtered = ['type', 'state', 'priority', 'due', 'error'].some((k) => params.has(k));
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
            <NativeSelect label="Priority" value={f.priority ?? ''} onChange={(e) => set('priority', e.target.value)}
              data={[{ value: '', label: 'Any' }, ...PRIORITIES]} />
            {f.state === 'QUEUED' && (
              <Checkbox label="Only due now" checked={!!f.due} onChange={(e) => set('due', e.currentTarget.checked ? 'true' : null)} />
            )}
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
                <h2>Errors of {totalText(q.data)} {f.state} tasks{filterText(f)}</h2>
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
                <h2>{totalText(q.data)} {f.state} tasks{filterText(f)}{f.error !== undefined ? ' with this error' : ''}</h2>
                <div className={classes.tableWrap}><table className={classes.table}>
                  <thead><tr><th className={classes.num}>Id</th><th>Type</th><th>Payload</th><th className={classes.num}>Attempts</th>
                    <th>Created</th><th>{TIME_COLUMN[f.state ?? 'DEAD']}</th><th>Last error</th>{f.state === 'DEAD' && <th />}</tr></thead>
                  <tbody>{q.data.items.map((t) => <Row key={t.id} t={t} now={now} />)}</tbody>
                </table></div>
                <Group mt="md">
                  <Button disabled={offset === 0} onClick={() => set('offset', String(Math.max(0, offset - PAGE)))}>Previous</Button>
                  <Button disabled={!q.data.totalCapped && offset + PAGE >= q.data.total} onClick={() => set('offset', String(offset + PAGE))}>Next</Button>
                </Group>
              </section>
            )}
          </QueryState>
        </Tabs.Panel>
      </Tabs>
    </div>
  );
}
