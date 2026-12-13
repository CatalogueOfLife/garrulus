import { screen } from '@testing-library/react';
import { PageHeader } from './PageHeader';
import { Footer } from './Footer';
import { signedOut, server } from '../test/server';
import { renderApp } from '../test/render';
import { setDesign } from '../design';
import { mastheadDate } from './Masthead';

describe('PageHeader in design Archive', () => {
  beforeEach(() => {
    server.use(signedOut);
    setDesign('archive');
  });
  it('bigShowsHeadingTaglineMenuIntroAndSearchSlot', () => {
    renderApp(<PageHeader variant="big" searchSlot={<input aria-label="slot" />} intro="Garrulus reads journals." />, '/');
    expect(screen.getByRole('heading', { name: 'Garrulus' })).toBeInTheDocument();
    const tagline = screen.getByText('Names in the literature of biodiversity science');
    // the site menu sits in the tagline's row, as in the compact header, not below the wordmark
    expect(tagline.parentElement).toContainElement(screen.getByRole('navigation', { name: 'Site' }));
    expect(screen.getByText('Garrulus reads journals.').parentElement).toContainElement(screen.getByLabelText('slot'));
  });
  it('compactHasWordmarkLinkAndNoTagline', () => {
    renderApp(<PageHeader variant="compact" />, '/about');
    expect(screen.getByRole('link', { name: /Garrulus/ })).toHaveAttribute('href', '/');
    expect(screen.queryByText('Names in the literature of biodiversity science')).toBeNull();
  });
  it('currentNavLinkIsMarked', () => {
    renderApp(<PageHeader variant="compact" />, '/journals');
    expect(screen.getByRole('link', { name: 'Journals' })).toHaveAttribute('aria-current', 'page');
  });
});

describe('PageHeader in design Newspaper', () => {
  beforeEach(() => {
    server.use(signedOut);
    setDesign('newspaper');
  });
  it('bigIsTheMastheadWithMarkTaglineDateAndWorks', async () => {
    renderApp(<PageHeader variant="big" searchSlot={<input aria-label="slot" />} intro="Archive's intro" journals={210} works={47049} />, '/');
    const heading = screen.getByRole('heading', { level: 1, name: 'Garrulus' });
    expect(heading.querySelector('svg')).not.toBeNull();
    expect(screen.getByText('Names in the literature of biodiversity science, read every day from 210 journals')).toBeInTheDocument();
    expect(screen.getByText(mastheadDate())).toBeInTheDocument();
    expect(screen.getByText('47,049 works')).toBeInTheDocument();
    // the search field is the page's own in Newspaper
    expect(screen.queryByLabelText('slot')).toBeNull();
    expect(screen.queryByText("Archive's intro")).toBeNull();
    // the account is a plain link in the bar, beside the site links
    expect(await screen.findByRole('link', { name: 'Sign in' })).toHaveAttribute('href', '/signin');
  });
  it('compactHasTheMarkAndWordmarkButNoTaglineOrDate', () => {
    renderApp(<PageHeader variant="compact" />, '/about');
    expect(screen.getByRole('link', { name: /Garrulus/ })).toHaveAttribute('href', '/');
    expect(screen.queryByRole('heading', { level: 1 })).toBeNull();
    expect(screen.queryByText(/Names in the literature/)).toBeNull();
    expect(screen.queryByText(mastheadDate())).toBeNull();
  });
  it('onAPhoneTheMenuAndAccountStandBesideTheWordmark', async () => {
    const wide = window.matchMedia;
    window.matchMedia = ((query: string) => ({ ...wide(query), matches: query.includes('max-width: 47.99em') })) as typeof window.matchMedia;
    try {
      renderApp(<PageHeader variant="big" journals={210} works={47049} />, '/');
      const tools = await screen.findByTestId('masthead-tools');
      const heading = screen.getByRole('heading', { level: 1, name: 'Garrulus' });
      // the wordmark and the tools share the top row
      expect(heading.parentElement).toContainElement(tools);
      expect(tools).toContainElement(screen.getByRole('button', { name: 'Menu' }));
      expect(tools).toContainElement(await screen.findByRole('link', { name: 'Sign in' }));
      // the bar below holds only the date line
      expect(screen.getByText(mastheadDate()).closest('header')).not.toBeNull();
      expect(tools).not.toContainElement(screen.getByText(mastheadDate()));
    } finally {
      window.matchMedia = wide;
    }
  });
  it('marksTheCurrentPlaceInRed', () => {
    renderApp(<PageHeader variant="compact" />, '/journals');
    const link = screen.getByRole('link', { name: 'Journals' });
    expect(link).toHaveAttribute('aria-current', 'page');
    expect(link.style.color).toBe('var(--gr-red)');
  });
});

describe('mastheadDate', () => {
  it('readsLikeANewspaper', () => {
    expect(mastheadDate(new Date(2026, 11, 5, 12))).toBe('Saturday 5 December 2026');
  });
});

describe('Footer', () => {
  it('linksToAboutAndApiButNotCol', () => {
    renderApp(<Footer />);
    expect(screen.queryByRole('link', { name: /Catalogue of Life/ })).toBeNull();
    expect(screen.getByRole('link', { name: 'About' })).toHaveAttribute('href', '/about');
    expect(screen.getByRole('link', { name: 'API' })).toHaveAttribute('href', '/api/openapi.yaml');
  });
  it('offersTheDesignSwitch', () => {
    renderApp(<Footer />);
    expect(screen.getByRole('group', { name: 'Design' })).toBeInTheDocument();
  });
});
