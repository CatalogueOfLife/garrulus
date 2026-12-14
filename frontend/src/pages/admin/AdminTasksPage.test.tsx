import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { AdminTasksPage } from './AdminTasksPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

const task = (id: number, lastError: string) => ({
  id, type: 'FIND_NAMES', payload: { workId: id }, priority: 'REPROCESS', state: 'DEAD', attempts: 5,
  runAfter: '2026-12-06T10:00:00Z', lastError, created: '2026-12-06T09:00:00Z', started: '2026-12-06T10:00:00Z',
  finished: '2026-12-06T10:01:00Z',
});

const status = {
  tasks: { FIND_NAMES: { QUEUED: 17, DONE: 4 } }, works: {}, sources: {}, apiUsage: [], harvestRuns: [], xrReleases: [],
  backfillRuns: [], finderRollouts: [],
  taskFlow: { RESOLVE_CONTENT: { due: { LIVE: 2, BACKGROUND: 56, BACKFILL: 1234 }, waiting: 77, doneLastHour: 600, doneLastDay: 9000,
    medianSeconds: 0.68, p90Seconds: 9.4, oldestDue: new Date(Date.now() - 90_000).toISOString() } },
};

describe('AdminTasksPage', () => {
  it('listsDeadTasksAndFiltersByError', async () => {
    const seen: URLSearchParams[] = [];
    server.use(http.get('/api/admin/tasks', ({ request }) => {
      seen.push(new URL(request.url).searchParams);
      return HttpResponse.json({
        total: 2, errors: [{ error: 'java.io.IOException: HTTP # for work #', n: 2 }],
        items: [task(7, 'java.io.IOException: HTTP 500 for work 7'), task(8, 'java.io.IOException: HTTP 500 for work 8')],
      });
    }));
    renderApp(<AdminTasksPage />, '/admin/tasks?tab=errors&type=FIND_NAMES&state=DEAD');
    expect(await screen.findByRole('tab', { name: 'Errors', selected: true })).toBeInTheDocument();
    const user = userEvent.setup();
    await user.click(await screen.findByRole('link', { name: 'java.io.IOException: HTTP # for work #' }));
    expect(seen[0].get('type')).toBe('FIND_NAMES');
    expect(seen[0].get('state')).toBe('DEAD');
    expect(seen[0].has('error')).toBe(false);
    // an error group opens the list of its tasks
    await waitFor(() => expect(seen.at(-1)?.get('error')).toBe('java.io.IOException: HTTP # for work #'));
    expect(seen.at(-1)?.get('type')).toBe('FIND_NAMES');
    expect(await screen.findByRole('tab', { name: 'Dead tasks', selected: true })).toBeInTheDocument();
    expect(await screen.findByText('java.io.IOException: HTTP 500 for work 7')).toBeInTheDocument();
    expect(screen.getByText('2 DEAD tasks of FIND_NAMES with this error')).toBeInTheDocument();
    expect(screen.getByText('{"workId":8}')).toBeInTheDocument();
    await user.click(await screen.findByRole('button', { name: 'All errors' }));
    await waitFor(() => expect(seen.at(-1)?.has('error')).toBe(false));
  });
  it('showsWhenQueuedTasksRun', async () => {
    server.use(http.get('/api/admin/tasks', () => HttpResponse.json({
      total: 2, errors: [],
      items: [
        { ...task(9, ''), type: 'RESOLVE_CONTENT', state: 'QUEUED', attempts: 0, lastError: null, finished: null,
          runAfter: '2999-12-30T13:11:15.685143Z' },
        { ...task(10, ''), state: 'QUEUED', attempts: 0, lastError: null, finished: null,
          runAfter: '2000-01-01T00:00:00Z' },
      ],
    })));
    renderApp(<AdminTasksPage />, '/admin/tasks?state=QUEUED');
    expect(await screen.findByRole('tab', { name: 'Queued tasks', selected: true })).toBeInTheDocument();
    expect(await screen.findByText('2999-12-30 13:11:15')).toBeInTheDocument();
    expect(screen.getByText('due')).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Runs after' })).toBeInTheDocument();
  });
  it('opensOnTasksByTypeWithCountsLinkingToTheList', async () => {
    const seen: URLSearchParams[] = [];
    server.use(
      http.get('/api/admin/status', () => HttpResponse.json(status)),
      http.get('/api/admin/tasks', ({ request }) => {
        seen.push(new URL(request.url).searchParams);
        return HttpResponse.json({ total: 0, errors: [], items: [] });
      }),
    );
    renderApp(<AdminTasksPage />, '/admin/tasks');
    expect(await screen.findByRole('tab', { name: 'By type', selected: true })).toBeInTheDocument();
    expect(await screen.findByText('FIND_NAMES')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '17' })).toHaveAttribute('href', '/admin/tasks?tab=list&type=FIND_NAMES&state=QUEUED');
    // nothing of the list is asked for until its tab is shown, and it shows the dead tasks by default
    expect(seen).toHaveLength(0);
    await userEvent.setup().click(screen.getByRole('tab', { name: 'Dead tasks' }));
    await waitFor(() => expect(seen).toHaveLength(1));
    expect(seen[0].get('state')).toBe('DEAD');
    expect(await screen.findByText('0 DEAD tasks')).toBeInTheDocument();
  });
  it('showsTheTaskFlow', async () => {
    server.use(http.get('/api/admin/status', () => HttpResponse.json(status)));
    renderApp(<AdminTasksPage />, '/admin/tasks?tab=flow');
    expect(await screen.findByRole('heading', { name: 'Task flow' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '1,234' })).toHaveAttribute('href', '/admin/tasks?tab=list&type=RESOLVE_CONTENT&state=QUEUED');
    expect(screen.getByRole('columnheader', { name: 'Due BACKGROUND' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '56' })).toBeInTheDocument();
    expect(screen.getByText('9,000')).toBeInTheDocument();
    expect(screen.getByText('0.7 s')).toBeInTheDocument();
    expect(screen.getByText('9.4 s')).toBeInTheDocument();
    // the filters belong to the errors and the list
    expect(screen.queryByLabelText('State')).toBeNull();
  });
});
