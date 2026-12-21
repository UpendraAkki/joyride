import { describe, expect, it } from "vitest";
import schema from "../schema.sql?raw";
import * as store from "../src/store";
import { FakeD1, MIGRATIONS } from "./d1";

function shape(db: FakeD1) {
  const tables = db.rows("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name");
  return tables.map(({ name }) => ({
    name,
    columns: db.rows(`PRAGMA table_info(${name})`).map(({ name: c, type, notnull, dflt_value, pk }) => ({ c, type, notnull, dflt_value, pk })),
    indexes: db.rows(`PRAGMA index_list(${name})`).map(({ name: i, unique }) => ({ i, unique })),
  }));
}

describe("schema", () => {
  it("schema.sql is what the migrations build", () => {
    const fromSchema = new FakeD1();
    fromSchema.sql.exec(schema);
    expect(shape(FakeD1.migrated())).toEqual(shape(fromSchema));
  });

  it("a database made by the first schema keeps its rows through the migration", () => {
    const db = new FakeD1();
    db.sql.exec(MIGRATIONS[0]);
    db.sql.exec("INSERT INTO usage (install_id, period, tasks) VALUES ('install-1', 'trial', 2)");
    db.sql.exec("INSERT INTO tasks (install_id, task_id, period, created_at, calls) VALUES ('install-1', 't', 'trial', 1, 4)");
    for (const m of MIGRATIONS.slice(1)) db.sql.exec(m);
    expect(db.rows("SELECT owner, period, tasks FROM usage")).toEqual([{ owner: "install-1", period: "trial", tasks: 2 }]);
    expect(db.rows("SELECT task_id, calls, claim FROM tasks")).toEqual([{ task_id: "t", calls: 4, claim: null }]);
  });
});

describe("meter", () => {
  const slot = { installId: "i1", taskId: "t1", owner: "i1", period: "trial" };
  const reserve = (db: FakeD1, taskId = "t1", taskLimit = 3, maxCalls = 2) =>
    store.reserveCall(db.d1, { ...slot, taskId, taskLimit, maxCalls, now: 1 });

  it("counts a new task once, joins it after, and stops at the call cap", async () => {
    const db = FakeD1.migrated();
    expect(await reserve(db)).toEqual({ kind: "task" });
    expect(await reserve(db)).toEqual({ kind: "call" });
    expect(await reserve(db)).toEqual({ kind: "too_long" });
    expect(await store.tasksUsed(db.d1, "i1", "trial")).toBe(1);
  });

  it("refuses a new task when none is left, and a limit of 0 opens none", async () => {
    const db = FakeD1.migrated();
    expect(await reserve(db, "a", 1)).toEqual({ kind: "task" });
    expect(await reserve(db, "b", 1)).toEqual({ kind: "limit", used: 1 });
    expect(await reserve(FakeD1.migrated(), "c", 0)).toEqual({ kind: "limit", used: 0 });
  });

  it("racing first calls of one task count it once", async () => {
    const db = FakeD1.migrated();
    const rs = await Promise.all(Array.from({ length: 6 }, () => reserve(db, "same", 3, 10)));
    expect(rs.filter((r) => r.kind === "task")).toHaveLength(1);
    expect(rs.filter((r) => r.kind === "call")).toHaveLength(5);
    expect(await store.tasksUsed(db.d1, "i1", "trial")).toBe(1);
  });

  it("gives back a failed first call, or one call of a task others joined", async () => {
    const db = FakeD1.migrated();
    await reserve(db, "x", 3, 10);
    await store.releaseCall(db.d1, { ...slot, taskId: "x" }, true);
    expect(db.rows("SELECT * FROM tasks")).toEqual([]);
    expect(await store.tasksUsed(db.d1, "i1", "trial")).toBe(0);

    await reserve(db, "y", 3, 10);
    await reserve(db, "y", 3, 10);
    await store.releaseCall(db.d1, { ...slot, taskId: "y" }, true);
    expect(db.rows("SELECT calls FROM tasks")).toEqual([{ calls: 1 }]);
    expect(await store.tasksUsed(db.d1, "i1", "trial")).toBe(1);
  });
});
