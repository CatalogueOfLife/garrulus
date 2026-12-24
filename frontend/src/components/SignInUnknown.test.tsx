import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { ReactElement } from 'react';
import { AccountPage } from '../pages/AccountPage';
import { AdminLayout } from '../pages/admin/AdminLayout';
import { FollowingPage } from '../pages/FollowingPage';
import { HitsPage } from '../pages/HitsPage';
import { renderApp } from '../test/render';
import { meBody, server } from '../test/server';
import { AccountMenu } from './AccountMenu';

const down = () => server.use(http.get('/api/me', () => new HttpResponse(null, { status: 502 })));
const back = () => server.use(http.get('/api/me', () => HttpResponse.json({ ...meBody, admin: true })));

describe('when /api/me does not answer', () => {
  it.each<[string, ReactElement, RegExp, string]>([
    ['/hits', <HitsPage />, /sign in/, 'My hits'],
    ['/following', <FollowingPage />, /sign in/, 'Following'],
    ['/account', <AccountPage />, /Sign in to manage/, 'Your account'],
  ])('%s asks for no sign-in and opens on a second try', async (path, page, signInText, title) => {
    down();
    renderApp(page, path);
    expect(await screen.findByText('Could not check whether you are signed in')).toBeInTheDocument();
    expect(screen.queryByText(signInText, { selector: 'a, p' })).toBeNull();
    back();
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('heading', { name: title })).toBeInTheDocument();
  });

  it('theAdminPagesDoNotSayNotFound', async () => {
    down();
    renderApp(<AdminLayout />, '/admin');
    expect(await screen.findByText('Could not check whether you are signed in')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Page not found' })).toBeNull();
    back();
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('navigation', { name: 'Admin' })).toBeInTheDocument();
  });

  it('theMenuOffersToAskAgain', async () => {
    down();
    renderApp(<AccountMenu />);
    const again = await screen.findByRole('button', { name: 'Reload account' });
    expect(screen.queryByText('Sign in')).toBeNull();
    back();
    await userEvent.click(again);
    expect(await screen.findByRole('button', { name: meBody.displayName })).toBeInTheDocument();
  });
});
