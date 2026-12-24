-- Receivers that want webhooks.
CREATE TABLE endpoints (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name        text,
  url         text        NOT NULL,
  secret      text        NOT NULL,               -- HMAC signing secret
  event_types text[]      NOT NULL DEFAULT '{}',  -- empty = receives every type
  active      boolean     NOT NULL DEFAULT true,
  created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE events (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  idempotency_key text UNIQUE,                    -- NULLs never conflict, so the key is optional
  type            text        NOT NULL,
  payload         jsonb       NOT NULL,
  created_at      timestamptz NOT NULL DEFAULT now()
);

-- One row per (event, endpoint). This table is also the work queue.
CREATE TABLE deliveries (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id        uuid        NOT NULL REFERENCES events (id) ON DELETE CASCADE,
  endpoint_id     uuid        NOT NULL REFERENCES endpoints (id) ON DELETE CASCADE,
  -- PENDING: waiting for next_attempt_at     IN_FLIGHT: claimed until locked_until
  -- SUCCEEDED: receiver returned 2xx         DEAD: out of attempts, can be replayed
  status          text        NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING', 'IN_FLIGHT', 'SUCCEEDED', 'DEAD')),
  attempt_count   int         NOT NULL DEFAULT 0,
  next_attempt_at timestamptz NOT NULL DEFAULT now(),
  locked_until    timestamptz,                    -- lease: another worker may take over after this
  claim_token     uuid,                           -- new for each claim, so a stale worker can't save its result
  last_error      text,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (event_id, endpoint_id)
);

-- Partial index: covers only unfinished work, so it stays small as history grows.
CREATE INDEX deliveries_due_idx ON deliveries (next_attempt_at)
  WHERE status IN ('PENDING', 'IN_FLIGHT');

-- One row per HTTP attempt.
CREATE TABLE attempts (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  delivery_id  uuid        NOT NULL REFERENCES deliveries (id) ON DELETE CASCADE,
  attempted_at timestamptz NOT NULL DEFAULT now(),
  status_code  int,                               -- NULL when no response arrived
  error        text,
  duration_ms  int         NOT NULL
);

CREATE INDEX attempts_delivery_idx ON attempts (delivery_id);
