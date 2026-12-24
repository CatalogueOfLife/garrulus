import { screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { AdminLayout } from './AdminLayout';
import { renderApp } from '../../test/render';
import { meBody, server } from '../../test/server';

describe('AdminLayout', () => {
  it('nonAdminSeesNotFound', async () => {
    server.use(http.get('/api/me', () => HttpResponse.json(meBody)));
    renderApp(<AdminLayout />, '/admin');
    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeInTheDocument();
    expect(screen.queryByRole('navigation', { name: 'Admin' })).toBeNull();
  });
  it('theSubMenuCountsWhatNeedsALook', async () => {
    server.use(
      http.get('/api/me', () => HttpResponse.json({ ...meBody, admin: true })),
      http.get('/api/admin/services', () => HttpResponse.json([{ id: 'CLB', state: 'DOWN' }, { id: 'PMC', state: 'UP' }])),
      http.get('/api/admin/tasks', ({ request }) => {
        expect(new URL(request.url).search).toBe('?state=DEAD&limit=1');
        return HttpResponse.json({ total: 150, totalCapped: false, errors: [], items: [] });
      }),
    );
    renderApp(<AdminLayout />, '/admin');
    expect(await screen.findByRole('link', { name: 'Status 1 down' })).toHaveAttribute('href', '/admin/status');
    expect(await screen.findByRole('link', { name: 'Tasks 150 dead' })).toHaveAttribute('href', '/admin/tasks');
  });
  it('adminSeesTheSubMenu', async () => {
    server.use(http.get('/api/me', () => HttpResponse.json({ ...meBody, admin: true })));
    renderApp(<AdminLayout />, '/admin');
    expect(await screen.findByRole('link', { name: 'Layers' })).toHaveAttribute('href', '/admin/layers');
    expect(screen.getByRole('link', { name: 'Routes' })).toHaveAttribute('href', '/admin/routes');
    expect(screen.getByRole('link', { name: 'Collections' })).toHaveAttribute('href', '/admin/collections');
  });
});
