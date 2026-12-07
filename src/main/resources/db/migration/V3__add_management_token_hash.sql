-- Per-link management token, required to delete a link through the API.
--
-- Only a SHA-256 hash of the token is stored (64 lowercase hex characters); the token
-- itself is returned once, in the create response. Links created before this migration
-- have no token (NULL), so no presented token can match and they cannot be deleted
-- through the API.

ALTER TABLE short_urls
    ADD COLUMN management_token_hash VARCHAR(64);
