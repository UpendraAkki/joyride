-- The first schema of the DoThis bot API (what schema.sql created before migrations/ existed).
-- Safe on a database that schema.sql already set up (IF NOT EXISTS everywhere).

-- One row per app install (anonymous). google_sub is the hook for a later Google sign-in.
CREATE TABLE IF NOT EXISTS installs (
  id              TEXT PRIMARY KEY,
  created_at      INTEGER NOT NULL,           -- unix ms
  plan            TEXT NOT NULL DEFAULT 'trial', -- trial | pro | byok
  plan_expires_at INTEGER,                    -- unix ms; pro/byok fall back to trial after this
  product_id      TEXT,
  purchase_token  TEXT,
  google_sub      TEXT
);
CREATE INDEX IF NOT EXISTS installs_google_sub ON installs(google_sub);

-- Every task id an install has used. A task id seen for the first time counts as one task.
CREATE TABLE IF NOT EXISTS tasks (
  install_id  TEXT NOT NULL,
  task_id     TEXT NOT NULL,
  period      TEXT NOT NULL,                  -- 'trial' or 'YYYY-MM' it was counted in
  created_at  INTEGER NOT NULL,
  calls       INTEGER NOT NULL DEFAULT 0,     -- model calls made for this task
  PRIMARY KEY (install_id, task_id)
);

-- Counters per install per period ('trial' for the lifetime demo allowance, 'YYYY-MM' for paid months).
CREATE TABLE IF NOT EXISTS usage (
  install_id    TEXT NOT NULL,
  period        TEXT NOT NULL,
  tasks         INTEGER NOT NULL DEFAULT 0,
  calls         INTEGER NOT NULL DEFAULT 0,
  input_tokens  INTEGER NOT NULL DEFAULT 0,
  output_tokens INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (install_id, period)
);

-- Play purchase tokens; a token belongs to one install at a time (the latest that sent it).
CREATE TABLE IF NOT EXISTS purchases (
  purchase_token TEXT PRIMARY KEY,
  install_id     TEXT NOT NULL,
  product_id     TEXT NOT NULL,
  expires_at     INTEGER NOT NULL,
  state          TEXT NOT NULL,
  updated_at     INTEGER NOT NULL
);

-- Fixed one-minute windows for rate limiting. key = install id, or 'ip:<hmac>' for /v1/register.
CREATE TABLE IF NOT EXISTS rate (
  key    TEXT NOT NULL,
  minute INTEGER NOT NULL,
  count  INTEGER NOT NULL,
  PRIMARY KEY (key, minute)
);
