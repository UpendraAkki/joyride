// DoThis bot API on Cloudflare Workers. Routes are listed in README.md (API contract).
// Never log request or response bodies: they carry the user's screen contents.
import {
  MONEY_BACK,
  ShopError,
  WEB_GRACE_MS,
  checkoutPayment,
  idsOf,
  isWeb,
  lookUp,
  messageIds,
  openCheckout,
  portalUrl,
  saidNo,
  signedByShop,
  stopCharging,
  webCode,
  webShop,
  webToken,
  type WebIds,
  type WebPurchase,
  type WebShop,
} from "./dodo";
import { int, list, type Env } from "./env";
import {
  DAY_MINUTES,
  HOUR_MINUTES,
  ONE_TIME_RECHECK_MS,
  PACK_PERIOD,
  SETUP_PERIOD,
  effectivePlan,
  ipRateKey,
  maxCalls,
  minuteBucket,
  ownKeyRefusal,
  packTasks,
  paidPlan,
  period,
  productKind,
  productPlan,
  refusal,
  salesOpen,
  secondsUntil,
  setupRefusal,
  shopOf,
  taskKind,
  taskLimit,
  usageView,
  validTaskId,
  webPrices,
  windowEnd,
  withPacks,
  type Limits,
  type Plan,
  type Reserved,
  type Shop,
  type UsageView,
} from "./plans";
import { BadRequest, DEFAULT_MAX_OUTPUT_TOKENS, MAX_BODY_BYTES, forward, prepare, type Forwarded, type Route } from "./proxy";
import { paidPage } from "./page";
import { PlayError, verifyProduct, verifySubscription, type SubscriptionStatus } from "./play";
import * as store from "./store";
import { hmacHex, sha256Hex, signToken, verifyToken } from "./token";

const REGISTER_PER_MINUTE_PER_IP = 10;
/** Installs from one address in a day, as a multiple of those that get something free; past it nobody gets in from there. */
const CROWD = 20;
/** The app's routes for plans bought on the web, and how often an install may call each in an hour. */
const WEB_ROUTES: Record<string, number> = { "/v1/checkout": 20, "/v1/checkout/check": 200, "/v1/restore": 10, "/v1/manage": 20 };
/** The shop unreachable, or a renewal it has not settled yet: a paid plan holds this long past the expiry last reported. */
const GRACE_MS = 3 * 86_400_000;
/** An expired paid plan is checked with its shop again at most this often. */
const RECHECK_MS = 15 * 60_000;
const UNKNOWN_TO_SHOP = "UNKNOWN_TO_PLAY";
/** Subscription states after which the plan is over (a refund or revocation ends as EXPIRED). */
const ENDED = new Set([
  "SUBSCRIPTION_STATE_EXPIRED",
  "SUBSCRIPTION_STATE_CANCELED",
  "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED",
  UNKNOWN_TO_SHOP,
  MONEY_BACK,
]);
/** A renewal didn't go through: the shop tries again, or the subscription waits for its buyer. */
const UNPAID = new Set(["SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_ON_HOLD"]);
/** States in which the shop is still renewing: an expiry that just passed is not the end yet. */
const RENEWING = new Set(["SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD"]);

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
    maxCallsPerSetupTask: int(env.MAX_CALLS_PER_SETUP_TASK, 80),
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
  return (await store.hitRate(env.DB, key, end)) <= limit ? null : tooMany(end, now);
}

/** The answer to someone who has to wait for the window that ends at minute `end`. */
function tooMany(end: number, now: number): Response {
  const retry = secondsUntil(end, now);
  return err(429, "rate_limited", { retry_after: retry }, { "retry-after": String(retry) });
}

interface Caller {
  installId: string;
  /** Where this copy of the app sells. */
  shop: Shop;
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

/** A pack of tasks an install has: its usage row, and what is used of it. */
interface Pack {
  owner: string;
  tasks: number;
  used: number;
}

/** The packs of an install, the one used first in front. Counted per pack, so one that moves to another phone keeps its count. */
async function packsOf(env: Env, installId: string, now: number): Promise<Pack[]> {
  const bought = await store.livePacks(env.DB, installId, now);
  return Promise.all(
    bought.map(async (p) => {
      const owner = `pack:${await sha256Hex(p.purchase_token)}`;
      return { owner, tasks: packTasks(p.product_id), used: await store.tasksUsed(env.DB, owner, PACK_PERIOD) };
    }),
  );
}

/** What a caller has used and may use: the plan's own tasks, and the packs on top. */
async function allowance(c: Caller, env: Env, now: number, packs?: Pack[]): Promise<UsageView> {
  const used = await store.tasksUsed(env.DB, c.owner, c.period);
  return withPacks(usageView(c.plan, used, limitsOf(env), now), packs ?? (await packsOf(env, c.installId, now)));
}

/** Whether plans are on sale for copies of the app that sell in `shop`. */
function onSale(env: Env, shop: Shop): boolean {
  return salesOpen(env.SALES, shop) && (shop === "play" || webShop(env) != null);
}

/** A request's JSON object, or null when it isn't one. */
async function jsonBody(req: Request): Promise<Record<string, unknown> | null> {
  try {
    const body = await req.json();
    return body && typeof body === "object" ? (body as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}

/**
 * A paid plan past its stored expiry is checked with its shop (Play, or the web shop) again: a renewal extends it, a
 * lapse, refund or revocation ends it. If the shop cannot answer (or has not settled a renewal yet), the plan holds
 * for up to GRACE_MS past the expiry last reported, and the shop is asked again every RECHECK_MS meanwhile.
 */
async function recheckPlan(env: Env, install: store.InstallRow, now: number): Promise<store.InstallRow> {
  const { plan, purchase_token: token, product_id: productId, plan_expires_at: expires } = install;
  if (!paidPlan(plan) || !token || !productId) return install;
  if (expires != null && expires > now) return install;
  const purchase = await store.getPurchase(env.DB, token);
  if (purchase && now - purchase.updated_at < RECHECK_MS) return install;

  let status: SubscriptionStatus | null;
  try {
    status = await shopStatus(env, productId, token, now);
  } catch (e) {
    if ((e instanceof PlayError && e.status === 402) || (e instanceof ShopError && e.status === 404)) {
      status = { active: false, expiresAt: 0, state: UNKNOWN_TO_SHOP, needsAck: false };
    } else {
      console.error("recheck", e instanceof Error ? e.message : String(e));
      status = null;
    }
  }
  if (status?.active) {
    await store.renewPlan(env.DB, install.id, token, status.expiresAt, status.state, now);
    return { ...install, plan_expires_at: status.expiresAt };
  }
  if (status && ENDED.has(status.state)) {
    await store.endPlan(env.DB, install.id, token, status.state, now);
    // What else it has bought goes on.
    return (await store.getInstall(env.DB, install.id)) ?? install;
  }
  // Unreachable or still renewing: grace. Anything else (on hold, paused): no plan now, asked again later.
  const paidUntil = purchase?.expires_at ?? expires ?? 0;
  const until = status == null || RENEWING.has(status.state) ? Math.min(paidUntil + GRACE_MS, now + RECHECK_MS) : 0;
  const holds = until > now;
  await store.holdPlan(env.DB, install.id, token, holds ? until : null, status?.state ?? null, now);
  return holds ? { ...install, plan_expires_at: until } : install;
}

/**
 * What the shop says about a purchase, in the subscription shape. In Play a one-time product (Own it) that is still
 * bought runs ONE_TIME_RECHECK_MS from now (then it is checked again, so a refund ends it); a refunded or cancelled
 * one is EXPIRED, and one still pending is not active yet. The web shop tells us about refunds by itself.
 */
async function shopStatus(env: Env, productId: string, purchaseToken: string, now: number): Promise<SubscriptionStatus> {
  if (isWeb(purchaseToken)) {
    const shop = webShop(env);
    const ids = idsOf(webCode(purchaseToken));
    if (!shop || !ids) throw new ShopError("the web shop is not set up");
    const bought = await lookUp(shop, ids);
    return bought?.status ?? { active: false, expiresAt: 0, state: UNKNOWN_TO_SHOP, needsAck: false };
  }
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
  return callerOf(await recheckPlan(env, found, now), shopOf(req.headers.get("x-shop")), now);
}

async function callerOf(install: store.InstallRow, shop: Shop, now: number): Promise<Caller> {
  const plan = effectivePlan(install.plan, install.plan_expires_at, now);
  const owner = plan !== "trial" && install.purchase_token ? await subscriptionOwner(install.purchase_token) : install.id;
  return { installId: install.id, shop, install, plan, owner, period: period(plan, now) };
}

/**
 * A new install, with the free trial for at most REGISTRATIONS_PER_IP_PER_DAY installs per IP (IPv6 by /64) and UTC day,
 * and for at most TRIALS_PER_HOUR an hour overall. Past that an install starts with everything free used up, the setup
 * runs included, and can still buy a plan or bring one along: many phones share one address in a mobile network.
 */
async function register(req: Request, env: Env, now: number): Promise<Response> {
  const ip = req.headers.get("cf-connecting-ip") ?? "unknown";
  const ipKey = await hmacHex(ipRateKey(ip), env.TOKEN_SECRET);
  const limited = await rateLimited(env, `ip:${ipKey}`, REGISTER_PER_MINUTE_PER_IP, 1, now);
  if (limited) return limited;
  const midnight = windowEnd(now, DAY_MINUTES);
  const today = await store.hitRate(env.DB, `ipday:${ipKey}`, midnight);
  const share = int(env.REGISTRATIONS_PER_IP_PER_DAY, 10);
  if (today > share * CROWD) return tooMany(midnight, now);
  // HOOK (abuse): verify a Play Integrity token from the body here before handing out a new trial.
  const limits = limitsOf(env);
  const free = today <= share && (await store.hitRate(env.DB, "trials", windowEnd(now, HOUR_MINUTES))) <= int(env.TRIALS_PER_HOUR, 100);
  const used = free ? 0 : limits.trialTasks;
  const installId = crypto.randomUUID();
  await store.createInstall(env.DB, installId, now, free ? undefined : { trial: used, setup: limits.setupTasks });
  const token = await signToken({ iid: installId, iat: Math.floor(now / 1000) }, env.TOKEN_SECRET);
  const sales = onSale(env, shopOf(req.headers.get("x-shop")));
  return Response.json({ token, install_id: installId, ...usageView("trial", used, limits, now), sales });
}

async function usage(c: Caller, env: Env, now: number, also: Record<string, unknown> = {}): Promise<Response> {
  const body: Record<string, unknown> = { ...(await allowance(c, env, now)), sales: onSale(env, c.shop), ...also };
  if (c.plan !== "trial" && c.install.plan_expires_at) body.expires_at = new Date(c.install.plan_expires_at).toISOString();
  const bought = c.install.purchase_token ? await store.getPurchase(env.DB, c.install.purchase_token) : null;
  if (bought) body.bought = boughtView(bought, c.plan !== "trial");
  return Response.json(body);
}

/**
 * What the app says about a plan someone has: what it is, where it was bought, and how it goes on.
 * renews (`at`), ends (`at`), for_good, or unpaid: a renewal didn't go through, and the buyer has to look at it.
 */
function boughtView(p: store.PurchaseRow, on: boolean): Record<string, unknown> {
  const web = isWeb(p.purchase_token);
  const view = { product: p.product_id, shop: web ? "web" : "play", ...(web ? { code: webCode(p.purchase_token) } : {}) };
  const at = (time: number) => new Date(time).toISOString();
  if (!on || p.state === "SUBSCRIPTION_STATE_IN_GRACE_PERIOD") return { ...view, goes_on: "unpaid" };
  if (productKind(p.product_id) === "inapp") return { ...view, goes_on: "for_good" };
  if (p.state === "SUBSCRIPTION_STATE_CANCELED") return { ...view, goes_on: "ends", at: at(p.expires_at) };
  return { ...view, goes_on: "renews", at: at(p.expires_at - (web ? WEB_GRACE_MS : 0)) };
}

/** The usage of an install whose purchases have just changed, with whatever else the answer says. */
async function usageNow(c: Caller, env: Env, now: number, also: Record<string, unknown> = {}): Promise<Response> {
  const install = (await store.getInstall(env.DB, c.installId)) ?? c.install;
  return usage(await callerOf(install, c.shop, now), env, now, also);
}

async function purchase(req: Request, c: Caller, env: Env, now: number): Promise<Response> {
  const body = await jsonBody(req);
  if (!body) return err(400, "bad_json");
  const { purchaseToken: token, productId } = body;
  // What is bought on the web is never taken from the app's word.
  if (typeof token !== "string" || !token || token.length > 4096 || isWeb(token)) return err(400, "bad_purchase_token");
  // A pack of tasks is sold on the web only.
  if (typeof productId !== "string" || !productPlan(productId) || productKind(productId) === "pack") return err(400, "unknown_product");
  try {
    const { active, expiresAt, state, replaced } = await shopStatus(env, productId, token, now);
    if (!active) return err(402, "purchase_inactive", { state });
    await store.applyPurchase(env.DB, c.installId, { token, productId, expiresAt, state, replaced }, now);
    return usageNow(c, env, now);
  } catch (e) {
    if (e instanceof PlayError) return err(e.status, e.status === 402 ? "purchase_invalid" : "play_unavailable", { message: e.message });
    throw e;
  }
}

/** Notes a web purchase, and stops what must not be charged again: itself once its money went back, and what it takes the place of. */
async function noteWeb(env: Env, shop: WebShop, p: WebPurchase): Promise<void> {
  if (p.status.state === MONEY_BACK && p.goesOn) await stopCharging(shop, webCode(p.token), false).catch(saidNo);
  // One that was never paid is nothing to keep.
  if (!p.status.active && !(await store.getPurchase(env.DB, p.token))) return;
  await store.notePurchase(env.DB, p.installId, { ...p, ...p.status }, p.askedAt);
  if (!p.status.active || !p.paid) return;
  for (const subscriptionId of p.replaces) {
    const old = await store.getPurchase(env.DB, webToken(subscriptionId));
    if (!old || !(RENEWING.has(old.state) || UNPAID.has(old.state))) continue;
    await stopCharging(shop, subscriptionId, UNPAID.has(old.state)).catch(saidNo);
    const ending = await lookUp(shop, { subscriptionId });
    if (ending) await noteWeb(env, shop, ending);
  }
}

/** The web shop's message about a purchase. Anything but a 2xx makes it come again later. */
async function webMessage(req: Request, env: Env, now: number): Promise<Response> {
  const shop = webShop(env);
  if (!shop) return err(404, "not_found");
  const raw = await req.text();
  if (!(await signedByShop(raw, req.headers, shop.secret, now))) return err(401, "bad_signature");
  let ids: WebIds | null;
  try {
    ids = messageIds(JSON.parse(raw));
  } catch {
    return err(400, "bad_json");
  }
  const bought = ids ? await lookUp(shop, ids) : null;
  if (bought) await noteWeb(env, shop, bought);
  return Response.json({ ok: true });
}

/** The routes of the app for plans bought on the web. */
async function webRoute(path: string, req: Request, c: Caller, env: Env, now: number): Promise<Response> {
  const shop = webShop(env);
  if (!shop) return err(503, "shop_unavailable");
  const body = await jsonBody(req);
  if (!body) return err(400, "bad_json");
  const limited = await rateLimited(env, `${path}:${c.installId}`, WEB_ROUTES[path], HOUR_MINUTES, now);
  if (limited) return limited;

  if (path === "/v1/checkout") {
    const { productId } = body;
    // A copy from Google Play sells there only.
    if (c.shop !== "web" || !onSale(env, "web")) return err(403, "not_on_sale");
    if (typeof productId !== "string" || !shop.products.has(productId)) return err(400, "unknown_product");
    const live = await store.livePurchases(env.DB, c.installId, now);
    const forGood = live.some((p) => productKind(p.product_id) === "inapp");
    const subs = live.filter((p) => isWeb(p.purchase_token) && productKind(p.product_id) === "subs");
    const same = subs.some((p) => p.product_id === productId && RENEWING.has(p.state));
    if (same || (forGood && productPlan(productId) === "plus")) return err(409, "already_bought");
    // A pack of tasks comes on top of whatever they have: it takes no plan's place.
    const pack = productKind(productId) === "pack";
    const replaces = pack ? [] : subs.filter((p) => RENEWING.has(p.state) || UNPAID.has(p.state)).map((p) => webCode(p.purchase_token));
    return Response.json(await openCheckout(shop, productId, c.installId, replaces, env.PAID_URL || new URL("/paid", req.url).href));
  }
  if (path === "/v1/checkout/check") {
    if (typeof body.id !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(body.id)) return err(400, "bad_checkout");
    const paymentId = await checkoutPayment(shop, body.id);
    const bought = paymentId ? await lookUp(shop, { paymentId }) : null;
    const mine = bought?.installId === c.installId;
    if (bought && mine) await noteWeb(env, shop, bought);
    // Whether this very checkout is paid: someone who changes plans had one before, too.
    return usageNow(c, env, now, { done: mine && bought.status.active });
  }
  if (path === "/v1/restore") {
    const ids = idsOf(typeof body.code === "string" ? body.code.trim() : "");
    const bought = ids ? await lookUp(shop, ids).catch(saidNo) : null;
    if (!bought) return err(404, "unknown_code");
    if (!bought.status.active) return err(402, "purchase_inactive", { state: bought.status.state });
    await store.applyPurchase(env.DB, c.installId, { ...bought, ...bought.status }, bought.askedAt);
    return usageNow(c, env, now);
  }
  // /v1/manage. A copy from Google Play must not lead to another way to pay.
  const token = c.install.purchase_token;
  const ids = token && isWeb(token) && c.shop === "web" ? idsOf(webCode(token)) : null;
  if (!ids) return err(404, "nothing_bought");
  const bought = await lookUp(shop, ids);
  // Signed in only where it was bought: a code can be passed on, and that page has the buyer's name, address and receipts.
  const own = bought?.installId === c.installId && bought.customerId;
  const url = own ? await portalUrl(shop, own) : env.DODO_PORTAL;
  return url ? Response.json({ url }) : err(503, "shop_unavailable");
}

/**
 * What the website's copy of the app brings down at its first open: the version of its code update, and the bundle
 * of new code to load (a DEX/JAR, checked by its SHA-256 before it is loaded). Without a bundle the features turn
 * on by the manifest alone. Public, like /v1/config: every install gets the same answer.
 */
function appUpdate(env: Env): Response {
  const body: Record<string, unknown> = { version: env.UPDATE_VERSION || "1" };
  if (env.UPDATE_BUNDLE_URL && env.UPDATE_BUNDLE_SHA256) {
    body.bundle = {
      url: env.UPDATE_BUNDLE_URL,
      sha256: env.UPDATE_BUNDLE_SHA256.toLowerCase(),
      ...(env.UPDATE_BUNDLE_SIZE ? { size: int(env.UPDATE_BUNDLE_SIZE, 0) } : {}),
    };
  }
  return Response.json(body, { headers: { "cache-control": "public, max-age=300" } });
}

async function proxy(req: Request, route: Route, c: Caller, env: Env, ctx: ExecutionContext, now: number): Promise<Response> {
  const taskId = req.headers.get("x-task-id");
  if (!validTaskId(taskId)) return err(400, "task_id_required", { message: "Send X-Task-Id: one id per task (1-128 of A-Z a-z 0-9 _ -)." });
  const length = Number(req.headers.get("content-length") ?? 0);
  if (length > MAX_BODY_BYTES) return err(413, "too_large");

  const limits = limitsOf(env);
  // The bot fetching the person's own free Gemini key: a few per install, on any plan, never a demo task.
  const setup = taskKind(req.headers.get("x-task-kind")) === "setup";
  // The task and the call are reserved BEFORE anything goes to Google, in single statements, so parallel calls
  // cannot open more tasks or make more calls than the plan allows.
  let slot: store.Slot = setup
    ? { installId: c.installId, taskId, owner: c.installId, period: SETUP_PERIOD }
    : { installId: c.installId, taskId, owner: c.owner, period: c.period };
  // Plus has no tasks of its own on our AI: it works on the person's key.
  let reserved: Reserved =
    c.plan === "plus" && !setup
      ? { kind: "limit", used: 0 }
      : await store.reserveCall(env.DB, {
          ...slot,
          taskLimit: setup ? limits.setupTasks : taskLimit(c.plan, limits),
          maxCalls: setup ? limits.maxCallsPerSetupTask : maxCalls(c.plan, limits),
          now,
        });
  // Nothing left of the plan's own tasks: the packs they bought come next, the oldest first. A task goes on in
  // whichever it was started in (reserveCall knows it by its id).
  let packs: Pack[] = [];
  if (!setup && reserved.kind === "limit") {
    packs = await packsOf(env, c.installId, now);
    for (const pack of packs) {
      const inPack: store.Slot = { installId: c.installId, taskId, owner: pack.owner, period: PACK_PERIOD };
      const got = await store.reserveCall(env.DB, { ...inPack, taskLimit: pack.tasks, maxCalls: limits.maxCallsPerTrialTask, now });
      if (got.kind === "limit") continue;
      slot = inPack;
      reserved = got;
      break;
    }
  }
  if (reserved.kind === "limit" && !setup) {
    if (c.plan === "plus") {
      const r = ownKeyRefusal(limits, now);
      return Response.json(r.body, { status: r.status });
    }
    if (packs.length > 0) return Response.json({ error: "limit", ...(await allowance(c, env, now)) }, { status: 402 });
  }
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
      // What a pack's tasks cost us is counted with the pack.
      const row = slot.period === PACK_PERIOD ? slot : c;
      await store.bumpUsage(env.DB, row.owner, row.period, { calls: 1, input: t.input, output: t.output });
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
    const shop = shopOf(req.headers.get("x-shop"));
    const body: Record<string, unknown> = { sales: onSale(env, shop) };
    if (shop === "web" && body.sales) {
      body.prices = webPrices(env.WEB_PRICES, req.headers.get("cf-ipcountry"));
      body.portal = env.DODO_PORTAL || null;
      // What can be bought here now: the app offers nothing else.
      body.products = [...(webShop(env)?.products.keys() ?? [])];
    }
    return Response.json(body, { headers: { "cache-control": "private, max-age=300", vary: "X-Shop" } });
  }
  // No token: the website's copy of the app asks at its first open what code update to bring down.
  if (path === "/v1/app-update" && method === "GET") return appUpdate(env);
  if (path === "/v1/webhooks/dodo" && method === "POST") return webMessage(req, env, now);
  // Where a checkout ends in the browser.
  if (path === "/paid" && method === "GET") return paidPage(url.searchParams.get("status"));

  // Everything below needs a token.
  const web = method === "POST" && path in WEB_ROUTES;
  const known =
    web ||
    (path === "/v1/usage" && method === "GET") ||
    (path === "/v1/purchase" && method === "POST") ||
    (path === "/v1/link/google" && method === "POST") ||
    (path === "/v1/openai/models" && method === "GET") ||
    (path === "/v1/openai/chat/completions" && method === "POST") ||
    (path === "/v1/decisions" && method === "POST");
  if (!known) return err(404, "not_found");

  const c = await caller(req, env, now);
  if (c instanceof Response) return c;

  if (web) return webRoute(path, req, c, env, now);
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
      return e instanceof ShopError ? err(503, "shop_unavailable") : err(500, "internal");
    }
  },
  async scheduled(_controller: ScheduledController, env: Env): Promise<void> {
    // Rows of windows that ended over 5 minutes ago (rate rows are keyed by their window's last minute).
    await store.pruneRate(env.DB, minuteBucket(Date.now()) - 5);
  },
} satisfies ExportedHandler<Env>;
