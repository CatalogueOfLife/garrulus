import { screen } from '@testing-library/react';
import type { NameRef } from '../api';
import { renderApp } from '../test/render';
import { work } from '../test/server';
import { FrontItem } from './FrontItem';

const n = (id: number, name: string, rank: string, actTypes?: string[]): NameRef =>
  ({ id, name, placementMethod: 'MATCH', rank, actTypes });

const lines = (container: HTMLElement) => [...container.querySelectorAll('ul li')].map((li) => li.textContent);

describe('FrontItem', () => {
  it('lists acts, then binomials, then the uninomials by rank (most specific first) on one line, without a genus a binomial names', () => {
    const w = { ...work(1, 'Two new species of Collybiopsis'), hasActs: true, mainNames: [
      n(1, 'Collybiopsis', 'genus'), n(2, 'Collybiopsis nigripes', 'species', ['SP_NOV']),
      n(3, 'Collybiopsis microcystis', 'species', ['SP_NOV']), n(4, 'Omphalotaceae', 'family'), n(5, 'Agaricales', 'order'),
    ] };
    const { container } = renderApp(<FrontItem work={w} />);
    expect(lines(container)).toEqual(['Collybiopsis microcystissp. nov.', 'Collybiopsis nigripessp. nov.', 'Omphalotaceae, Agaricales']);
    expect(screen.getByRole('link', { name: 'Omphalotaceae' })).toHaveAttribute('href', '/name/4');
  });

  it('shows at most five lines, the uninomials counting as one, and counts the rest', () => {
    const species = ['Aa aa', 'Ab ab', 'Ac ac', 'Ad ad'].map((s, i) => n(10 + i, s, 'species'));
    const w = { ...work(2, 'Many'), mainNames: [...species, n(20, 'Insecta', 'class'), n(21, 'Diptera', 'order')] };
    const { container } = renderApp(<FrontItem work={w} />);
    expect(lines(container)).toEqual(['Aa aa', 'Ab ab', 'Ac ac', 'Ad ad', 'Diptera, Insecta']);

    const more = { ...w, id: 3, mainNames: [...species, n(14, 'Ae ae', 'species'), n(20, 'Insecta', 'class')] };
    const { container: c2 } = renderApp(<FrontItem work={more} />);
    expect(lines(c2)).toEqual(['Aa aa', 'Ab ab', 'Ac ac', 'Ad ad', 'Ae ae', 'and 1 more']);
  });
});
