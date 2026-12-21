// Pure plan and metering rules: no I/O, so they are unit tested directly.

export type Plan = "trial" | "pro" | "byok";

export interface Limits {
  trialTasks: number;
  proTasksPerMonth: number;
  maxCallsPerTask: number;
  /** A trial demo task needs far fewer calls than a paid one; a runaway trial loop stops sooner. */
  maxCallsPerTrialTask: number;
}

export const PRODUCTS: Record<string, Plan> = {
  dothis_pro_monthly: "pro", // $19.99 / month, hosted AI
  dothis_byok_monthly: "byok", // $8.78 / month, own Gemini key
};

export function productPlan(productId: string): Plan | null {
  return PRODUCTS[productId] ?? null;
}

/** The plan in force: a paid plan whose expiry has passed falls back to trial. */
export function effectivePlan(stored: string, expiresAt: number | null, now: number): Plan {
  if (stored === "pro" || stored === "byok") {
    return expiresAt != null && expiresAt > now ? stored : "trial";
  }
  return "trial";
}

/** Which usage row a plan counts against: trial is lifetime, pro is the calendar month (UTC). */
export function period(plan: Plan, now: number): string {
  if (plan === "trial") return "trial";
  const d = new Date(now);
  return `${d.getUTCFullYear()}-${String(d.getUTCMonth() + 1).padStart(2, "0")}`;
}

/** ISO time the allowance resets, or null when it never does (trial, byok). */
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
    case "byok":
      return 0;
  }
}

export interface UsageView {
  plan: Plan;
  used: number;
  limit: number;
  resets_at: string | null;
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

/** byok never uses the proxy. */
export function byokRefusal(limits: Limits, now: number): Refusal {
  return { status: 402, body: { error: "byok", message: "This plan uses your own Gemini key.", ...usageView("byok", 0, limits, now) } };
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
