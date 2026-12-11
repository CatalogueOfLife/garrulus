/** The host of an http(s) URL without a leading `www.`; null for anything else. */
export function homepageHost(url?: string | null): string | null {
  if (!url) return null;
  try {
    const u = new URL(url);
    if (u.protocol !== 'http:' && u.protocol !== 'https:') return null;
    return u.hostname.replace(/^www\./i, '') || null;
  } catch {
    return null;
  }
}

/** A journal's own website, shown by its domain (the full address in the tooltip); nothing for a missing or non-web URL. */
export function HomepageLink({ url }: { url?: string | null }) {
  const host = homepageHost(url);
  if (!host || !url) return null;
  return (
    <a href={url} target="_blank" rel="noopener noreferrer nofollow" title={url} aria-label={`Journal website: ${host}`}>
      {host}<span aria-hidden="true"> ↗</span>
    </a>
  );
}
