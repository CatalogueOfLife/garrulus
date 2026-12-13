import { describe, expect, it } from 'vitest';
import { tierLabel, tierWord } from './tierLabel';

describe('tierLabel', () => {
  it('showsTheFollowStatesAsPeopleReadThem', () => {
    expect(tierLabel('FOLLOWED')).toBe('Followed');
    expect(tierLabel('CANDIDATE')).toBe('Candidate');
    expect(tierLabel('EXCLUDED')).toBe('Excluded');
    expect(tierWord('FOLLOWED')).toBe('followed');
  });
});
