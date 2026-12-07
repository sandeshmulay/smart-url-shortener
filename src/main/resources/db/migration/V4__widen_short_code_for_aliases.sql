-- Custom aliases may be up to 30 characters; generated codes stay at 6.
-- Widening a VARCHAR only changes the catalog in PostgreSQL: no table rewrite, and the
-- unique constraint on short_code is kept.

ALTER TABLE short_urls
    ALTER COLUMN short_code TYPE VARCHAR(30);
