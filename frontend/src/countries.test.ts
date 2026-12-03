import { countryName } from './countries';

describe('countries', () => {
  it('namesTheCountryInEnglish', () => {
    expect(countryName('AU')).toBe('Australia');
    expect(countryName('NZ')).toBe('New Zealand');
    expect(countryName('GB')).toBe('United Kingdom');
  });
  it('acceptsLowerCase', () => {
    expect(countryName('de')).toBe('Germany');
  });
  it('fallsBackToTheCode', () => {
    expect(countryName('QQ')).toBe('QQ');
    expect(countryName('UNKNOWN')).toBe('UNKNOWN');
  });
});
