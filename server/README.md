# DoThis bot API (Cloudflare Worker)

Holds our Gemini key, counts each install's tasks, checks what people bought in Google Play or in the web shop.
The app never sees the key. Request bodies (screen contents) are never logged or stored.

## Plans

| Plan  | Product                                        | Price                        | Hosted AI                          |
|-------|------------------------------------------------|------------------------------|------------------------------------|
| trial | (none)                                         | free                         | 3 tasks in total (onboarding demo) |
| plus  | `dothis_plus_monthly`, `dothis_plus_yearly`    | $7.99/mo, $59.99/yr          | none (the app calls Google with the user's key) |
| plus  | `dothis_own_it` (one-time)                     | $99 once (founder), then $129 | none |
| pro   | `dothis_pro_monthly`, `dothis_pro_yearly`      | $19.99/mo, $149.99/yr        | 300 tasks per calendar month (UTC) |
| (no plan) | `dothis_pack_60` (one-time, web shop only) | Rs 199 once in India; $2.99 elsewhere | 60 tasks, no end date |

`dothis_pack_60` is a pack of tasks, not a plan: it changes no plan and ends no subscription. Its tasks come after the
plan's own (the 3 free ones, or Pro's month), the oldest pack first, and are counted per pack (usage row
`pack:<hash>`/`pack`), so the code on its receipt moves what is left to another phone and never a new sixty. A refund
takes it away. A pack task makes at most `MAX_CALLS_PER_TRIAL_TASK` model calls, like a free one. It never unlocks
shortcuts or routines. The app offers it only when `/v1/config` lists it, so it is on sale once it is in `DODO_PRODUCTS`.

Tasks on the user's own key are free and never touch this server. Plus pays for what a key can't do: unlimited
shortcuts and routines that work the phone. `dothis_byok_monthly` is Plus's old product, still honoured.
Setup runs (`X-Task-Kind: setup`, the bot fetching the user's free Gemini key) are `SETUP_TASKS` (2) per install, of
at most `MAX_CALLS_PER_SETUP_TASK` (80) model calls, never use a trial task, and work on Plus too.

A task is counted the first time the server sees its `X-Task-Id`. The task and each call are reserved before the call
goes to Google (so parallel calls can never open more tasks than the plan has), and given back if Google does not
answer it: a failed first call never uses up a task, and failed calls do not count toward the per-task cap.
A task that has started may finish even if the limit is reached meanwhile (max 400 model calls per paid task,
150 per trial task). Paid tasks are counted per subscription, so moving it to another install keeps the
month's count. An install can have several purchases; its plan is the best of them (Pro before Plus, then the one that
runs longest), so Plus bought for good is back when Pro ends. Limits live in `wrangler.toml` `[vars]`.

What is free: `REGISTRATIONS_PER_IP_PER_DAY` (30) new installs per UTC day from one IP (IPv6 counts per /64) and
`TRIALS_PER_HOUR` (100) an hour overall get the trial and the setup runs. Past that an install still registers, with both
used up, so its owner can buy a plan or bring one back: in a mobile network many phones share one address. More than 10
installs a minute, or 20 times the daily share, from one IP are refused.

Renewals: when a paid plan's expiry passes, the server asks its shop again on the next request (at most every 15
minutes). A renewal extends the plan; an expired, cancelled, refunded or revoked subscription drops the install to trial.
While the shop is unreachable (or has not settled a renewal yet) the plan holds for up to 3 days past the expiry it last
reported. A renewal that fails in the web shop holds it 3 days past what was paid, then the plan waits for its buyer. The
web shop also tells us about every change by itself (see "Web shop").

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
6. `SALES = "play"` (or `"web,play"`) in `wrangler.toml`, then deploy.

### Web shop (for copies of the app that did not come from Google Play)

[Dodo Payments](https://dodopayments.com) is the seller: it takes the payment, pays the tax in each country and sends the
receipt. The code is `src/dodo.ts`. We keep no email and nothing about how people pay, only the ID of what they bought.

1. Put the pages of `site/` online: Dodo looks at the website before it takes live payments, and wants the prices, the
   terms and how money is given back on it (`site/terms.html`), beside the privacy page. It approves every domain by
   itself, also the one buyers come back to: `PAID_URL` is on dothis.bot, so that one domain is enough.
2. Open an account, pass its checks (identity, bank) and ask its support whether an app that works the phone for people
   may be sold there.
3. Products: create the five plans from the table above with the same prices, and switch on **tax inclusive pricing** for each:
   the app says that its price is all that is paid. Subscriptions repeat monthly or yearly; `dothis_own_it` is a one-time
   product, and so is the pack `dothis_pack_60` (add `"dothis_pack_60":199` to India's `WEB_PRICES`). For other currencies set local prices there and the same numbers in `WEB_PRICES` here:
   `{"IN":{"currency":"INR","dothis_plus_yearly":2499,"dothis_own_it":4999}}`. The app shows US dollars for every country
   that is not listed.
4. Try all of it on a server of its own first, see below.
   `node scripts/shop.mjs live` makes the products, the rupee prices and the webhook from `prices.json`, and prints the
   values for step 5. `node scripts/go-live.mjs` then gives the server its keys.
5. `wrangler.toml`: `DODO_PRODUCTS = "dothis_plus_monthly=pdt_...,dothis_plus_yearly=pdt_...,..."`, `DODO_PORTAL` = the
   customer portal's login page, `SALES = "web"`.
6. Webhook: address `https://api.thee.bot/v1/webhooks/dodo`, events `payment.succeeded`, `refund.succeeded`, all
   `subscription.*` and all `dispute.*`.
7. `npx wrangler secret put DODO_API_KEY` and `npx wrangler secret put DODO_WEBHOOK_SECRET`, `npm run db:init:remote`,
   then `npm run deploy`.

#### Try the web shop

With test keys on the live server everybody could get a plan with a test card, and those plans would stay. So there is a
second one, `wrangler.test.toml`, with its own database:

1. `npx wrangler d1 create dothis-test`, paste the `database_id` into `wrangler.test.toml`, then
   `npx wrangler d1 migrations apply dothis-test --remote -c wrangler.test.toml`.
2. In Dodo's test mode: the six products and the webhook, with the address of the test server
   (`https://dothis-api-test.<your-subdomain>.workers.dev/v1/webhooks/dodo`). Its product IDs go into `wrangler.test.toml`.
3. `npx wrangler secret put <NAME> -c wrangler.test.toml` for `GEMINI_API_KEY`, `TOKEN_SECRET` (another one than the live
   server's), `DODO_API_KEY` and `DODO_WEBHOOK_SECRET` (the test ones), then `npx wrangler deploy -c wrangler.test.toml`.
4. A copy of the app that uses it: `gradlew assembleDemo -PhostedBase=https://dothis-api-test.<your-subdomain>.workers.dev/v1/ -Pstore=site`.
5. Buy each product once with a test card, refund one, cancel one, change from Pro to Plus and back, let a renewal fail,
   and look at Settings in the app each time. Dodo's docs leave open what a subscription's next date means after a renewal
   failed, so there the server reckons from the newest payment: look at that one twice.

How it works: the app opens a checkout (`/v1/checkout`) and shows it in a browser tab. The shop's signed message says
that something happened to a purchase; the server then reads that purchase from the shop's API and notes what is true
now, so messages that repeat, come late or in the wrong order do no harm. Should a message get lost, the app asks about
its own checkout (`/v1/checkout/check`), and a renewal is asked for when the plan's date has passed. A subscription is
judged by its newest payment. A new subscription lets the ones it takes the place of end with the period that is paid, or
at once where a renewal had failed. Money that goes back (refund in full, dispute) ends the plan and stops the next
charge. A sample message from the shop's dashboard gets a 503, because the payment in it doesn't exist.

## API contract

Base URL: `https://api.thee.bot`. All bodies are JSON. Errors are always `{"error": "<code>", ...}`.

Auth: send the install token as `Authorization: Bearer <token>`. `x-goog-api-key: <token>` is accepted too
(the Decisions client's header), so the app only swaps base URL and key.

`X-Shop: web` says that this copy of the app sells on the web; without it (or with `play`) it sells in Google Play.
`sales` in the answers is about that shop.

| Method | Path | Notes |
|---|---|---|
| GET  | `/` | health check |
| POST | `/v1/register` | no auth. Returns `{token, install_id, plan, used, limit, resets_at}`. Call once per install, keep the token in encrypted storage. 10/min per IP; past the day's share of its IP or the hourly trial cap `used` = `limit` (nothing free). |
| GET  | `/v1/config` | no auth. `{sales}`; for the web shop also `prices` (`{currency, <product>: number}` where they differ from the US dollar prices, else null), `portal` (where buyers find their code, or null) and `products` (the IDs that can be bought now) |
| GET  | `/v1/app-update` | no auth. The website copy's code update: `{version, bundle?: {url, sha256, size?}}`. The app brings `bundle` down once at its first open, checks its SHA-256, and loads it; Accessibility and notification access turn on. |
| GET  | `/v1/usage` | `{plan, used, limit, resets_at, sales, expires_at?, bought?, pack_tasks?}`; `resets_at` is ISO time or null. `pack_tasks`: the tasks of the packs they have, used or not, which are part of `limit` (and what is used of them part of `used`). `bought`: `{product, shop, code?, goes_on, at?}`, where `goes_on` is `renews` or `ends` (`at`), `for_good`, or `unpaid` (a renewal didn't go through) |
| POST | `/v1/purchase` | body `{purchaseToken, productId}` after a Play purchase (renewals are re-checked by the server itself). Returns what `/v1/usage` does. Moves the subscription to this install (with its month's count); the previous install drops to trial. |
| POST | `/v1/checkout` | body `{productId}`. Opens a web checkout: `{id, url}`. 403 `not_on_sale` (always for a copy that sells in Google Play), 409 `already_bought` (the same subscription, or Plus for whoever has it for good) |
| POST | `/v1/checkout/check` | body `{id}`. Asks the web shop about that checkout and returns what `/v1/usage` does, with `done`: whether it is paid |
| POST | `/v1/restore` | body `{code}`: the ID of a payment (on the receipt) or subscription. Moves the plan to this install, like `/v1/purchase`. 404 `unknown_code`, 402 `purchase_inactive`; 10 per hour |
| POST | `/v1/manage` | body `{}`. `{url}`: the web shop's page for this plan (receipts, card, cancel), signed in on the install that bought it, `DODO_PORTAL` on one that got it by its code. 404 `nothing_bought` (also for a copy that sells in Google Play) |
| POST | `/v1/webhooks/dodo` | the web shop's messages, signed |
| GET  | `/paid` | where a web checkout ends: a page that leads back to the app |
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
| 400 | `task_id_required`, `bad_json`, `bad_purchase_token`, `unknown_product`, `bad_checkout`, `tool_not_allowed` | app bug |
| 401 | `unauthorized` | token missing/invalid or install unknown: call `/v1/register` again |
| 402 | `limit` | `{plan, used, limit, resets_at}`: out of tasks, show the plans |
| 402 | `byok` | same fields; this plan uses the user's own key, call Google directly |
| 402 | `purchase_inactive` (`state`), `purchase_invalid` | the shop says not active / unknown token |
| 403 | `model_not_allowed` | model not on the list |
| 413 | `too_large` | body over 8 MB, over 32 images, or over 1M characters of text |
| 429 | `rate_limited` | `{retry_after}` seconds, also a `Retry-After` header (60 requests/min per install; registrations per IP per minute and per day) |
| 429 | `task_too_long` | `{max_calls}`: one task made its 400 model calls (150 on the trial, 80 in a setup run) |
| 502 | `upstream` | our Gemini key failed; not the user's fault |
| 503 | `play_unavailable`, `shop_unavailable` | purchase check not configured, or the shop unreachable |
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
