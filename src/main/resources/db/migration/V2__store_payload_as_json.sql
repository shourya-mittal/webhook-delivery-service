-- jsonb rejects some valid JSON (the \u0000 escape, very large numbers) and reorders keys.
-- json keeps the text as it was sent. We never search inside payloads, so we lose nothing.
ALTER TABLE events ALTER COLUMN payload TYPE json;
