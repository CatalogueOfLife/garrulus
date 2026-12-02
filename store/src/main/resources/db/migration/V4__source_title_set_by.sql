-- A journal title an admin set (PATCH /api/admin/sources/{id} with a title, or a journal added by ISSN and title):
-- ADMIN keeps it from the monthly OpenAlex seeding, which otherwise refreshes the title of every journal it knows.
-- Null is a title the services gave (or a placeholder, the first ISSN, until identification finds one).
ALTER TABLE source ADD COLUMN title_set_by text CHECK (title_set_by IN ('ADMIN'));
