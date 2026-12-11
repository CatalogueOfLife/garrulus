import type { NameRef } from '../api';
import { orderMainNames } from './mainNames';

let next = 1;
const n = (name: string, rank?: string | null, actTypes?: string[], usageRank?: string | null): NameRef =>
  ({ id: next++, name, placementMethod: 'MATCH', rank, usageRank, actTypes });
const names = (ns: NameRef[]) => ns.map((x) => x.name);

describe('orderMainNames', () => {
  it('putsActsFirstThenBinomialsThenUninomialsByRankAndDropsNamedGenera', () => {
    // MycoKeys: "Two new species of Collybiopsis (Agaricales, Omphalotaceae) from subtropical China"
    const { named, uninomials } = orderMainNames([
      n('Collybiopsis', 'genus'), n('Collybiopsis nigripes', 'species', ['SP_NOV']),
      n('Collybiopsis microcystis', 'species', ['SP_NOV']), n('Omphalotaceae', 'family'), n('Agaricales', 'order'),
    ]);
    expect(names(named)).toEqual(['Collybiopsis microcystis', 'Collybiopsis nigripes']);
    expect(names(uninomials)).toEqual(['Omphalotaceae', 'Agaricales']);
  });

  it('keepsGeneraNoBinomialNames', () => {
    // ZooKeys: new Heterobranchia from Sicily
    const { named, uninomials } = orderMainNames([
      n('Phidiana viatrix', 'species', ['SP_NOV']), n('Heterobranchia', 'subclass'), n('Phidiana lynceus', 'species', ['SP_NOV']),
      n('Tenellia', 'genus'), n('Mollusca', 'phylum'), n('Tenellia adspersa', 'species'), n('Aeolidia', 'genus'),
    ]);
    expect(names(named)).toEqual(['Phidiana lynceus', 'Phidiana viatrix', 'Tenellia adspersa']);
    expect(names(uninomials)).toEqual(['Aeolidia', 'Heterobranchia', 'Mollusca']);
  });

  it('readsRanksAndShapesLikeIsSpeciesLevel', () => {
    const { named, uninomials } = orderMainNames([
      n('Zeta', null), n('Multiplex', 'species', [], 'genus'), n('Aedes (Stegomyia) albopictus'), n('Stegomyia', 'subgenus'),
      n('Aedes', null), n('Culicidae', null, [], 'family'), n('Xus', 'genus', ['GEN_NOV']), n('Xus albus', 'species'),
    ]);
    // an act keeps its name even as a uninomial; the subgenus is named by the binomial too
    expect(names(named)).toEqual(['Xus', 'Aedes (Stegomyia) albopictus', 'Xus albus']);
    // known ranks first, the most specific first (genus, family), unknown ones last, alphabetical
    expect(names(uninomials)).toEqual(['Multiplex', 'Culicidae', 'Zeta']);
  });
});
