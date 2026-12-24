# DoThis bot API (Cloudflare Worker)

Holds our Gemini key, counts each install's tasks, checks Google Play subscriptions.
The app never sees the key. Request bodies (screen contents) are never logged or stored.

## Plans

| Plan  | Play product                                   | Price                        | Hosted AI                          |
|-------|------------------------------------------------|------------------------------|------------------------------------|
| trial | (none)                                         | free                         | 3 tasks in total (onboarding demo) |
| plus  | `dothis_plus_monthly`, `dothis_plus_yearly`    | $7.99/mo, $59.99/yr          | none (the app calls Google with the user's key) |
| plus  | `dothis_own_it` (one-time, rechecked monthly)  | $99 once (founder), then $129 | none |
| pro   | `dothis_pro_monthly`, `dothis_pro_yearly`      | $19.99/mo, $149.99/yr        | 300 tasks per calendar month (UTC) |

Tasks on the user's own key are free and never touch this server. Plus pays for what a key can't do: unlimited
shortcuts and routines that work the phone. `dothis_byok_monthly` is Plus's old product, still honoured.
Setup runs (`X-Task-Kind: setup`, the bot fetching the user's free Gemini key) are `SETUP_TASKS` (2) per install,
never use a trial task, and work on Plus too.

A task is counted the first time the server sees its `X-Task-Id`. The task and each call are reserved before the call
goes to Google (so parallel calls can never open more tasks than the plan has), and given back if Google does not
answer it: a failed first call never uses up a task, and failed calls do not count toward the per-task cap.
A task that has started may finish even if the limit is reached meanwhile (max 400 model calls per paid task,
150 per trial task). Paid tasks are counted per Play subscription, so moving it to another install keeps the
month's count. Limits live in `wrangler.toml` `[vars]`.

Free trials: `POST /v1/register` allows 10 per minute and `REGISTRATIONS_PER_IP_PER_DAY` (10) per UTC day from one IP
(IPv6 counts per /64). Past `TRIALS_PER_HOUR` (100) new trials in an hour overall, new installs still register (and can
subscribe) but start with the trial used up.

Renewals: when a paid plan's expiry passes, the server asks Play again on the next request (at most every 15 minutes).
A renewal extends the plan; an expired, cancelled, refunded or revoked subscription drops the install to trial. While
Play is unreachable (or has not settled a renewal yet) the plan holds for up to 3 days past the expiry Play last reported.

One call's cost is capped on `/v1/openai/chat/completions`: `n` and `extra_body` are dropped (one answer), `max_tokens` /
`max_completion_tokens` are capped at `MAX_OUTPUT_TOKENS` (16384, and set to it when absent), `reasoning_effort` above
`medium` becomes `medium`, only `type: "function"` tools are allowed, at most 32 images and 1M characters of non-image text
per request (8 MB body).

## Set up (you run these; about 15 minutes)

Run everything from this `server` folder. Nothing is installed globally.

1. Create a free Cloudflare account at https://dash.cloudflare.com/sign-up.
2. `npm install`
3. `npx wrangler login` (opens the browser to authorise wrangler).
4. `npx wrangler d1 create dothis`, then paste the printed `database_id` into `wrangler.toml`.
5. `npm run db:init:remote` (applies the files in `migrations/` not applied yet; also upgrades a database that the old
   `schema.sql` created). `schema.sql` shows the whole current schema; do not apply it to a database by hand.
6. Secrets (each command asks for the value):
   - `npx wrangler secret put GEMINI_API_KEY` : a key from https://aistudio.google.com/apikey on a billed project.
   - `npx wrangler secret put TOKEN_SECRET` : a long random string, e.g. the output of
     `node -e "console.log(require('crypto').randomBytes(48).toString('base64url'))"`.
     Changing it later signs every install out (they register again and get a new trial).
   - `npx wrangler secret put PLAY_SERVICE_ACCOUNT` : paste the whole service-account JSON (see "Play setup").
     Until it is set, `/v1/purchase` answers 503 and everything else works.
7. `npm run deploy`. The API is now at `https://dothis-api.<your-subdomain>.workers.dev`.
8. Custom domain `api.thee.bot`: add `thee.bot` as a site in Cloudflare (Dashboard > Add a domain, then switch
   the domain's nameservers at your registrar to the two Cloudflare shows). Then uncomment the `routes` line in
   `wrangler.toml` and run `npm run deploy` again. Cloudflare creates the DNS record and certificate.
9. Check: `curl https://api.thee.bot/` returns `{"ok":true,...}`.

Local run: copy `.dev.vars.example` to `.dev.vars`, `npm run db:init:local`, `npm run dev` (port 8787).
Tests: `npm test`. Type check: `npm run typecheck`. Logs: `npx wrangler tail`.

### Play setup (for `/v1/purchase`)

1. Google Cloud console, in a project of yours: enable "Google Play Android Developer API".
2. IAM > Service accounts > Create; then Keys > Add key > JSON. Keep the file out of git.
3. Play Console > Users and permissions > Invite new users: the service account's email, app `bot.thee.dothis`,
   permissions "View financial data" and "Manage orders and subscriptions". It can take up to a day to work.
4. Play Console > Monetize > Subscriptions: create `dothis_plus_monthly` ($7.99), `dothis_plus_yearly` ($59.99),
   `dothis_pro_monthly` ($19.99) and `dothis_pro_yearly` ($149.99). Monetize > In-app products: create
   `dothis_own_it` ($99, one-time, not consumable).
5. `npx wrangler secret put PLAY_SERVICE_ACCOUNT` and paste the JSON.

## API contract

Base URL: `https://api.thee.bot`. All bodies are JSON. Errors are always `{"error": "<code>", ...}`.

Auth: send the install token as `Authorization: Bearer <token>`. `x-goog-api-key: <token>` is accepted too
(the Decisions client's header), so the app only swaps base URL and key.

| Method | Path | Notes |
|---|---|---|
| GET  | `/` | health check |
| POST | `/v1/register` | no auth. Returns `{token, install_id, plan, used, limit, resets_at}`. Call once per install, keep the token in encrypted storage. 10/min and 10/day per IP (IPv6 per /64); past the hourly trial cap `used` = `limit` (no free tasks). |
| GET  | `/v1/usage` | `{plan, used, limit, resets_at, expires_at?}`; `resets_at` is ISO time or null |
| POST | `/v1/purchase` | body `{purchaseToken, productId}` after a Play purchase (renewals are re-checked by the server itself). Returns the usage shape plus `expires_at`. Moves the subscription to this install (with its month's count); the previous install drops to trial. |
| GET  | `/v1/openai/models` | OpenAI-style list of hosted chat models (`data[].id`) |
| POST | `/v1/openai/chat/completions` | same body as Google's OpenAI-compatible endpoint (stream or not), with the cost caps above. Needs `X-Task-Id`. |
| POST | `/v1/decisions` | Decisions API body (`model: gemini-decision-2`). Needs `X-Task-Id`. |
| POST | `/v1/link/google` | hook for Google sign-in, answers 501 for now |

`X-Task-Id`: one id per user task (a UUID is fine; 1-128 chars of `A-Z a-z 0-9 _ -`), the same on every model
and decision call of that task, a new one for the next task (including a retry the user starts again).

Allowed models: `gemini-flash-lite-latest`, `gemini-flash-latest` (chat) and `gemini-decision-2`
(decisions). A `models/` prefix is accepted.

Errors:

| Status | `error` | Meaning / app action |
|---|---|---|
| 400 | `task_id_required`, `bad_json`, `bad_purchase_token`, `unknown_product`, `tool_not_allowed` | app bug |
| 401 | `unauthorized` | token missing/invalid or install unknown: call `/v1/register` again |
| 402 | `limit` | `{plan, used, limit, resets_at}`: out of tasks, show the plans |
| 402 | `byok` | same fields; this plan uses the user's own key, call Google directly |
| 402 | `purchase_inactive` (`state`), `purchase_invalid` | Play says not active / unknown token |
| 403 | `model_not_allowed` | model not on the list |
| 413 | `too_large` | body over 8 MB, over 32 images, or over 1M characters of text |
| 429 | `rate_limited` | `{retry_after}` seconds, also a `Retry-After` header (60 requests/min per install; registrations per IP per minute and per day) |
| 429 | `task_too_long` | `{max_calls}`: one task made its 400 model calls (150 on the trial) |
| 502 | `upstream` | our Gemini key failed; not the user's fault |
| 503 | `play_unavailable` | purchase check not configured or Google unreachable |
| 500 | `internal` | |

Other Google errors (for example 429 from Google, 500) pass through unchanged with Google's body.

## What the app changes for the hosted plan

- On first launch (or on 401): `POST /v1/register`, store `token` like an API key.
- Chat client: base URL `https://api.thee.bot/v1/openai/` instead of
  `https://generativelanguage.googleapis.com/v1beta/openai/`, API key = token (sent as `Authorization: Bearer`).
- `DecisionsClient`: URL `https://api.thee.bot/v1/decisions`, `x-goog-api-key` = token.
- Add header `X-Task-Id` to every model and decision call of a task (an OkHttp interceptor reading the current run id).
- Handle 402 `limit` (show plans with `used/limit/resets_at`) and 502 `upstream` (temporary, not a key problem).
- After a Play purchase: acknowledge it as usual, then `POST /v1/purchase`; on `byok` switch to the user's key.
  Set `obfuscatedAccountId` = `install_id` in `BillingFlowParams` (useful for support).

## Hooks left for later

- Google sign-in: `/v1/link/google` in `src/index.ts` (verify ID token, set `installs.google_sub`, move the plan).
- Trial abuse: `register()` in `src/index.ts` is where a Play Integrity check goes (reinstalls get a new trial today).
- Play Real-time developer notifications (Pub/Sub push) for instant refunds and cancellations; today the server
  re-checks a subscription with Play when its expiry passes.
