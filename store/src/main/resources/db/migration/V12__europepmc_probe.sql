-- What a Europe PMC search said about a DOI, kept a few days (garrulus.content.europepmc-probe.ttl, 3d): RESOLVE_CONTENT
-- asks Europe PMC for the DOIs of the next queued works in one search (DOI:"a" OR DOI:"b") instead of one search per
-- work and route. key is the DOI stripped and in lower case; found is false when Europe PMC has no record of it. The
-- abstract (Europe PMC's HTML) is kept only for a work that had none when it was asked: only the top-up reads it.
-- Purged daily; nothing else refers to it.
CREATE TABLE europepmc_probe (
  key text PRIMARY KEY,
  found boolean NOT NULL,
  pmcid text,
  pmid text,
  open_access boolean NOT NULL DEFAULT false,
  abstract_html text,
  probed_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX europepmc_probe_probed_at_idx ON europepmc_probe (probed_at);
