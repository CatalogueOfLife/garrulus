import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { SiteMenu } from './SiteMenu';
import { http, HttpResponse } from 'msw';
import { meBody, server } from '../test/server';
import { renderApp } from '../test/render';

describe('SiteMenu', () => {
  it('showsTheThreeLinksAndHighlightsTheActiveOne', () => {
    renderApp(<SiteMenu />, '/journals');
    const nav = screen.getByRole('navigation', { name: 'Site' });
    expect(nav.querySelector('a[href="/"]')).toHaveTextContent('Search');
    expect(nav.querySelector('a[href="/about"]')).toHaveTextContent('About');
    expect(screen.getByRole('link', { name: 'Journals' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('link', { name: 'About' })).not.toHaveAttribute('aria-current');
  });
  it('setsTheCurrentLinkInRedAlsoAfterInAppNavigation', async () => {
    renderApp(<SiteMenu />, '/journals');
    await userEvent.setup().click(screen.getByRole('link', { name: 'About' }));
    const about = screen.getByRole('link', { name: 'About' });
    expect(about).toHaveAttribute('aria-current', 'page');
    expect(about.style.color).toBe('var(--gr-red)');
    expect(screen.getByRole('link', { name: 'Journals' }).style.color).not.toBe('var(--gr-red)');
  });
  it('burgerOpensTheSameLinks', async () => {
    renderApp(<SiteMenu />, '/');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Menu' }));
    expect(await screen.findAllByRole('menuitem')).toHaveLength(3);
  });
  it('adminEntryOnlyForAdmins', async () => {
    renderApp(<SiteMenu />, '/');
    expect(screen.queryByRole('link', { name: 'Admin' })).toBeNull();
    server.use(http.get('/api/me', () => HttpResponse.json({ ...meBody, admin: true })));
    renderApp(<SiteMenu />, '/');
    expect(await screen.findByRole('link', { name: 'Admin' })).toHaveAttribute('href', '/admin');
  });
});
