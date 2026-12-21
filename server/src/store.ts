// D1 access. Every query is parameterised; no request bodies are ever written here.
// D1 runs each statement, and each batch, atomically, so the meter below reserves with conditional statements
// (reading a count and writing it back later would let parallel calls all see the same count).
import type { Plan, Reserved } from "./plans";

export interface InstallRow {
  id: string;
  created_at: number;
  plan: string;
  plan_expires_at: number | null;
  product_id: string | null;
  purchase_token: string | null;
  google_sub: string | null;
}

/** A new install. `trialUsed` > 0 starts its trial already used (no free tasks; it can still subscribe). */
export async function createInstall(db: D1Database, id: string, now: number, trialUsed = 0): Promise<void> {
  const insert = db.prepare("INSERT INTO installs (id, created_at, plan) VALUES (?, ?, 'trial')").bind(id, now);
  if (trialUsed <= 0) {
    await insert.run();
    return;
  }
  await db.batch([
    insert,
    db.prepare("INSERT INTO usage (owner, period, tasks) VALUES (?, 'trial', ?) ON CONFLICT (owner, period) DO NOTHING").bind(id, trialUsed),
  ]);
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

/**
 * Gives an install a paid plan from a verified purchase. The purchase token moves to this install;
 * any other install that held it drops back to trial (one subscription, one active device).
 * Paid usage is counted per subscription (not per install), so moving it keeps the month's count.
 */
export async function applyPurchase(
  db: D1Database,
  installId: string,
  purchaseToken: string,
  productId: string,
  plan: Plan,
  expiresAt: number,
  state: string,
  now: number,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        `UPDATE installs SET plan = 'trial', plan_expires_at = NULL, product_id = NULL, purchase_token = NULL
         WHERE purchase_token = ? AND id != ?`,
      )
      .bind(purchaseToken, installId),
    db
      .prepare("UPDATE installs SET plan = ?, plan_expires_at = ?, product_id = ?, purchase_token = ? WHERE id = ?")
      .bind(plan, expiresAt, productId, purchaseToken, installId),
    db
      .prepare(
        `INSERT INTO purchases (purchase_token, install_id, product_id, expires_at, state, updated_at)
         VALUES (?, ?, ?, ?, ?, ?)
         ON CONFLICT (purchase_token) DO UPDATE SET install_id = excluded.install_id, product_id = excluded.product_id,
           expires_at = excluded.expires_at, state = excluded.state, updated_at = excluded.updated_at`,
      )
      .bind(purchaseToken, installId, productId, expiresAt, state, now),
  ]);
}

export interface PurchaseRow {
  expires_at: number; // the expiry Play last reported
  updated_at: number; // when Play was last asked about it
}

export async function getPurchase(db: D1Database, purchaseToken: string): Promise<PurchaseRow | null> {
  return db.prepare("SELECT expires_at, updated_at FROM purchases WHERE purchase_token = ?").bind(purchaseToken).first<PurchaseRow>();
}

/** Play confirmed a renewal: the plan runs to the new expiry. */
export async function renewPlan(db: D1Database, installId: string, purchaseToken: string, expiresAt: number, state: string, now: number) {
  await db.batch([
    db.prepare("UPDATE installs SET plan_expires_at = ? WHERE id = ? AND purchase_token = ?").bind(expiresAt, installId, purchaseToken),
    db
      .prepare("UPDATE purchases SET expires_at = ?, state = ?, updated_at = ? WHERE purchase_token = ?")
      .bind(expiresAt, state, now, purchaseToken),
  ]);
}

/** Play says the subscription is over (lapsed, refunded, revoked): the install drops to trial. */
export async function endPlan(db: D1Database, installId: string, purchaseToken: string, state: string, now: number) {
  await db.batch([
    db
      .prepare(
        `UPDATE installs SET plan = 'trial', plan_expires_at = NULL, product_id = NULL, purchase_token = NULL
         WHERE id = ? AND purchase_token = ?`,
      )
      .bind(installId, purchaseToken),
    db.prepare("UPDATE purchases SET state = ?, updated_at = ? WHERE purchase_token = ?").bind(state, now, purchaseToken),
  ]);
}

/**
 * Play could not settle the subscription now (unreachable, renewal still pending, on hold): the plan runs until
 * `planExpiresAt` (null keeps it as is) and the time Play was asked is noted, so it is not asked on every call.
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
