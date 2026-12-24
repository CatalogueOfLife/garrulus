import { screen } from '@testing-library/react';
import { useQuery } from '@tanstack/react-query';
import { http, HttpResponse } from 'msw';
import { getAdmin } from '../../api';
import { QueryState } from './adminUi';
import { refocus } from '../../test/refocus';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

function Table() {
  const q = useQuery({ queryKey: ['x'], queryFn: () => getAdmin<{ rows: string }>('/api/admin/x') });
  return <QueryState query={q}><p>{q.data?.rows}</p></QueryState>;
}
const answer = (status: number) => server.use(http.get('/api/admin/x', () => (status === 200
  ? HttpResponse.json({ rows: 'the table' }) : HttpResponse.json({}, { status }))));

describe('QueryState', () => {
  it('aFailedRefetchKeepsTheTableAndSaysHowOldItIs', async () => {
    answer(200);
    renderApp(<Table />);
    await screen.findByText('the table');
    answer(502);
    await refocus();
    expect(await screen.findByRole('status')).toHaveTextContent(/Could not refresh \(Request failed \(502\)\): shown as of \d\d:\d\d\./);
    expect(screen.getByText('the table')).toBeInTheDocument();
  });
  it('aLostAdminRoleReplacesTheTable', async () => {
    answer(200);
    renderApp(<Table />);
    await screen.findByText('the table');
    answer(403);
    await refocus();
    expect(await screen.findByText('You are not an admin.')).toBeInTheDocument();
    expect(screen.queryByText('the table')).toBeNull();
  });
  it('aFailedFirstLoadShowsTheError', async () => {
    answer(500);
    renderApp(<Table />);
    expect(await screen.findByText('Request failed (500)')).toBeInTheDocument();
  });
});
