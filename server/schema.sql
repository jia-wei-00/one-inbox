-- Subscriptions are keyed by the SHA-256 of the Play purchase token; the token itself is never stored.

-- The last Google check of an active subscription, reused for an hour.
CREATE TABLE IF NOT EXISTS subscriptions (
  token_hash TEXT PRIMARY KEY,
  expiry_ms INTEGER NOT NULL,
  checked_ms INTEGER NOT NULL
);

-- Successful catch-ups per subscription per UTC month (yyyy-mm).
CREATE TABLE IF NOT EXISTS usage (
  token_hash TEXT NOT NULL,
  month TEXT NOT NULL,
  count INTEGER NOT NULL,
  PRIMARY KEY (token_hash, month)
);
