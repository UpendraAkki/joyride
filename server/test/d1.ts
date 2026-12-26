// A D1Database stand-in over Node's built-in SQLite, so tests run the real SQL (upserts, RETURNING, batches).
// Every statement first yields to the event loop, so requests run with Promise.all interleave statement by
// statement the way parallel Worker requests do against D1 (each statement atomic, nothing more).
import initial from "../migrations/0001_initial.sql?raw";
import subscriptionUsage from "../migrations/0002_subscription_usage.sql?raw";
import webPurchases from "../migrations/0003_web_purchases.sql?raw";
import waitlist from "../migrations/0004_waitlist.sql?raw";

// Vite does not know node:sqlite as a builtin; ask Node for it directly.
const { DatabaseSync } = (globalThis as any).process.getBuiltinModule("node:sqlite");

export const MIGRATIONS = [initial, subscriptionUsage, webPurchases, waitlist];

const tick = () => new Promise<void>((resolve) => setTimeout(resolve, 0));

export class FakeD1 {
  readonly sql: any = new DatabaseSync(":memory:");
  /** Statements whose SQL matches throw, like a failing D1 write. */
  failOn: RegExp | null = null;

  /** A database set up by the migrations, as `wrangler d1 migrations apply` does. */
  static migrated(): FakeD1 {
    const db = new FakeD1();
    for (const m of MIGRATIONS) db.sql.exec(m);
    return db;
  }

  prepare(query: string): FakeStatement {
    return new FakeStatement(this, query, []);
  }

  async batch(statements: FakeStatement[]) {
    await tick();
    this.sql.exec("BEGIN");
    try {
      const out = statements.map((s) => s.runNow());
      this.sql.exec("COMMIT");
      return out;
    } catch (e) {
      this.sql.exec("ROLLBACK");
      throw e;
    }
  }

  /** Rows of a query, for assertions. */
  rows(query: string, ...params: unknown[]): Record<string, any>[] {
    return this.sql.prepare(query).all(...params).map((r: object) => ({ ...r }));
  }

  get d1(): D1Database {
    return this as unknown as D1Database;
  }
}

export class FakeStatement {
  constructor(
    private readonly db: FakeD1,
    readonly query: string,
    private readonly params: unknown[],
  ) {}

  bind(...params: unknown[]): FakeStatement {
    return new FakeStatement(this.db, this.query, params);
  }

  private check() {
    if (this.db.failOn?.test(this.query)) throw new Error("D1_ERROR: injected failure");
  }

  /** Like D1: rows of a RETURNING (or SELECT) statement in results, rows written in meta.changes. */
  runNow() {
    this.check();
    const results = this.db.rows(this.query, ...this.params);
    const changes = this.db.sql.prepare("SELECT changes() AS n").get().n;
    return { success: true, results, meta: { changes: Number(changes) } };
  }

  async first(column?: string) {
    await tick();
    this.check();
    const row = this.db.rows(this.query, ...this.params)[0] ?? null;
    return column ? (row?.[column] ?? null) : row;
  }

  async run() {
    await tick();
    return this.runNow();
  }

  async all() {
    await tick();
    this.check();
    return { success: true, results: this.db.rows(this.query, ...this.params), meta: {} };
  }
}
