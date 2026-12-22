-- The retention cleanup deletes click events older than a cutoff across all links. This
-- index lets it find them directly instead of scanning the whole table. The existing
-- (short_url_id, clicked_at) index cannot serve a query that does not filter on the link.

CREATE INDEX click_events_clicked_at_idx ON click_events (clicked_at);
