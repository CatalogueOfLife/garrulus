/** The English name of a country code (ISO 3166-1 alpha-2, as OpenAlex and DOAJ give it); the code itself when it is unknown. */
export function countryName(code: string): string {
  try {
    return new Intl.DisplayNames(['en'], { type: 'region' }).of(code.toUpperCase()) ?? code;
  } catch {
    return code;
  }
}
