import { screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { AdminLayersPage } from './AdminLayersPage';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

describe('AdminLayersPage', () => {
  it('gridShowsStatesAsText', async () => {
    server.use(http.get('/api/admin/layers', () => HttpResponse.json({
      health: [
        { layer: 'OAI', day: '2026-11-19', state: 'FAILING', failedRuns: 3, yield: 0 },
        { layer: 'OAI', day: '2026-11-20', state: 'OK', failedRuns: 0, yield: 9 },
        { layer: 'CROSSREF', day: '2026-11-20', state: 'DEGRADED', failedRuns: 0, yield: 1 },
      ],
      contribution: { OAI: { first: 4, only: 2 } },
      contributionByCountry: { BR: { OAI: { first: 3, only: 1 } } },
      coverage: [{ sourceId: 5, title: 'Revista X', country: 'BR', layer: 'OAI', sightings28d: 12, misses: 3 }],
    })));
    renderApp(<AdminLayersPage />, '/admin/layers');
    expect(await screen.findByText('OAI 2026-11-19 FAILING')).toBeInTheDocument();
    expect(screen.getByText('OAI 2026-11-20 OK')).toBeInTheDocument();
    expect(screen.getByText('CROSSREF 2026-11-20 DEGRADED')).toBeInTheDocument();
    expect(screen.getByText('Revista X')).toBeInTheDocument();
    // the contribution by country is not shown (it said little; the API still carries it)
    expect(screen.queryByRole('heading', { name: 'Contribution by country' })).toBeNull();
  });

  it('beforeTheFirstCoverageCheckSaysSo', async () => {
    server.use(http.get('/api/admin/layers', () => HttpResponse.json({
      health: [], contribution: {}, contributionByCountry: {}, coverage: [],
    })));
    renderApp(<AdminLayersPage />, '/admin/layers');
    expect(await screen.findByText('No coverage check yet.')).toBeInTheDocument();
    expect(screen.queryByText(/Layer health, last/)).not.toBeInTheDocument();
    expect(screen.queryByRole('table')).not.toBeInTheDocument();
  });

  it('anEmptySectionSaysNoneYet', async () => {
    server.use(http.get('/api/admin/layers', () => HttpResponse.json({
      health: [{ layer: 'OAI', day: '2026-11-20', state: 'OK', failedRuns: 0, yield: 9 }],
      contribution: {}, contributionByCountry: {}, coverage: [],
    })));
    renderApp(<AdminLayersPage />, '/admin/layers');
    expect(await screen.findByText('OAI 2026-11-20 OK')).toBeInTheDocument();
    expect(screen.getByText('Layer health, last 1 day (empty outline: OK, grey: degraded, red: failing)')).toBeInTheDocument();
    expect(screen.getAllByText('None yet.')).toHaveLength(3);
  });

  it('byLanguageTable', async () => {
    server.use(http.get('/api/admin/layers', () => HttpResponse.json({
      health: [], contribution: {}, contributionByCountry: {}, coverage: [],
      contributionByLanguage: { de: { OAI: { first: 3, only: 1 } }, UNDECIDED: { CROSSREF: { first: 2, only: 2 } } },
    })));
    renderApp(<AdminLayersPage />, '/admin/layers');
    expect(await screen.findByRole('heading', { name: 'Contribution by language' })).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: 'German' })).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: 'Undecided' })).toBeInTheDocument();
  });
});
