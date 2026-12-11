import { screen } from '@testing-library/react';
import { renderApp } from '../test/render';
import { work } from '../test/server';
import { setDesign } from '../design';
import { WorkItem } from './WorkItem';

const name = { id: 5, name: 'Tenumembrana parva', placementMethod: 'MATCH' as const, kind: 'SCIENTIFIC', rank: 'SPECIES', actTypes: ['SP_NOV'] };

describe('WorkItem', () => {
  it('shows the title link, the meta line and the main names with their act markers', () => {
    const w = { ...work(3, 'A new species of Tenumembrana parva'), mainNames: [name], hasActs: true,
      titleMentions: [{ id: 1, nameId: 5, startCp: 17, endCp: 35, verbatim: '' }], volume: '12', pages: '1-9' };
    const { container } = renderApp(<WorkItem work={w} />);
    expect(screen.getByRole('link', { name: /A new species of/ })).toHaveAttribute('href', '/work/3');
    expect(screen.getByText(/A\. Author/)).toBeInTheDocument();
    const link = screen.getByRole('link', { name: 'Tenumembrana parva' });
    expect(link).toHaveAttribute('href', '/name/5');
    expect(link.querySelector('i')).toHaveTextContent('Tenumembrana parva');
    expect(screen.getByText('sp. nov.')).toHaveClass('gr-act');
    expect(screen.queryByText('new names')).toBeNull();
    expect(container.querySelectorAll('i').length).toBe(2);
  });

  it('shows "new names" when the work has acts but no name carries one', () => {
    const w = { ...work(4, 'Revision'), hasActs: true, mainNames: [{ ...name, actTypes: [] }] };
    renderApp(<WorkItem work={w} />);
    expect(screen.getByText('new names')).toHaveClass('gr-act');
  });

  it('in design Newspaper puts the journal and the date in the red journal line above the title', () => {
    setDesign('newspaper');
    const w = { ...work(5, 'Revision'), volume: '12', issue: '3', pages: '1-9', publicationDate: '2026-11-16' };
    const { container } = renderApp(<WorkItem work={w} />);
    const line = screen.getByRole('link', { name: 'Zootaxa' }).closest('p')!;
    expect(line).toHaveTextContent('Zootaxa 12(3): 1–9, 16 Nov 2026');
    // before the title, and the meta line keeps only the authors
    expect(line.compareDocumentPosition(container.querySelector('h3')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getAllByRole('link', { name: 'Zootaxa' })).toHaveLength(1);
    expect(screen.getAllByText(/16 Nov 2026/)).toHaveLength(1);
  });

  it('orders the main names: acts, then bi- and trinomials, then uninomials by rank (most specific first), each in its own item in design Archive', () => {
    setDesign('archive');
    const w = { ...work(6, 'Two new species'), hasActs: true, mainNames: [
      { id: 1, name: 'Collybiopsis', placementMethod: 'MATCH' as const, rank: 'genus' },
      { id: 2, name: 'Collybiopsis nigripes', placementMethod: 'MATCH' as const, rank: 'species', actTypes: ['SP_NOV'] },
      { id: 3, name: 'Omphalotaceae', placementMethod: 'MATCH' as const, rank: 'family' },
      { id: 4, name: 'Agaricales', placementMethod: 'MATCH' as const, rank: 'order' },
      { id: 5, name: 'Mycena alba', placementMethod: 'MATCH' as const, rank: 'species' },
    ] };
    const { container } = renderApp(<WorkItem work={w} />);
    const items = [...container.querySelectorAll('ul li')].map((li) => li.textContent);
    expect(items).toEqual(['Collybiopsis nigripessp. nov.', 'Mycena alba', 'Omphalotaceae', 'Agaricales']);
  });

  it('in design Newspaper joins the uninomials in one item with commas', () => {
    setDesign('newspaper');
    const w = { ...work(7, 'Two new species'), mainNames: [
      { id: 3, name: 'Omphalotaceae', placementMethod: 'MATCH' as const, rank: 'family' },
      { id: 4, name: 'Agaricales', placementMethod: 'MATCH' as const, rank: 'order' },
      { id: 5, name: 'Mycena alba', placementMethod: 'MATCH' as const, rank: 'species' },
    ] };
    const { container } = renderApp(<WorkItem work={w} />);
    const items = [...container.querySelectorAll('ul li')].map((li) => li.textContent);
    expect(items).toEqual(['Mycena alba', 'Omphalotaceae, Agaricales']);
    expect(screen.getByRole('link', { name: 'Agaricales' })).toHaveAttribute('href', '/name/4');
  });
});
