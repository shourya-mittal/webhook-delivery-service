-- For GET /deliveries, newest first: one index for the full list, one for ?status=.
-- id breaks ties, because deliveries of one event share the same created_at.
CREATE INDEX deliveries_newest_idx ON deliveries (created_at DESC, id DESC);
CREATE INDEX deliveries_status_newest_idx ON deliveries (status, created_at DESC, id DESC);
