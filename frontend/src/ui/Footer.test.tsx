import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { Footer, Version } from './Footer';

describe('Version', () => {
  it('shortHashLinkingToTheCommit', () => {
    render(<Version commit="2c6e0da1234567890abcdef1234567890abcdef0" />);
    expect(screen.getByRole('link', { name: 'Version 2c6e0da' }))
      .toHaveAttribute('href', 'https://github.com/CatalogueOfLife/garrulus/commit/2c6e0da1234567890abcdef1234567890abcdef0');
  });
  it('nothingWithoutACommit', () => {
    const { container } = render(<Version commit="" />);
    expect(container).toBeEmptyDOMElement();
  });
});

describe('Footer', () => {
  it('linksToTheContactSection', () => {
    render(<MemoryRouter><Footer /></MemoryRouter>);
    expect(screen.getByRole('link', { name: 'Contact' })).toHaveAttribute('href', '/about#contact');
    expect(screen.getByRole('link', { name: 'Attributions' })).toHaveAttribute('href', '/attributions');
    expect(screen.getByRole('link', { name: 'Protocols' })).toHaveAttribute('href', '/protocols');
  });
});
