// Pure plan and metering rules: no I/O, so they are unit tested directly.

/**
 * trial: free, with a few demo tasks on our AI (live tasks on the person's own key are always free in the app).
 * plus: the person's own key; pays for shortcuts, routines and backup, never for usage, so it never uses the proxy.
 * pro: our AI, nothing to set up, a monthly task allowance. "byok" is the old name of plus (stored rows keep it).
 */
export type Plan = "trial" | "pro" | "plus";

export interface Limits {
  trialTasks: number;
  proTasksPerMonth: number;
  maxCallsPerTask: number;
  /** A trial demo task needs far fewer calls than a paid one; a runaway trial loop stops sooner. */
  maxCallsPerTrialTask: number;
  /** Setup runs (the bot fetching the person's free Gemini key) per install, ever; they never use a demo task. */
  setupTasks: number;
  /** Model calls of one setup run: it always goes the same short way. */
  maxCallsPerSetupTask: number;
}

/**
 * subs: a subscription. inapp: a one-time product that is a plan for good (Own it), checked again every
 * ONE_TIME_RECHECK_MS in Play. pack: a one-time number of tasks on our AI, sold on the web only; it is no plan.
 */
export type ProductKind = "subs" | "inapp" | "pack";

export interface Product {
  /** The plan it turns on; a pack leaves the plan as it is ("trial"). */
  plan: Plan;
  kind: ProductKind;
  /** A pack's tasks. */
  tasks?: number;
}

export const PRODUCTS: Record<string, Product> = {
  dothis_plus_monthly: { plan: "plus", kind: "subs" }, // $7.99 / month, own key
  dothis_plus_yearly: { plan: "plus", kind: "subs" }, // $59.99 / year, own key
  dothis_own_it: { plan: "plus", kind: "inapp" }, // $99 once (founder price; $129 later), own key, Plus for good
  dothis_pro_monthly: { plan: "pro", kind: "subs" }, // $19.99 / month, hosted AI
  dothis_pro_yearly: { plan: "pro", kind: "subs" }, // $149.99 / year, hosted AI
  dothis_byok_monthly: { plan: "plus", kind: "subs" }, // the old own-key plan; buyers keep Plus
  dothis_pack_60: { plan: "trial", kind: "pack", tasks: 60 }, // Rs 199 once in India: 60 tasks on our AI, no key, no end date
};

/** The tasks a pack holds; 0 for anything that is no pack. */
export function packTasks(productId: string): number {
  const p = PRODUCTS[productId];
  return p?.kind === "pack" ? (p.tasks ?? 0) : 0;
}

/** The usage row of a pack: one for all its time, whichever install has it. */
export const PACK_PERIOD = "pack";

/**
 * A one-time purchase never expires, but it can be refunded: its plan runs this long past each check with Play,
 * then Play is asked again (the subscription recheck path), so a refund ends it within a month.
 */
export const ONE_TIME_RECHECK_MS = 30 * 86_400_000;

export function productPlan(productId: string): Plan | null {
  return PRODUCTS[productId]?.plan ?? null;
}

export function productKind(productId: string): ProductKind | null {
  return PRODUCTS[productId]?.kind ?? null;
}

/** The plan in force: a paid plan whose expiry has passed falls back to trial. */
export function effectivePlan(stored: string, expiresAt: number | null, now: number): Plan {
  const plan = stored === "byok" ? "plus" : stored;
  if (plan === "pro" || plan === "plus") {
    return expiresAt != null && expiresAt > now ? plan : "trial";
  }
  return "trial";
}

/** True for a stored plan that came from a purchase (Play is asked about it again once it expires). */
export function paidPlan(stored: string): boolean {
  return stored === "pro" || stored === "plus" || stored === "byok";
}

/** X-Task-Kind: "setup" marks the bot's own setup run (fetching a free Gemini key); anything else is a normal task. */
export type TaskKind = "task" | "setup";

/** Where a copy of the app sells: through Google Play, or on the web when it came from anywhere else. */
export type Shop = "play" | "web";

/** `X-Shop: web`. Versions that don't send it only know Google Play. */
export function shopOf(header: string | null): Shop {
  return header?.trim().toLowerCase() === "web" ? "web" : "play";
}

/**
 * Whether plans are on sale in a shop (wrangler.toml SALES: "web", "play", both, or "open" for both). Until then
 * (early access) the app shows no plans and no limits: everything on the person's own key is free.
 */
export function salesOpen(value: string | undefined, shop: Shop): boolean {
  const open = (value ?? "").toLowerCase().split(",").map((s) => s.trim());
  return open.includes("open") || open.includes(shop);
}

/**
 * Prices of the web shop that differ from the usual ones, for one country: {"IN":{"currency":"INR","dothis_own_it":4999}}.
 * Null for the usual prices, also when the setting can't be read: a wrong price is worse than the standard one.
 */
export function webPrices(value: string | undefined, country: string | null): Record<string, string | number> | null {
  if (!value || !country) return null;
  try {
    const prices = JSON.parse(value)[country];
    const fits = typeof prices?.currency === "string" && Object.entries(prices).every(([id, p]) => id === "currency" || (productPlan(id) && Number(p) > 0));
    return fits ? prices : null;
  } catch {
    return null;
  }
}

export function taskKind(header: string | null): TaskKind {
  return header?.trim().toLowerCase() === "setup" ? "setup" : "task";
}

export const SETUP_PERIOD = "setup";

/** Which usage row a plan counts against: trial is lifetime, pro is the calendar month (UTC). */
export function period(plan: Plan, now: number): string {
  if (plan === "trial") return "trial";
  const d = new Date(now);
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}

/** ISO time the allowance resets, or null when it never does (trial, plus). */
export function resetsAt(plan: Plan, now: number): string | null {
  if (plan !== "pro") return null;
  const d = new Date(now);
  return new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 1, 1)).toISOString();
}

export function taskLimit(plan: Plan, limits: Limits): number {
  switch (plan) {
    case "trial":
      return limits.trialTasks;
    case "pro":
      return limits.proTasksPerMonth;
    case "plus":
      return 0;
  }
}

export interface UsageView {
  plan: Plan;
  used: number;
  limit: number;
  resets_at: string | null;
  /** The tasks of the packs someone has, used or not; they are part of `limit`. Left out without a pack. */
  pack_tasks?: number;
}

/** What is used of one pack. */
export interface PackUse {
  tasks: number;
  used: number;
}

/** A plan's count with the packs someone bought on top: their tasks come after the plan's own. */
export function withPacks(view: UsageView, packs: PackUse[]): UsageView {
  if (packs.length === 0) return view;
  const tasks = packs.reduce((sum, p) => sum + p.tasks, 0);
  const used = packs.reduce((sum, p) => sum + Math.min(p.used, p.tasks), 0);
  return { ...view, used: Math.min(view.used, view.limit) + used, limit: view.limit + tasks, pack_tasks: tasks };
}

export function usageView(plan: Plan, used: number, limits: Limits, now: number): UsageView {
  return { plan, used, limit: taskLimit(plan, limits), resets_at: resetsAt(plan, now) };
}

/** Model calls one task of this plan may make. */
export function maxCalls(plan: Plan, limits: Limits): number {
  return plan === "trial" ? limits.maxCallsPerTrialTask : limits.maxCallsPerTask;
}

/**
 * What the meter decided for one model call (store.reserveCall). It reserves before the call goes to Google:
 * - "task": a task id not seen before; one of the plan's tasks is now held for it.
 * - "call": a task already started; it may keep going even if the limit was reached meanwhile (never cut a
 *   task in half), up to maxCalls(plan) calls.
 * - "limit": no task left in this period. "too_long": the task reached its call cap.
 */
export type Reserved = { kind: "task" } | { kind: "call" } | { kind: "limit"; used: number } | { kind: "too_long" };

export interface Refusal {
  status: number;
  body: Record<string, unknown>;
}

/**
 * Plus runs on the person's own key and never uses the proxy (except the setup run that fetches that key). The
 * error code stays "byok", the plan's old name, which the app already knows.
 */
export function ownKeyRefusal(limits: Limits, now: number): Refusal {
  return { status: 402, body: { error: "byok", message: "This plan uses your own Gemini key.", ...usageView("plus", 0, limits, now) } };
}

/** A setup run refused: the install used its setup runs (402 setup_limit, no paywall), or the run got too long. */
export function setupRefusal(reserved: Reserved, limits: Limits): Refusal | null {
  if (reserved.kind === "limit") {
    return { status: 402, body: { error: "setup_limit", message: "Paste your Gemini key yourself this time.", limit: limits.setupTasks } };
  }
  if (reserved.kind === "too_long") {
    return { status: 429, body: { error: "task_too_long", message: "This task made too many model calls.", max_calls: limits.maxCallsPerSetupTask } };
  }
  return null;
}

/** The proxy's answer when the meter refused a call; null when the call may go through. */
export function refusal(plan: Plan, reserved: Reserved, limits: Limits, now: number): Refusal | null {
  if (reserved.kind === "limit") return { status: 402, body: { error: "limit", ...usageView(plan, reserved.used, limits, now) } };
  if (reserved.kind === "too_long") {
    const max = maxCalls(plan, limits);
    return { status: 429, body: { error: "task_too_long", message: "This task made too many model calls.", max_calls: max } };
  }
  return null;
}

/** A task id from the app: 1-128 chars of [A-Za-z0-9_-]. */
export function validTaskId(id: string | null): id is string {
  return id != null && /^[A-Za-z0-9_-]{1,128}$/.test(id);
}

/** Start of the fixed one-minute window that `now` falls in, in minutes since the epoch. */
export function minuteBucket(now: number): number {
  return Math.floor(now / 60_000);
}

export const HOUR_MINUTES = 60;
export const DAY_MINUTES = 1440;

/**
 * The last minute (since the epoch) of the fixed window of `minutes` that `now` falls in; windows are aligned to
 * UTC minutes, hours and days. A rate row is keyed by it, so pruning rows whose last minute has passed works the
 * same for every window length. For one-minute windows it equals minuteBucket(now).
 */
export function windowEnd(now: number, minutes: number): number {
  return Math.floor(minuteBucket(now) / minutes) * minutes + minutes - 1;
}

/** Whole seconds until the window ending at minute `end` is over (at least 1). */
export function secondsUntil(end: number, now: number): number {
  return Math.max(1, Math.ceil(((end + 1) * 60_000 - now) / 1000));
}

/**
 * What an IP is rate-limited by: an IPv4 address as is, an IPv6 address by its /64 network (one phone or home
 * gets a whole /64 and can rotate through it at will). IPv4-mapped IPv6 counts as the IPv4 address.
 */
export function ipRateKey(ip: string): string {
  const s = ip.trim().toLowerCase().replace(/%.*$/, "");
  if (!s.includes(":")) return s;
  const mapped = /^::ffff:(\d{1,3}(?:\.\d{1,3}){3})$/.exec(s);
  if (mapped) return mapped[1];
  const halves = s.split("::");
  if (halves.length > 2) return s;
  const groups = (part: string) => (part ? part.split(":").flatMap((g) => (g.includes(".") ? ["0", "0"] : [g])) : []);
  const head = groups(halves[0]);
  const tail = halves.length === 2 ? groups(halves[1]) : [];
  const all = halves.length === 2 ? [...head, ...Array(Math.max(0, 8 - head.length - tail.length)).fill("0"), ...tail] : head;
  if (all.length !== 8 || !all.every((g) => /^[0-9a-f]{1,4}$/.test(g))) return s;
  return `${all.slice(0, 4).map((g) => Number.parseInt(g, 16).toString(16)).join(":")}::/64`;
}
