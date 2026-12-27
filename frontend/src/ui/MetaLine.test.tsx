import { MetaLine, formatDate } from './MetaLine';
import { renderApp } from '../test/render';

const text = (el: HTMLElement) => (el.querySelector('p')?.textContent ?? '').replace(/\s+/g, ' ').trim();

describe('MetaLine', () => {
  it('showsAuthorsAndTextLevelInOrder', () => {
    const { container } = renderApp(<MetaLine authors={['Dinh', 'Nishikawa', 'Luu']} authorCount={6} textLevel="FULLTEXT" />);
    expect(text(container)).toBe('Dinh, Nishikawa, Luu et al. · Full text');
  });
  it('dropsEmptyPartsWithoutStraySeparators', () => {
    const { container } = renderApp(<MetaLine authors={[]} authorCount={0} textLevel="ABSTRACT_ONLY" />);
    expect(text(container)).toBe('Abstract');
  });
  it('showsNothingForNoText', () => {
    const { container } = renderApp(<MetaLine authors={['A']} authorCount={1} textLevel="NO_TEXT" />);
    expect(text(container)).toBe('A');
  });
  it('addsEtAlOnlyWhenAuthorsAreCut', () => {
    const { container } = renderApp(<MetaLine authors={['A', 'B']} authorCount={2} />);
    expect(text(container)).toBe('A, B');
  });
});

describe('formatDate', () => {
  it('readsAsADay', () => {
    expect(formatDate('2026-11-16')).toBe('16 Nov 2026');
    expect(formatDate('undated')).toBe('undated');
  });
});
