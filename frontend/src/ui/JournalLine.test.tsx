import { screen } from '@testing-library/react';
import { JournalLine } from './JournalLine';
import { renderApp } from '../test/render';

const text = (el: HTMLElement) => (el.querySelector('p')?.textContent ?? '').replace(/\s+/g, ' ').trim();

describe('JournalLine', () => {
  it('showsJournalVolumeIssuePagesAndDate', () => {
    const { container } = renderApp(
      <JournalLine source={{ id: 7, title: 'ZooKeys' }} volume="1297" issue="3" pages="311-337" date="2026-11-16" year={2026} />,
    );
    expect(text(container)).toBe('ZooKeys 1297(3): 311–337, 16 Nov 2026');
    expect(screen.getByRole('link', { name: 'ZooKeys' })).toHaveAttribute('href', '/source/7');
  });
  it('volumeWithoutPages', () => {
    const { container } = renderApp(<JournalLine source={{ id: 7, title: 'ZooKeys' }} volume="1297" />);
    expect(text(container)).toBe('ZooKeys 1297');
  });
  it('theYearWithoutADateAndNoStraySeparators', () => {
    const { container } = renderApp(<JournalLine year={2020} />);
    expect(text(container)).toBe('2020');
  });
  it('nothingWithoutAnyPart', () => {
    const { container } = renderApp(<JournalLine />);
    expect(container.querySelector('p')).toBeNull();
  });
});
