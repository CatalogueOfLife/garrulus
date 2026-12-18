import { screen, within } from '@testing-library/react';
import { AttributionsPage, SOURCES } from './AttributionsPage';
import { renderApp } from '../test/render';

describe('AttributionsPage', () => {
  it('creditsJstageAsItsTermsAsk', () => {
    renderApp(<AttributionsPage />, '/attributions');
    expect(screen.getByRole('heading', { name: 'Attributions' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'J-STAGE' })).toHaveAttribute('id', 'jstage');
    expect(screen.queryByRole('link', { name: 'Powered by J-STAGE' })).toBeNull();
    expect(screen.getByRole('link', { name: 'J-STAGE WebAPI terms of use' }))
      .toHaveAttribute('href', 'https://www.jstage.jst.go.jp/static/pages/WebAPI/-char/ja');
  });

  it('givesEverySourceAHeadingAndAParagraphInAlphabeticalOrder', () => {
    renderApp(<AttributionsPage />, '/attributions');
    const headings = screen.getAllByRole('heading', { level: 2 }).map((h) => h.textContent ?? '');
    expect(headings).toEqual(SOURCES.map((s) => s.name));
    expect(headings).toEqual([...headings].sort((a, b) => a.localeCompare(b, 'en', { sensitivity: 'base' })));
    expect(headings[0]).toBe('Biodiversity Literature Repository and Plazi');
    for (const h of screen.getAllByRole('heading', { level: 2 })) {
      expect(h.nextElementSibling?.tagName).toBe('P');
      expect(h.querySelector('a')).toBeNull();
    }
    for (const name of ['Catalogue of Life', 'OpenAlex', 'Crossref', 'Europe PMC', 'GeoNames']) {
      expect(screen.getByRole('link', { name })).toBeInTheDocument();
    }
    expect(screen.getByRole('heading', { name: 'GeoNames' }).nextElementSibling).toHaveTextContent('CC BY 4.0');
  });

  it('creditsZobodatWithoutImplyingRedistribution', () => {
    renderApp(<AttributionsPage />, '/attributions');
    expect(screen.getByRole('heading', { name: 'ZOBODAT' })).toHaveAttribute('id', 'zobodat');
    const text = screen.getByRole('heading', { name: 'ZOBODAT' }).nextElementSibling as HTMLElement;
    expect(within(text).getByRole('link', { name: 'zobodat.at' })).toHaveAttribute('href', 'https://www.zobodat.at/');
    expect(text).toHaveTextContent(/with ZOBODAT.s agreement/);
    // the PDFs are read, not passed on
    expect(text).toHaveTextContent(/not passed on/);
    expect(text).not.toHaveTextContent(/download|mirror/i);
  });
});
