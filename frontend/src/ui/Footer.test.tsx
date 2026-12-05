import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DESIGN_ATTR } from '../design';
import { DesignSwitch, Version } from './Footer';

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
  it('marksArchiveByDefaultAndSwitchesToReview', async () => {
    render(<DesignSwitch />);
    const archive = screen.getByRole('button', { name: 'Archive' });
    const review = screen.getByRole('button', { name: 'Review' });
    expect(archive).toHaveAttribute('aria-pressed', 'true');
    expect(review).toHaveAttribute('aria-pressed', 'false');
    await userEvent.click(review);
    expect(review).toHaveAttribute('aria-pressed', 'true');
    expect(archive).toHaveAttribute('aria-pressed', 'false');
    expect(document.documentElement.getAttribute(DESIGN_ATTR)).toBe('review');
    await userEvent.click(archive);
    expect(document.documentElement.hasAttribute(DESIGN_ATTR)).toBe(false);
  });
});
