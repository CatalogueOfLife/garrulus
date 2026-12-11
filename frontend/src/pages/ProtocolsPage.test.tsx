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
    // headings stay plain text; the protocols and organisations in the descriptions are linked
    for (const dt of document.querySelectorAll('dt')) expect(dt.querySelector('a')).toBeNull();
    expect(screen.getByRole('link', { name: 'OAI-PMH 2.0' })).toHaveAttribute('href', 'https://www.openarchives.org/OAI/openarchivesprotocol.html');
    expect(screen.getByRole('link', { name: 'Crossref REST API' })).toHaveAttribute('href', 'https://www.crossref.org/documentation/retrieve-metadata/rest-api/');
    expect(screen.getByText('Journal websites', { selector: 'dt' }).nextElementSibling?.querySelector('a')).toBeNull();
  });

  it('tellsPublishersHowTheirSiteIsRead', () => {
    renderApp(<ProtocolsPage />, '/protocols');
    expect(screen.getByRole('heading', { name: 'For publishers: how Garrulus reads your site' })).toHaveAttribute('id', 'publishers');
    expect(screen.getAllByText('robots.txt').length).toBeGreaterThan(0);
    expect(screen.getByText('garrulus')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'RFC 9309' })).toHaveAttribute('href', 'https://www.rfc-editor.org/rfc/rfc9309');
    expect(screen.getByRole('link', { name: 'TDM Reservation Protocol' })).toHaveAttribute('href', 'https://www.w3.org/community/tdmrep/');
    expect(screen.getByRole('link', { name: 'Contact' })).toHaveAttribute('href', '/about#contact');
  });

  it('linksTheApiDescription', () => {
    renderApp(<ProtocolsPage />, '/protocols');
    expect(screen.getByRole('link', { name: 'OpenAPI' })).toHaveAttribute('href', '/api/openapi.yaml');
    expect(screen.getByRole('link', { name: 'Attributions' })).toHaveAttribute('href', '/attributions');
  });
});
