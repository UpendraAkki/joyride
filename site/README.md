# dothis.bot

The app's page, its download, `/privacy`, `/terms` and `/do` (tasks shared as links). One small Cloudflare Worker
(`src/worker.ts`) and the files in `public/`.

- **A new version needs nothing here.** The page reads `latest.json` of the newest published GitHub release, which the
  Release workflow makes, and shows that version, its size and its date within five minutes. `/download` gives that file.
- **Prices** come from `server/prices.json`, in rupees for visitors from India and in dollars for everyone else.
- **The rest of dothis.bot** belongs to the AI team for startups, another worker on the same domain. Whatever is not listed
  above goes there untouched (`/api/*`, `/release/*`, ...). Its page is at `/team`.
- `public/privacy.html` is the same file as `app/src/main/assets/privacy.html`; a unit test keeps them equal.
- `CERT_SHA256` in `wrangler.toml` is the release key's certificate: with it, shared links open the app directly.

From the `server` folder: `npm run site:dev` to look at it, `npm run site:deploy` to put it online.
