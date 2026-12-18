-- Collections: named groups of journals, curated by admins or filled automatically by website domain
-- (docs/superpowers/specs/2026-12-18-collections-design.md, "Data" and "Automatic collections by website domain").

-- kind CURATED: an admin's collection (members added by hand, by rule or from ZOBODAT); DOMAIN: all journals of one
-- registrable domain, domain is set and unique. The slug is fixed once created (feeds, follows and links carry it).
CREATE TABLE collection (
  id bigserial PRIMARY KEY,
  slug text NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$' AND length(slug) <= 40),
  kind text NOT NULL DEFAULT 'CURATED' CHECK (kind IN ('CURATED', 'DOMAIN')),
  domain text UNIQUE,
  CHECK ((kind = 'DOMAIN') = (domain IS NOT NULL)),
  title text NOT NULL,
  description text,
  homepage text,
  title_set_by_admin boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- A journal may be in several collections. origin: who put it there; a rebuild replaces only the members of its own
-- origin.
CREATE TABLE collection_source (
  collection_id bigint NOT NULL REFERENCES collection ON DELETE CASCADE,
  source_id bigint NOT NULL REFERENCES source ON DELETE CASCADE,
  origin text NOT NULL CHECK (origin IN ('ADMIN', 'RULE', 'DOMAIN', 'ZOBODAT')),
  added_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (collection_id, source_id)
);
CREATE INDEX collection_source_source_idx ON collection_source (source_id);

-- Website domains of a curated collection: the nightly task adds every journal of these domains (origin RULE).
CREATE TABLE collection_rule (
  collection_id bigint NOT NULL REFERENCES collection ON DELETE CASCADE,
  domain text NOT NULL,
  PRIMARY KEY (collection_id, domain)
);

-- Journals an admin removed from a rule's or the ZOBODAT folder's members: a rebuild never adds them again.
CREATE TABLE collection_exclusion (
  collection_id bigint NOT NULL REFERENCES collection ON DELETE CASCADE,
  source_id bigint NOT NULL REFERENCES source ON DELETE CASCADE,
  PRIMARY KEY (collection_id, source_id)
);

-- Following a collection: target is its slug.
ALTER TABLE subscription DROP CONSTRAINT subscription_type_check;
ALTER TABLE subscription ADD CONSTRAINT subscription_type_check
  CHECK (type IN ('TAXON', 'SOURCE', 'NAME', 'TAXGROUP', 'COLLECTION'));
