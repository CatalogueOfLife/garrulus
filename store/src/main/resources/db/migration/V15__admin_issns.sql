-- M6d: ISSNs an admin added or removed by hand stay so: seeding, identification and folds keep them
-- ((incoming + kept + added) - removed, SourceMapper.xml fragment issnSet).
ALTER TABLE source ADD COLUMN issns_added_by_admin text[] NOT NULL DEFAULT '{}';
ALTER TABLE source ADD COLUMN issns_removed_by_admin text[] NOT NULL DEFAULT '{}';
