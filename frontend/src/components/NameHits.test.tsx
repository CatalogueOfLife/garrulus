import { nameFits } from './NameHits';

describe('nameFits', () => {
  it('keepsNamesThatStartTheSearchOrAreStartedByIt', () => {
    expect(nameFits('Turdus merula', 'turdus')).toBe(true);
    expect(nameFits('Turdus merula', 'Turdus  merula migration')).toBe(true);
    expect(nameFits('†Nereidavus beetleae', 'nereid')).toBe(true);
    expect(nameFits('Species', 'new species of beetles')).toBe(false);
    expect(nameFits('Turdus', 'turdusoides')).toBe(false);
    expect(nameFits('Turdus migratorius', 'Turdus merula migration')).toBe(false);
  });
});
