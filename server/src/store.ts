// D1 access. Every query is parameterised; no request bodies are ever written here.
// D1 runs each statement, and each batch, atomically, so the meter below reserves with conditional statements
// (reading a count and writing it back later would let parallel calls all see the same count).
import { PRODUCTS, SETUP_PERIOD, type Reserved } from "./plans";

export interface InstallRow {
  id: string;
  created_at: number;
  plan: string;
  plan_expires_at: number | null;
  product_id: string | null;
  purchase_token: string | null;
  google_sub: string | null;
}

/** A new install. With `used`, what is free starts used up (trial tasks and setup runs): it can only buy or bring back a plan. */
export async function createInstall(db: D1Database, id: string, now: number, used?: { trial: number; setup: number }): Promise<void> {
  const insert = db.prepare("INSERT INTO installs (id, created_at, plan) VALUES (?, ?, 'trial')").bind(id, now);
  if (!used) {
    await insert.run();
    return;
  }
  const spent = db.prepare("INSERT INTO usage (owner, period, tasks) VALUES (?, ?, ?) ON CONFLICT (owner, period) DO NOTHING");
  await db.batch([insert, spent.bind(id, "trial", used.trial), spent.bind(id, SETUP_PERIOD, used.setup)]);
}

export async function getInstall(db: D1Database, id: string): Promise<InstallRow | null> {
  return db.prepare("SELECT * FROM installs WHERE id = ?").bind(id).first<InstallRow>();
}

/** Tasks counted for a usage owner (install id for the trial, subscription key for paid plans) in a period. */
export async function tasksUsed(db: D1Database, owner: string, period: string): Promise<number> {
  const row = await db
    .prepare("SELECT tasks FROM usage WHERE owner = ? AND period = ?")
    .bind(owner, period)
    .first<{ tasks: number }>();
  return row?.tasks ?? 0;
}

/** Which task and which usage row one model call counts against. */
export interface Slot {
  installId: string;
  taskId: string;
  owner: string;
  period: string;
}

/** One more call for a task already started, if it is under the cap. */
async function joinTask(db: D1Database, s: Slot, maxCalls: number): Promise<boolean> {
  const row = await db
    .prepare("UPDATE tasks SET calls = calls + 1 WHERE install_id = ? AND task_id = ? AND calls < ? RETURNING calls")
    .bind(s.installId, s.taskId, maxCalls)
    .first<{ calls: number }>();
  return row != null;
}

/**
 * Reserves one model call BEFORE it is sent to Google, so parallel calls can never take more tasks or calls than
 * allowed. A known task gets one more call under `maxCalls` (one conditional UPDATE). A new task id is recorded
 * and counted in one batch (a D1 transaction): the task row goes in only while its usage row has room under
 * `taskLimit`, and the count goes up only if this request's row went in (its `claim`), so racing first calls
 * of the same task count it once and racing new tasks never pass the limit.
 * Give a reservation back with releaseCall when Google does not answer it.
 */
export async function reserveCall(
  db: D1Database,
  s: Slot & { taskLimit: number; maxCalls: number; now: number },
): Promise<Reserved> {
  if (await joinTask(db, s, s.maxCalls)) return { kind: "call" };

  const claim = crypto.randomUUID();
  const [created] = await db.batch([
    db
      .prepare(
        `INSERT INTO tasks (install_id, task_id, period, created_at, calls, claim)
         SELECT ?, ?, ?, ?, 1, ? WHERE COALESCE((SELECT tasks FROM usage WHERE owner = ? AND period = ?), 0) < ?
         ON CONFLICT (install_id, task_id) DO NOTHING
         RETURNING calls`,
      )
      .bind(s.installId, s.taskId, s.period, s.now, claim, s.owner, s.period, s.taskLimit),
    db
      .prepare(
        `INSERT INTO usage (owner, period, tasks)
         SELECT ?, ?, 1 WHERE EXISTS (SELECT 1 FROM tasks WHERE install_id = ? AND task_id = ? AND claim = ?)
         ON CONFLICT (owner, period) DO UPDATE SET tasks = tasks + 1`,
      )
      .bind(s.owner, s.period, s.installId, s.taskId, claim),
  ]);
  if ((created?.results?.length ?? 0) > 0) return { kind: "task" };

  // Not created: a racing first call of this task created it (join it), the task is at its cap, or no task is left.
  if (await joinTask(db, s, s.maxCalls)) return { kind: "call" };
  const known = await db.prepare("SELECT calls FROM tasks WHERE install_id = ? AND task_id = ?").bind(s.installId, s.taskId).first();
  if (known) return { kind: "too_long" };
  return { kind: "limit", used: await tasksUsed(db, s.owner, s.period) };
}

/**
 * Gives back a reservation whose call Google did not answer: a failed call never counts, and a task whose first
 * call failed (and that no other call joined meanwhile) never uses up one of the plan's tasks.
 */
export async function releaseCall(db: D1Database, s: Slot, newTask: boolean): Promise<void> {
  if (newTask) {
    const gone = await db
      .prepare("DELETE FROM tasks WHERE install_id = ? AND task_id = ? AND calls = 1")
      .bind(s.installId, s.taskId)
      .run();
    if ((gone.meta.changes ?? 0) > 0) {
      await db.prepare("UPDATE usage SET tasks = tasks - 1 WHERE owner = ? AND period = ? AND tasks > 0").bind(s.owner, s.period).run();
      return;
    }
  }
  await db
    .prepare("UPDATE tasks SET calls = calls - 1 WHERE install_id = ? AND task_id = ? AND calls > 0")
    .bind(s.installId, s.taskId)
    .run();
}

/** Adds to a usage owner's counters for a period, creating the row. */
export async function bumpUsage(
  db: D1Database,
  owner: string,
  period: string,
  add: { tasks?: number; calls?: number; input?: number; output?: number },
): Promise<void> {
  const { tasks = 0, calls = 0, input = 0, output = 0 } = add;
  await db
    .prepare(
      `INSERT INTO usage (owner, period, tasks, calls, input_tokens, output_tokens) VALUES (?, ?, ?, ?, ?, ?)
       ON CONFLICT (owner, period) DO UPDATE SET
         tasks = tasks + excluded.tasks,
         calls = calls + excluded.calls,
         input_tokens = input_tokens + excluded.input_tokens,
         output_tokens = output_tokens + excluded.output_tokens`,
    )
    .bind(owner, period, tasks, calls, input, output)
    .run();
}

/**
 * Counts one hit for `key` in the fixed window whose last minute is `windowEnd` (plans.windowEnd) and returns the
 * count so far.
 */
export async function hitRate(db: D1Database, key: string, windowEnd: number): Promise<number> {
  const row = await db
    .prepare(
      `INSERT INTO rate (key, minute, count) VALUES (?, ?, 1)
       ON CONFLICT (key, minute) DO UPDATE SET count = count + 1
       RETURNING count`,
    )
    .bind(key, windowEnd)
    .first<{ count: number }>();
  return row?.count ?? 1;
}

/** Deletes rate rows of windows that ended before `beforeMinute`. */
export async function pruneRate(db: D1Database, beforeMinute: number): Promise<void> {
  await db.prepare("DELETE FROM rate WHERE minute < ?").bind(beforeMinute).run();
}

const PRO_PRODUCTS = Object.keys(PRODUCTS).filter((id) => PRODUCTS[id].plan === "pro").map((id) => `'${id}'`).join(", ");
/** Packs of tasks: purchases that are no plan. */
const PACK_PRODUCTS = Object.keys(PRODUCTS).filter((id) => PRODUCTS[id].kind === "pack").map((id) => `'${id}'`).join(", ");
/** A subscription that waits for its buyer: off, but it may go on, so it is asked about again. */
const ON_HOLD = "'SUBSCRIPTION_STATE_ON_HOLD'";

/**
 * Gives the installs that match `where` the best plan among their purchases: Pro before Plus, then the one that runs
 * longest; without any, the trial. So Plus bought for good comes back when Pro ends. A pack of tasks is no plan.
 */
function bestPlan(db: D1Database, now: number, where: string, ...binds: string[]): D1PreparedStatement {
  return db
    .prepare(
      `UPDATE installs SET (plan, plan_expires_at, product_id, purchase_token) = (
         SELECT plan, expires_at, product_id, purchase_token FROM (
           SELECT CASE WHEN product_id IN (${PRO_PRODUCTS}) THEN 'pro' ELSE 'plus' END AS plan, expires_at, product_id, purchase_token,
             expires_at > ? AS runs
           FROM purchases WHERE install_id = installs.id AND product_id NOT IN (${PACK_PRODUCTS}) AND (expires_at > ? OR state = ${ON_HOLD})
           UNION ALL SELECT 'trial', NULL, NULL, NULL, -1)
         ORDER BY runs DESC, plan = 'pro' DESC, expires_at DESC LIMIT 1)
       WHERE ${where}`,
    )
    .bind(now, now, ...binds);
}

/** A purchase as the shop that sold it describes it now. */
export interface Purchase {
  token: string;
  productId: string;
  expiresAt: number;
  state: string;
  /** The purchase it took the place of, which is over with it. */
  replaced?: string;
}

/**
 * Gives an install a verified purchase. The purchase moves to this install; one that held it before keeps what else
 * it has (one subscription, one active device). Paid usage is counted per subscription (not per install), so moving it
 * keeps the month's count.
 */
export async function applyPurchase(db: D1Database, installId: string, p: Purchase, now: number): Promise<void> {
  await db.batch([
    db
      .prepare("UPDATE purchases SET state = 'SUBSCRIPTION_STATE_EXPIRED', expires_at = MIN(expires_at, ?), updated_at = ? WHERE purchase_token = ?")
      .bind(now, now, p.replaced ?? ""),
    db
      .prepare(
        `INSERT INTO purchases (purchase_token, install_id, product_id, expires_at, state, updated_at)
         VALUES (?, ?, ?, ?, ?, ?)
         ON CONFLICT (purchase_token) DO UPDATE SET install_id = excluded.install_id, product_id = excluded.product_id,
           expires_at = excluded.expires_at, state = excluded.state, updated_at = excluded.updated_at`,
      )
      .bind(p.token, installId, p.productId, p.expiresAt, p.state, now),
    bestPlan(db, now, "id = ? OR purchase_token IN (?, ?)", installId, p.token, p.replaced ?? ""),
  ]);
}

/**
 * Notes what the web shop says about a purchase, asked at `askedAt`. It stays with the install that has it now (its
 * buyer may have moved it); a new one goes to `installId`, also when that wasn't known at first. An answer older than
 * the one noted changes nothing.
 */
export async function notePurchase(db: D1Database, installId: string, p: Purchase, askedAt: number): Promise<void> {
  await db.batch([
    db
      .prepare(
        `INSERT INTO purchases (purchase_token, install_id, product_id, expires_at, state, updated_at)
         VALUES (?, ?, ?, ?, ?, ?)
         ON CONFLICT (purchase_token) DO UPDATE SET product_id = excluded.product_id, expires_at = excluded.expires_at,
           state = excluded.state, updated_at = excluded.updated_at,
           install_id = CASE purchases.install_id WHEN '' THEN excluded.install_id ELSE purchases.install_id END
         WHERE excluded.updated_at >= purchases.updated_at`,
      )
      .bind(p.token, installId, p.productId, p.expiresAt, p.state, askedAt),
    bestPlan(db, askedAt, "id = (SELECT install_id FROM purchases WHERE purchase_token = ?)", p.token),
  ]);
}

export interface PurchaseRow {
  purchase_token: string;
  product_id: string;
  state: string;
  expires_at: number; // the expiry the shop last reported
  updated_at: number; // when the shop was last asked about it
}

export async function getPurchase(db: D1Database, purchaseToken: string): Promise<PurchaseRow | null> {
  return db.prepare("SELECT * FROM purchases WHERE purchase_token = ?").bind(purchaseToken).first<PurchaseRow>();
}

/** The plans an install has bought that run now, and the subscriptions that wait for their buyer. */
export async function livePurchases(db: D1Database, installId: string, now: number): Promise<PurchaseRow[]> {
  const found = await db
    .prepare(`SELECT * FROM purchases WHERE install_id = ? AND product_id NOT IN (${PACK_PRODUCTS}) AND (expires_at > ? OR state = ${ON_HOLD})`)
    .bind(installId, now)
    .all<PurchaseRow>();
  return found.results;
}

/** The packs of tasks an install has whose money is still here, the oldest first: that one is used up first. */
export async function livePacks(db: D1Database, installId: string, now: number): Promise<PurchaseRow[]> {
  const found = await db
    .prepare(`SELECT * FROM purchases WHERE install_id = ? AND product_id IN (${PACK_PRODUCTS}) AND expires_at > ? ORDER BY rowid`)
    .bind(installId, now)
    .all<PurchaseRow>();
  return found.results;
}

/** The shop confirmed a renewal: the plan runs to the new expiry. */
export async function renewPlan(db: D1Database, installId: string, purchaseToken: string, expiresAt: number, state: string, now: number) {
  await db.batch([
    db.prepare("UPDATE installs SET plan_expires_at = ? WHERE id = ? AND purchase_token = ?").bind(expiresAt, installId, purchaseToken),
    db
      .prepare("UPDATE purchases SET expires_at = ?, state = ?, updated_at = ? WHERE purchase_token = ?")
      .bind(expiresAt, state, now, purchaseToken),
  ]);
}

/** The shop says the subscription is over (lapsed, refunded, revoked): the install goes on with what else it has. */
export async function endPlan(db: D1Database, installId: string, purchaseToken: string, state: string, now: number) {
  await db.batch([
    db
      .prepare("UPDATE purchases SET state = ?, expires_at = MIN(expires_at, ?), updated_at = ? WHERE purchase_token = ?")
      .bind(state, now, now, purchaseToken),
    bestPlan(db, now, "id = ? AND purchase_token = ?", installId, purchaseToken),
  ]);
}

/**
 * The shop could not settle the subscription now (unreachable, renewal still pending, on hold): the plan runs until
 * `planExpiresAt` (null keeps it as is) and the time it was asked is noted, so it is not asked on every call.
 */
export async function holdPlan(
  db: D1Database,
  installId: string,
  purchaseToken: string,
  planExpiresAt: number | null,
  state: string | null,
  now: number,
) {
  await db.batch([
    db
      .prepare("UPDATE installs SET plan_expires_at = COALESCE(?, plan_expires_at) WHERE id = ? AND purchase_token = ?")
      .bind(planExpiresAt, installId, purchaseToken),
    db
      .prepare("UPDATE purchases SET state = COALESCE(?, state), updated_at = ? WHERE purchase_token = ?")
      .bind(state, now, purchaseToken),
  ]);
}
