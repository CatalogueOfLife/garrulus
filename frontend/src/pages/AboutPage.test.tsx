import { screen } from '@testing-library/react';
import { AboutPage } from './AboutPage';
import { renderApp } from '../test/render';
import { infoHandler, server, xrHandler } from '../test/server';

describe('AboutPage', () => {
  it('explainsNameAndTaxonPagesAndShowsTheRelease', async () => {
    server.use(xrHandler, infoHandler);
    renderApp(<AboutPage />, '/about');
    expect(screen.getByRole('heading', { name: 'About Garrulus' })).toBeInTheDocument();
    expect(screen.getByText(/is about one name as it is written in papers/)).toBeInTheDocument();
    expect(screen.getByText(/gathers the\s+papers about this taxon and everything below it/)).toBeInTheDocument();
    expect(screen.getByText(/Full text is kept and shown only for open-licensed papers/)).toBeInTheDocument();
    expect((await screen.findByText('2000')).closest('li')).toHaveTextContent('Papers published from 2000 on are included');
    expect((await screen.findByText('COL26.10 XR')).closest('a')).toHaveAttribute('href', 'https://www.checklistbank.org/dataset/316691');
    expect(screen.getByRole('link', { name: 'Catalogue of Life' })).toHaveAttribute('href', 'https://www.catalogueoflife.org');
    expect(screen.getByRole('link', { name: 'API description' })).toHaveAttribute('href', '/api/openapi.yaml');
    expect(screen.getByRole('link', { name: 'gnfinder' })).toHaveAttribute('href', 'https://github.com/gnames/gnfinder');
    expect(screen.getByRole('heading', { name: 'Contact' })).toHaveAttribute('id', 'contact');
    expect(screen.getByRole('link', { name: 'GitHub' })).toHaveAttribute('href', 'https://github.com/CatalogueOfLife/garrulus/issues');
    expect(screen.getByRole('link', { name: 'mdoering@gbif.org' })).toHaveAttribute('href', 'mailto:mdoering@gbif.org');
    expect(screen.getByRole('link', { name: 'Source code' })).toHaveAttribute('href', 'https://github.com/CatalogueOfLife/garrulus');
  });

  it('aboutExplainsLevels', () => {
    server.use(xrHandler, infoHandler);
    renderApp(<AboutPage />, '/about');
    const heading = screen.getByRole('heading', { name: 'Journal levels' });
    const text = heading.nextElementSibling?.textContent ?? '';
    expect(text).toMatch(/Taxonomic/);
    expect(text).toMatch(/Species/);
    expect(text).toMatch(/Broad/);
    expect(text).toMatch(/at least 5% of their papers/);
    expect(text).toMatch(/at least one species per paper/);
    expect(text).toMatch(/at least one scientific name of any rank, a species, a genus or a family, for every ten papers/);
    expect(text).not.toMatch(/one paper in five/);
    expect(text).toMatch(/once enough of its papers have been read/);
    expect(text).toMatch(/last three years/);
  });

  it('tellsTheHistoryAndThanksDavidRemsen', () => {
    server.use(xrHandler, infoHandler);
    renderApp(<AboutPage />, '/about');
    expect(screen.getByRole('heading', { name: 'History' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Leary et al. 2007' })).toHaveAttribute('href', 'https://doi.org/10.1093/bioinformatics/btm109');
    expect(screen.getByRole('heading', { name: 'Thanks to Dave Remsen' })).toBeInTheDocument();
    expect(screen.getByRole('img', { name: /David Remsen .* uBio Program/ })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Marine Biological Laboratory' })).toHaveAttribute('href', 'https://www.mbl.edu/david-remsen-celebration-life');
  });
});
