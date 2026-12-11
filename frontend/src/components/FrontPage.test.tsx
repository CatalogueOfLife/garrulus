import type { NameRef, WorkSummary } from '../api';
import { work } from '../test/server';
import { arrangeFront, isFrontPageFilter } from './FrontPage';
import { isSpeciesLevel } from '../ui/mainNames';

const name = (n: string, rank?: string | null, usageRank?: string | null, kind?: string): NameRef =>
  ({ id: 1, name: n, placementMethod: 'MATCH', rank, usageRank, kind });

const named = (id: number, ...names: NameRef[]): WorkSummary => ({ ...work(id, `w${id}`), mainNames: names });

describe('FrontPage', () => {
  it('isSpeciesLevelReadsTheRankElseTheShape', () => {
    expect(isSpeciesLevel(name('Aphelocoma coerulescens', 'species'))).toBe(true);
    expect(isSpeciesLevel(name('Mus musculus musculus', null, 'SUBSPECIES'))).toBe(true);
    expect(isSpeciesLevel(name('Coffea arabica var. typica', 'variety'))).toBe(true);
    // the usage's rank wins over the parsed one
    expect(isSpeciesLevel(name('Multiplex', 'species', 'genus'))).toBe(false);
    expect(isSpeciesLevel(name('Enterobacteriaceae', 'family'))).toBe(false);
    // without a rank: by shape
    expect(isSpeciesLevel(name('Multiplex'))).toBe(false);
    expect(isSpeciesLevel(name('Xenium', 'unranked'))).toBe(false);
    expect(isSpeciesLevel(name('Spodoptera frugiperda'))).toBe(true);
    expect(isSpeciesLevel(name('Aedes (Stegomyia) albopictus'))).toBe(true);
    expect(isSpeciesLevel(name('BOLD:AAA1234', null, null, 'OTU'))).toBe(false);
  });

  it('bigSlotsTakeActsThenSpeciesThenTheRestEachNewestFirst', () => {
    const acts = (id: number) => ({ ...named(id, name('Genus', 'genus')), hasActs: true });
    // newest first, as the API lists them
    const works = [
      named(1), // no name
      named(2, name('Multiplex')), // a lone word
      named(3, name('Coffea arabica', 'species')),
      acts(4),
      named(5),
      named(6, name('Spinacia oleracea')),
      named(7),
      acts(8),
      named(9, name('Ixodidae', 'family'), name('Ixodes scapularis', 'species')),
      named(10),
    ];
    const { lead, feature, pair, rail, more } = arrangeFront(works);
    const big = [...lead, feature!, ...pair].map((w) => w.id);
    // acts 4, 8; species 3, 6, 9; then the newest other, 1: in date order
    expect(big).toEqual([1, 3, 4, 6, 8, 9]);
    expect([...rail, ...more].map((w) => w.id)).toEqual([2, 5, 7, 10]);
  });

  it('theNamedDefaultAndItsSwitchKeepTheFrontPage', () => {
    expect(isFrontPageFilter({})).toBe(true);
    expect(isFrontPageFilter({ hasNames: 'all' })).toBe(true);
    expect(isFrontPageFilter({ hasNames: 'all', taxgroup: 'Insects', hasActs: 'true' })).toBe(true);
    expect(isFrontPageFilter({ hasNames: 'all', q: 'volleyball' })).toBe(false);
  });
});
