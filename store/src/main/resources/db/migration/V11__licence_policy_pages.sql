-- Journal policy pages the indexer maps since this version (indexer resource licence-pages.tsv, checked by hand on
-- 2026-12-08): three name CC BY, eight grant reuse in the words of the Budapest Open Access Initiative (code boai).
-- Forgotten; they come back only if they still do not map. Works already stored keep their licence until harvested again.
DELETE FROM licence_unmapped
WHERE lower(regexp_replace(regexp_replace(value, '^[a-z]+://|[?#].*$', '', 'gi'), '/+$', '')) IN (
  'resar.elpub.ru/jour/about/editorialpolicies',
  'www.meatjournal.ru/jour/about/editorialpolicies',
  'vr.vniro.ru/jour/about/editorialpolicies',
  'fisheriesjournal.elpub.ru/jour/about/editorialpolicies',
  'journal.gsmu.by/jour/about/editorialpolicies',
  'journal.klgtu.ru/jour/about/editorialpolicies',
  'trudy.vniro.ru/jour/about/editorialpolicies',
  'vestvfu.elpub.ru/jour/about/editorialpolicies',
  'www.geoecosreda.ru/jour/about/editorialpolicies',
  'elpub.vir.nw.ru/jour/about/editorialpolicies',
  'www.vegetables.su/jour/about/editorialpolicies');
