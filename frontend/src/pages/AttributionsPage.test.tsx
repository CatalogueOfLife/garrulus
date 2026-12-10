import { screen } from '@testing-library/react';
import { AttributionsPage } from './AttributionsPage';
import { renderApp } from '../test/render';

describe('AttributionsPage', () => {
  it('creditsJstageAsItsTermsAsk', () => {
    renderApp(<AttributionsPage />, '/attributions');
    expect(screen.getByRole('heading', { name: 'Attributions' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'J-STAGE' })).toHaveAttribute('id', 'jstage');
    expect(screen.getByRole('link', { name: 'Powered by J-STAGE' })).toHaveAttribute('href', 'https://www.jstage.jst.go.jp/browse/-char/en');
    expect(screen.getByRole('link', { name: 'J-STAGE WebAPI terms of use' }))
      .toHaveAttribute('href', 'https://www.jstage.jst.go.jp/static/pages/WebAPI/-char/ja');
  });

  it('listsTheOtherSources', () => {
    renderApp(<AttributionsPage />, '/attributions');
    for (const name of ['Catalogue of Life', 'OpenAlex', 'Crossref', 'Europe PMC', 'GeoNames']) {
      expect(screen.getByRole('link', { name })).toBeInTheDocument();
    }
    expect(screen.getByText(/GeoNames/).closest('li')).toHaveTextContent('CC BY 4.0');
  });
});
