import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { Route, Routes } from 'react-router-dom';
import { WorkPage } from '../pages/WorkPage';
import { server } from '../test/server';
import { renderApp } from '../test/render';
import { setDesign } from '../design';
import type { Provenance, WorkDetail } from '../api';

const work = (provenance?: Provenance | null): WorkDetail => ({
  id: 5, title: 'Carabid notes', year: 2026, authors: [{ name: 'A. Author' }], retained: false, hasActs: false,
  codes: [], taxgroups: [], contexts: [], text: null, names: [], provenance,
});

const prov: Provenance = {
  layers: [
    { layer: 'CROSSREF', label: 'Crossref', firstSeen: '2026-11-20T03:12:00Z', url: 'https://doi.org/10.1/x', roles: ['metadata', 'abstract'] },
    { layer: 'OAI', label: 'OAI-PMH repository', firstSeen: '2026-11-22T10:00:00Z', url: null, roles: [] },
  ],
  abstract: null,
  fulltext: null,
};

function mount(p?: Provenance | null) {
  server.use(http.get('/api/works/5', () => HttpResponse.json(work(p))));
  renderApp(<Routes><Route path="/work/:id" element={<WorkPage />} /></Routes>, '/work/5');
}

describe('WorkSources', () => {
  it('showsSourcesWithRolesAndLinks', async () => {
    mount(prov);
    const button = await screen.findByRole('button', { name: 'Sources' });
    await userEvent.setup().click(button);
    const pop = await screen.findByRole('dialog');
    const lines = within(pop).getAllByRole('listitem');
    expect(lines).toHaveLength(2);
    expect(lines[0]).toHaveTextContent('Crossref');
    expect(lines[0]).toHaveTextContent('first seen 20 Nov 2026');
    expect(lines[0]).toHaveTextContent('metadata, abstract');
    const a = within(lines[0]).getByRole('link');
    expect(a).toHaveAttribute('href', 'https://doi.org/10.1/x');
    expect(a).toHaveAttribute('target', '_blank');
    expect(a.getAttribute('rel')).toContain('noopener');
    expect(a.getAttribute('rel')).toContain('noreferrer');
    expect(lines[1]).toHaveTextContent('OAI-PMH repository');
    expect(lines[1]).toHaveTextContent('first seen 22 Nov 2026');
  });

  it('noLinkWithoutUrl', async () => {
    mount(prov);
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Sources' }));
    const pop = await screen.findByRole('dialog');
    expect(within(pop).getAllByRole('link')).toHaveLength(1);
    expect(within(within(pop).getAllByRole('listitem')[1]).queryByRole('link')).toBeNull();
  });

  it('hiddenWithoutLayers', async () => {
    mount({ layers: [], abstract: 'SciELO', fulltext: 'PMC' });
    await screen.findByRole('heading', { level: 1 });
    expect(screen.queryByRole('button', { name: 'Sources' })).toBeNull();
  });

  it('hiddenWithoutProvenance', async () => {
    mount(undefined);
    await screen.findByRole('heading', { level: 1 });
    expect(screen.queryByRole('button', { name: 'Sources' })).toBeNull();
  });

  it('topLevelAbstractAndFulltextShown', async () => {
    mount({ ...prov, abstract: 'SciELO', fulltext: 'PMC' });
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Sources' }));
    const pop = await screen.findByRole('dialog');
    expect(within(pop).getByText('Abstract from SciELO')).toBeInTheDocument();
    expect(within(pop).getByText('Full text from PMC')).toBeInTheDocument();
    expect(within(pop).getAllByRole('listitem')).toHaveLength(2);
  });

  it('omitsTopLevelLinesWhenNull', async () => {
    mount(prov);
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Sources' }));
    const pop = await screen.findByRole('dialog');
    expect(within(pop).queryByText(/Abstract from/)).toBeNull();
    expect(within(pop).queryByText(/Full text from/)).toBeNull();
  });

  it('closesOnEscape', async () => {
    mount(prov);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Sources' }));
    await screen.findByRole('dialog');
    await user.keyboard('{Escape}');
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  });

  it('closesOnEscapeWhenNoLineHasALink', async () => {
    mount({ layers: [{ ...prov.layers[1] }], abstract: null, fulltext: null });
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Sources' }));
    const pop = await screen.findByRole('dialog');
    expect(within(pop).queryByRole('link')).toBeNull();
    await waitFor(() => expect(pop).toHaveFocus());
    await user.keyboard('{Escape}');
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  });

  it('linkAndDateAreAccessible', async () => {
    mount(prov);
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Sources' }));
    const pop = await screen.findByRole('dialog');
    expect(within(pop).getByRole('link', { name: 'Crossref record' })).toHaveAttribute('href', 'https://doi.org/10.1/x');
    const time = within(pop).getByText('20 Nov 2026');
    expect(time.tagName).toBe('TIME');
    expect(time).toHaveAttribute('datetime', '2026-11-20T03:12:00Z');
  });

  it('rendersInNewspaperDesign', async () => {
    setDesign('newspaper');
    mount(prov);
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Sources' }));
    const pop = await screen.findByRole('dialog');
    expect(document.documentElement.getAttribute('data-gr-design')).toBe('newspaper');
    expect(within(pop).getByText('Crossref')).toBeInTheDocument();
  });

  it('creditsJstageWhereItGaveTheWork', async () => {
    mount({ ...prov, layers: [...prov.layers, { layer: 'JSTAGE', label: 'J-STAGE', firstSeen: '2026-12-01T06:00:00Z', url: null, roles: ['abstract'] }] });
    const credit = await screen.findByRole('link', { name: 'Powered by J-STAGE' });
    expect(credit).toHaveAttribute('href', 'https://www.jstage.jst.go.jp/browse/-char/en');
  });

  it('noJstageCreditForOtherWorks', async () => {
    mount(prov);
    await screen.findByRole('button', { name: 'Sources' });
    expect(screen.queryByRole('link', { name: 'Powered by J-STAGE' })).not.toBeInTheDocument();
  });
});
