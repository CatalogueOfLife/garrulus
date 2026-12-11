import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DESIGN_ATTR } from '../design';
import { MemoryRouter } from 'react-router-dom';
import { DesignSwitch, Footer, Version } from './Footer';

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

describe('DesignSwitch', () => {
  it('marksNewspaperByDefaultAndSwitchesToArchive', async () => {
    render(<DesignSwitch />);
    const archive = screen.getByRole('button', { name: 'Archive' });
    const newspaper = screen.getByRole('button', { name: 'Newspaper' });
    expect(newspaper).toHaveAttribute('aria-pressed', 'true');
    expect(archive).toHaveAttribute('aria-pressed', 'false');
    await userEvent.click(archive);
    expect(archive).toHaveAttribute('aria-pressed', 'true');
    expect(newspaper).toHaveAttribute('aria-pressed', 'false');
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
    await userEvent.click(newspaper);
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('newspaper');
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
