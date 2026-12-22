// DoThis bot API on Cloudflare Workers. Routes are listed in README.md (API contract).
// Never log request or response bodies: they carry the user's screen contents.
import { int, list, type Env } from "./env";
import {
  DAY_MINUTES,
  HOUR_MINUTES,
  ONE_TIME_RECHECK_MS,
  SETUP_PERIOD,
  effectivePlan,
  ipRateKey,
  maxCalls,
  minuteBucket,
  ownKeyRefusal,
  paidPlan,
  period,
  productKind,
  productPlan,
  refusal,
  salesOpen,
  secondsUntil,
  setupRefusal,
  taskKind,
  taskLimit,
  usageView,
  validTaskId,
  windowEnd,
  type Limits,
  type Plan,
} from "./plans";
import { BadRequest, DEFAULT_MAX_OUTPUT_TOKENS, MAX_BODY_BYTES, forward, prepare, type Forwarded, type Route } from "./proxy";
import { PlayError, verifyProduct, verifySubscription, type SubscriptionStatus } from "./play";
import * as store from "./store";
import { hmacHex, sha256Hex, signToken, verifyToken } from "./token";

const REGISTER_PER_MINUTE_PER_IP = 10;
/** Play unreachable, or a renewal it has not settled yet: a paid plan holds this long past the expiry Play last reported. */
const PLAY_GRACE_MS = 3 * 86_400_000;
/** An expired paid plan is checked with Play again at most this often. */
const PLAY_RECHECK_MS = 15 * 60_000;
/** Subscription states after which the plan is over (a refund or revocation ends as EXPIRED). */
const PLAY_ENDED = new Set([
  "SUBSCRIPTION_STATE_EXPIRED",
  "SUBSCRIPTION_STATE_CANCELED",
  "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED",
  "UNKNOWN_TO_PLAY",
]);
/** States in which Play is still renewing: an expiry that just passed is not the end yet. */
const PLAY_RENEWING = new Set(["SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD"]);

function err(status: number, error: string, extra: Record<string, unknown> = {}, headers?: HeadersInit): Response {
  return Response.json({ error, ...extra }, { status, headers });
}

/** Logs a failed step by its message only (never a body) instead of failing the request. */
async function quietly(what: string, run: () => Promise<unknown>): Promise<void> {
  try {
    await run();
  } catch (e) {
    console.error(what, e instanceof Error ? e.message : String(e));
  }
}

function limitsOf(env: Env): Limits {
  return {
    trialTasks: int(env.TRIAL_TASKS, 3),
    proTasksPerMonth: int(env.PRO_TASKS_PER_MONTH, 300),
    maxCallsPerTask: int(env.MAX_CALLS_PER_TASK, 400),
    maxCallsPerTrialTask: int(env.MAX_CALLS_PER_TRIAL_TASK, 150),
    setupTasks: int(env.SETUP_TASKS, 2),
  };
}

/** The install id from `Authorization: Bearer <token>` or `x-goog-api-key: <token>` (the Decisions client's header). */
async function authenticate(req: Request, env: Env): Promise<string | null> {
  const auth = req.headers.get("authorization");
  const raw = auth?.toLowerCase().startsWith("bearer ") ? auth.slice(7).trim() : req.headers.get("x-goog-api-key")?.trim();
  if (!raw) return null;
  const payload = await verifyToken(raw, env.TOKEN_SECRET);
  return payload?.iid ?? null;
}

/** A 429 once `key` passed `limit` hits in the current fixed window of `minutes`. */
async function rateLimited(env: Env, key: string, limit: number, minutes: number, now: number): Promise<Response | null> {
  const end = windowEnd(now, minutes);
  const count = await store.hitRate(env.DB, key, end);
  if (count <= limit) return null;
  const retry = secondsUntil(end, now);
  return err(429, "rate_limited", { retry_after: retry }, { "retry-after": String(retry) });
}

interface Caller {
  installId: string;
  plan: Plan;
  install: store.InstallRow;
  /** Whose usage row counts: the install on the trial, the subscription on a paid plan (it may move installs). */
  owner: string;
  period: string;
}

/** The usage owner of a paid plan: one per Play subscription. */
async function subscriptionOwner(purchaseToken: string): Promise<string> {
  return `sub:${await sha256Hex(purchaseToken)}`;
}

/**
 * A paid plan past its stored expiry is checked with Play again: a renewal extends it, a lapse, refund or
 * revocation ends it. If Play cannot answer (or has not settled a renewal yet), the plan holds for up to
 * PLAY_GRACE_MS past the expiry Play last reported, and Play is asked again every PLAY_RECHECK_MS meanwhile.
 */
async function recheckPlan(env: Env, install: store.InstallRow, now: number): Promise<store.InstallRow> {
  const { plan, purchase_token: token, product_id: productId, plan_expires_at: expires } = install;
  if (!paidPlan(plan) || !token || !productId) return install;
  if (expires != null && expires > now) return install;
  const purchase = await store.getPurchase(env.DB, token);
  if (purchase && now - purchase.updated_at < PLAY_RECHECK_MS) return install;

  let status: SubscriptionStatus | null;
  try {
    status = await playStatus(env, productId, token, now);
  } catch (e) {
    if (e instanceof PlayError && e.status === 402) {
      status = { active: false, expiresAt: 0, state: "UNKNOWN_TO_PLAY", needsAck: false };
    } else {
      console.error("play recheck", e instanceof Error ? e.message : String(e));
      status = null;
    }
  }
  if (status?.active) {
    await store.renewPlan(env.DB, install.id, token, status.expiresAt, status.state, now);
    return { ...install, plan_expires_at: status.expiresAt };
  }
  if (status && PLAY_ENDED.has(status.state)) {
    await store.endPlan(env.DB, install.id, token, status.state, now);
    return { ...install, plan: "trial", plan_expires_at: null, product_id: null, purchase_token: null };
  }
  // Unreachable or still renewing: grace. Anything else (on hold, paused): no plan now, asked again later.
  const paidUntil = purchase?.expires_at ?? expires ?? 0;
  const until = status == null || PLAY_RENEWING.has(status.state) ? Math.min(paidUntil + PLAY_GRACE_MS, now + PLAY_RECHECK_MS) : 0;
  const holds = until > now;
  await store.holdPlan(env.DB, install.id, token, holds ? until : null, status?.state ?? null, now);
  return holds ? { ...install, plan_expires_at: until } : install;
}

/**
 * What Play says about a purchase, in the subscription shape. A one-time product (Own it) that is still bought
 * runs ONE_TIME_RECHECK_MS from now (then it is checked again, so a refund ends it); a refunded or cancelled one is
 * EXPIRED, and one still pending is not active yet.
 */
async function playStatus(env: Env, productId: string, purchaseToken: string, now: number): Promise<SubscriptionStatus> {
  if (productKind(productId) === "inapp") {
    const p = await verifyProduct(env.PLAY_SERVICE_ACCOUNT, env.PLAY_PACKAGE_NAME, productId, purchaseToken);
    if (p.active) return { active: true, expiresAt: now + ONE_TIME_RECHECK_MS, state: "SUBSCRIPTION_STATE_ACTIVE", needsAck: false };
    const state = p.state === "CANCELED" ? "SUBSCRIPTION_STATE_EXPIRED" : "SUBSCRIPTION_STATE_PENDING";
    return { active: false, expiresAt: 0, state, needsAck: false };
  }
  return verifySubscription(env.PLAY_SERVICE_ACCOUNT, env.PLAY_PACKAGE_NAME, productId, purchaseToken);
}

/** Authenticates, rate-limits and loads the install. Returns a Response on failure. */
async function caller(req: Request, env: Env, now: number): Promise<Caller | Response> {
  const installId = await authenticate(req, env);
  if (!installId) return err(401, "unauthorized", { message: "Missing or invalid token. Call POST /v1/register." });
  const limited = await rateLimited(env, installId, int(env.RATE_PER_MINUTE, 60), 1, now);
  if (limited) return limited;
  const found = await store.getInstall(env.DB, installId);
  if (!found) return err(401, "unauthorized", { message: "Unknown install. Call POST /v1/register." });
  const install = await recheckPlan(env, found, now);
  const plan = effectivePlan(install.plan, install.plan_expires_at, now);
  const owner = plan !== "trial" && install.purchase_token ? await subscriptionOwner(install.purchase_token) : installId;
  return { installId, install, plan, owner, period: period(plan, now) };
}

/**
 * Whether a new install gets the free trial: at most REGISTRATIONS_PER_IP_PER_DAY installs per IP (IPv6 by /64)
 * per UTC day are created at all, and at most TRIALS_PER_HOUR new trials are handed out per hour overall. Past the
 * hourly cap an install is still created (so it can subscribe) but its trial starts used up.
 */
async function register(req: Request, env: Env, now: number): Promise<Response> {
  const ip = req.headers.get("cf-connecting-ip") ?? "unknown";
  const ipKey = await hmacHex(ipRateKey(ip), env.TOKEN_SECRET);
  const limited =
    (await rateLimited(env, `ip:${ipKey}`, REGISTER_PER_MINUTE_PER_IP, 1, now)) ??
    (await rateLimited(env, `ipday:${ipKey}`, int(env.REGISTRATIONS_PER_IP_PER_DAY, 10), DAY_MINUTES, now));
  if (limited) return limited;
  // HOOK (abuse): verify a Play Integrity token from the body here before handing out a new trial.
  const limits = limitsOf(env);
  const trials = await store.hitRate(env.DB, "trials", windowEnd(now, HOUR_MINUTES));
  const used = trials <= int(env.TRIALS_PER_HOUR, 100) ? 0 : limits.trialTasks;
  const installId = crypto.randomUUID();
  await store.createInstall(env.DB, installId, now, used);
  const token = await signToken({ iid: installId, iat: Math.floor(now / 1000) }, env.TOKEN_SECRET);
  return Response.json({ token, install_id: installId, ...usageView("trial", used, limits, now), sales: salesOpen(env.SALES) });
}

async function usage(c: Caller, env: Env, now: number): Promise<Response> {
  const used = await store.tasksUsed(env.DB, c.owner, c.period);
  const body: Record<string, unknown> = { ...usageView(c.plan, used, limitsOf(env), now), sales: salesOpen(env.SALES) };
  if (c.plan !== "trial" && c.install.plan_expires_at) body.expires_at = new Date(c.install.plan_expires_at).toISOString();
  return Response.json(body);
}

async function purchase(req: Request, c: Caller, env: Env, now: number): Promise<Response> {
  let body: { purchaseToken?: unknown; productId?: unknown };
  try {
    body = await req.json();
  } catch {
    return err(400, "bad_json");
  }
  const { purchaseToken, productId } = body;
  if (typeof purchaseToken !== "string" || !purchaseToken || purchaseToken.length > 4096) return err(400, "bad_purchase_token");
  const plan = typeof productId === "string" ? productPlan(productId) : null;
  if (!plan || typeof productId !== "string") return err(400, "unknown_product");
  try {
    const status = await playStatus(env, productId, purchaseToken, now);
    if (!status.active) return err(402, "purchase_inactive", { state: status.state });
    await store.applyPurchase(env.DB, c.installId, purchaseToken, productId, plan, status.expiresAt, status.state, now);
    const used = await store.tasksUsed(env.DB, await subscriptionOwner(purchaseToken), period(plan, now));
    return Response.json({ ...usageView(plan, used, limitsOf(env), now), expires_at: new Date(status.expiresAt).toISOString() });
  } catch (e) {
    if (e instanceof PlayError) return err(e.status, e.status === 402 ? "purchase_invalid" : "play_unavailable", { message: e.message });
    throw e;
  }
}

async function proxy(req: Request, route: Route, c: Caller, env: Env, ctx: ExecutionContext, now: number): Promise<Response> {
  const taskId = req.headers.get("x-task-id");
  if (!validTaskId(taskId)) return err(400, "task_id_required", { message: "Send X-Task-Id: one id per task (1-128 of A-Z a-z 0-9 _ -)." });
  const length = Number(req.headers.get("content-length") ?? 0);
  if (length > MAX_BODY_BYTES) return err(413, "too_large");

  const limits = limitsOf(env);
  // The bot fetching the person's own free Gemini key: a few per install, on any plan, never a demo task.
  const setup = taskKind(req.headers.get("x-task-kind")) === "setup";
  if (c.plan === "plus" && !setup) {
    const r = ownKeyRefusal(limits, now);
    return Response.json(r.body, { status: r.status });
  }
  // The task and the call are reserved BEFORE anything goes to Google, in single statements, so parallel calls
  // cannot open more tasks or make more calls than the plan allows.
  const slot: store.Slot = setup
    ? { installId: c.installId, taskId, owner: c.installId, period: SETUP_PERIOD }
    : { installId: c.installId, taskId, owner: c.owner, period: c.period };
  const reserved = await store.reserveCall(env.DB, {
    ...slot,
    taskLimit: setup ? limits.setupTasks : taskLimit(c.plan, limits),
    maxCalls: setup ? limits.maxCallsPerTrialTask : maxCalls(c.plan, limits),
    now,
  });
  const refused = setup ? setupRefusal(reserved, limits) : refusal(c.plan, reserved, limits, now);
  if (refused) return Response.json(refused.body, { status: refused.status });
  // A call Google does not answer gives its reservation back: a failed first call never uses up a task.
  const release = () => quietly("release", () => store.releaseCall(env.DB, slot, reserved.kind === "task"));

  let fwd: Forwarded;
  try {
    const raw = await req.text();
    if (raw.length > MAX_BODY_BYTES) throw new BadRequest("too_large", "Request body is too large", 413);
    const maxOutput = int(env.MAX_OUTPUT_TOKENS, DEFAULT_MAX_OUTPUT_TOKENS);
    fwd = await forward(prepare(route, raw, env.GEMINI_API_KEY, list(env.CHAT_MODELS), list(env.DECISION_MODELS), maxOutput));
  } catch (e) {
    await release();
    if (e instanceof BadRequest) return err(e.status, e.code, { message: e.message });
    throw e;
  }
  if (!fwd.ok) {
    await release();
    return fwd.response;
  }
  // Google answered and bills it: bookkeeping from here on never turns that answer into an error (an error would
  // make the app retry, and Google would bill the same call again).
  ctx.waitUntil(
    quietly("meter", async () => {
      const t = await fwd.tokens;
      await store.bumpUsage(env.DB, c.owner, c.period, { calls: 1, input: t.input, output: t.output });
    }),
  );
  return fwd.response;
}

async function handle(req: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  const now = Date.now();
  const url = new URL(req.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = req.method;

  if (path === "/" && method === "GET") return Response.json({ ok: true, service: "dothis-api" });
  if (path === "/v1/register" && method === "POST") return register(req, env, now);
  // No token: an install on its own key never registers, and still needs to know whether plans are on sale.
  if (path === "/v1/config" && method === "GET") {
    return Response.json({ sales: salesOpen(env.SALES) }, { headers: { "cache-control": "public, max-age=300" } });
  }

  // Everything below needs a token.
  const known =
    (path === "/v1/usage" && method === "GET") ||
    (path === "/v1/purchase" && method === "POST") ||
    (path === "/v1/link/google" && method === "POST") ||
    (path === "/v1/openai/models" && method === "GET") ||
    (path === "/v1/openai/chat/completions" && method === "POST") ||
    (path === "/v1/decisions" && method === "POST");
  if (!known) return err(404, "not_found");

  const c = await caller(req, env, now);
  if (c instanceof Response) return c;

  if (path === "/v1/usage") return usage(c, env, now);
  if (path === "/v1/purchase") return purchase(req, c, env, now);
  if (path === "/v1/link/google") {
    // HOOK (Google sign-in): verify the Google ID token from the body (aud = our Android client id, iss = accounts.google.com,
    // signature against https://www.googleapis.com/oauth2/v3/certs), then set installs.google_sub and move the plan /
    // purchase_token of any older install with the same google_sub onto this one, so plans follow the account.
    return err(501, "not_implemented", { message: "Google sign-in is not available yet." });
  }
  if (path === "/v1/openai/models") {
    // The model picker reads `data[].id`; only the hosted chat models are offered.
    return Response.json({ object: "list", data: list(env.CHAT_MODELS).map((id) => ({ id, object: "model", owned_by: "google" })) });
  }
  if (path === "/v1/openai/chat/completions") return proxy(req, { kind: "chat" }, c, env, ctx, now);
  return proxy(req, { kind: "decisions" }, c, env, ctx, now);
}

export default {
  async fetch(req: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    try {
      return await handle(req, env, ctx);
    } catch (e) {
      // Message only, never the request.
      console.error("unhandled", e instanceof Error ? e.message : String(e));
      return err(500, "internal");
    }
  },
  async scheduled(_controller: ScheduledController, env: Env): Promise<void> {
    // Rows of windows that ended over 5 minutes ago (rate rows are keyed by their window's last minute).
    await store.pruneRate(env.DB, minuteBucket(Date.now()) - 5);
  },
} satisfies ExportedHandler<Env>;
