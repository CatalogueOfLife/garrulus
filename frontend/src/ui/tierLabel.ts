/** A journal's follow state as people read it ("FOLLOWED" → "Followed"); the API values stay upper case. */
const TIER_LABELS: Record<string, string> = { FOLLOWED: 'Followed', CANDIDATE: 'Candidate', EXCLUDED: 'Excluded' };

export const tierLabel = (tier: string): string => TIER_LABELS[tier] ?? tier;

/** The same in lower case, for a line of running text ("followed"). */
export const tierWord = (tier: string): string => tierLabel(tier).toLowerCase();

const LEVEL_LABELS: Record<string, string> = { TAXONOMIC: 'Taxonomic', SPECIES: 'Species', BROAD: 'Broad', NONE: 'None' };

/** A journal's level as people read it; a journal without one is "Not measured". */
export const levelLabel = (level?: string | null): string => (level ? LEVEL_LABELS[level] ?? level : 'Not measured');
