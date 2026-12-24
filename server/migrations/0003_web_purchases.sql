-- Plans bought on the web (src/dodo.ts), for copies of the app that didn't come from Google Play, are kept in
-- purchases like the others, under "dodo:<id>". An install can have several (Plus once, then Pro): its plan is the
-- best of them, looked up by install.
CREATE INDEX IF NOT EXISTS purchases_install ON purchases(install_id);
