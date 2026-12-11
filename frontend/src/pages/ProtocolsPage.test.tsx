import { screen } from '@testing-library/react';
import { HARVEST, ProtocolsPage } from './ProtocolsPage';
import { renderApp } from '../test/render';

describe('ProtocolsPage', () => {
  it('describesEveryHarvestChannel', () => {
    renderApp(<ProtocolsPage />, '/protocols');
    expect(screen.getByRole('heading', { name: 'Protocols' })).toBeInTheDocument();
    for (const h of HARVEST) {
      expect(screen.getByText(h.name, { selector: 'dt' })).toBeInTheDocument();
    }
    expect(screen.getByText('OAI-PMH', { selector: 'dt' }).nextElementSibling).toHaveTextContent('oai_dc');
  });

  it('tellsPublishersHowTheirSiteIsRead', () => {
    renderApp(<ProtocolsPage />, '/protocols');
    expect(screen.getByRole('heading', { name: 'For publishers: how Garrulus reads your site' })).toHaveAttribute('id', 'publishers');
    expect(screen.getAllByText('robots.txt').length).toBeGreaterThan(0);
    expect(screen.getByText('garrulus')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Contact' })).toHaveAttribute('href', '/about#contact');
  });

  it('linksTheApiDescription', () => {
    renderApp(<ProtocolsPage />, '/protocols');
    expect(screen.getByRole('link', { name: 'OpenAPI' })).toHaveAttribute('href', '/api/openapi.yaml');
    expect(screen.getByRole('link', { name: 'Attributions' })).toHaveAttribute('href', '/attributions');
  });
});
