-- Paid usage is counted per Play subscription, not per install: moving a subscription to a fresh install
-- (POST /v1/purchase from another install) used to start a fresh monthly count there.
-- usage.install_id becomes usage.owner: the install id for the trial, 'sub:<sha256 of the purchase token>' for
-- paid plans. Existing rows keep their install id as owner (paid months already counted per install start
-- again under the subscription key once, after this migration).
ALTER TABLE usage RENAME COLUMN install_id TO owner;

-- Tasks are reserved before the call goes to Google: one batch inserts a new task row (while the usage row has
-- room) and counts it only if this request's row went in, recognised by its random claim id.
ALTER TABLE tasks ADD COLUMN claim TEXT;

-- rate.minute now holds the LAST minute of a fixed window (1 minute, 1 hour or 1 day), so the existing prune
-- ("window ended over 5 minutes ago") works for every window length. One-minute rows are unchanged.
