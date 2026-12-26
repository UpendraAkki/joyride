-- DoThis bot API: the whole schema after every file in migrations/ (for reading).
-- Create or upgrade a database with the migrations, not this file:
--   npm run db:init:remote   (npx wrangler d1 migrations apply dothis --remote)
-- test/store.test.ts checks that this file and the migrations give the same tables.

-- One row per app install (anonymous). google_sub is the hook for a later Google sign-in.
CREATE TABLE IF NOT EXISTS installs (
  id              TEXT PRIMARY KEY,
  created_at      INTEGER NOT NULL,           -- unix ms
  plan            TEXT NOT NULL DEFAULT 'trial', -- trial | pro | plus (byok: plus's old name)
  plan_expires_at INTEGER,                    -- unix ms; once passed, the shop is asked again (renewal or the end)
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
  calls       INTEGER NOT NULL DEFAULT 0,     -- model calls reserved for this task (failed ones are given back)
  claim       TEXT,                           -- random id of the request that created the row (see store.reserveCall)
  PRIMARY KEY (install_id, task_id)
);

-- Counters per owner per period. owner = the install id for the trial ('trial' period, the lifetime demo
-- allowance), or 'sub:<sha256 of the purchase token>' for paid plans ('YYYY-MM'), so a subscription keeps its
-- month's count when it moves to another install.
CREATE TABLE IF NOT EXISTS usage (
  owner         TEXT NOT NULL,
  period        TEXT NOT NULL,
  tasks         INTEGER NOT NULL DEFAULT 0,
  calls         INTEGER NOT NULL DEFAULT 0,
  input_tokens  INTEGER NOT NULL DEFAULT 0,
  output_tokens INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (owner, period)
);

-- What people bought: Play purchase tokens, or 'dodo:<id>' for the web shop. A purchase belongs to one install at a
-- time (the latest that sent it, or its code). An install can have several: its plan is the best of them.
CREATE TABLE IF NOT EXISTS purchases (
  purchase_token TEXT PRIMARY KEY,
  install_id     TEXT NOT NULL,
  product_id     TEXT NOT NULL,
  expires_at     INTEGER NOT NULL,              -- the expiry the shop last reported (0: off)
  state          TEXT NOT NULL,
  updated_at     INTEGER NOT NULL               -- when the shop was last asked
);
CREATE INDEX IF NOT EXISTS purchases_install ON purchases(install_id);

-- Fixed-window counters for rate limits and caps. minute = the LAST minute (since the epoch) of the window.
-- key = install id (per minute), 'ip:<hmac>' (registrations per minute), 'ipday:<hmac>' (registrations per UTC
-- day), 'trials' (new trials per hour). IPv6 addresses count by their /64.
CREATE TABLE IF NOT EXISTS rate (
  key    TEXT NOT NULL,
  minute INTEGER NOT NULL,
  count  INTEGER NOT NULL,
  PRIMARY KEY (key, minute)
);

-- People who left their email on dothis.bot to hear when the app is in a store (site/src/worker.ts, POST /join).
-- The country tells which store to go to next. Nothing else is kept.
CREATE TABLE IF NOT EXISTS waitlist (
  email TEXT PRIMARY KEY,
  country TEXT,
  joined_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS waitlist_joined ON waitlist (joined_at);
