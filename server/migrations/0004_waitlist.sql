-- People who left their email on dothis.bot to hear when the app is in a store (site/src/worker.ts, POST /join).
-- The country tells which store to go to next. Nothing else is kept.
CREATE TABLE IF NOT EXISTS waitlist (
  email TEXT PRIMARY KEY,
  country TEXT,
  joined_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS waitlist_joined ON waitlist (joined_at);
