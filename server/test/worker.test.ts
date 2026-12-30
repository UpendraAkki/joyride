// The Worker end to end: real SQL (test/d1.ts), Google's API and Play mocked. Requests run in parallel interleave
// statement by statement, as parallel Worker requests do against D1.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Env } from "../src/env";
import worker from "../src/index";
import { PlayError, verifyProduct, verifySubscription, type SubscriptionStatus } from "../src/play";
import { FakeD1 } from "./d1";

vi.mock("../src/play", async (importOriginal) => {
  const real = await importOriginal<typeof import("../src/play")>();
  return { ...real, verifySubscription: vi.fn(), verifyProduct: vi.fn() };
});
const verify = vi.mocked(verifySubscription);
const verifyOnce = vi.mocked(verifyProduct);

const T0 = Date.UTC(2026, 11, 21, 10, 0, 0);
const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const PRO = "dothis_pro_monthly";

let db: FakeD1;
let vars: Partial<Env>;
let pending: Promise<unknown>[];
/** What Google answers next (status per call; 200 = a streamed answer with usage). */
let googleStatus: number[];
let googleBodies: any[];
let consoleError: ReturnType<typeof vi.spyOn>;

const ctx = {
  waitUntil: (p: Promise<unknown>) => void pending.push(p),
  passThroughOnException: () => undefined,
} as unknown as ExecutionContext;

function env(): Env {
  return {
    DB: db.d1,
    GEMINI_API_KEY: "OUR_GEMINI_KEY",
    TOKEN_SECRET: "test-secret",
    PLAY_SERVICE_ACCOUNT: "{}",
    PLAY_PACKAGE_NAME: "bot.thee.dothis",
    CHAT_MODELS: "gemini-flash-lite-latest,gemini-flash-latest",
    DECISION_MODELS: "gemini-decision-2",
    TRIAL_TASKS: "3",
    PRO_TASKS_PER_MONTH: "300",
    RATE_PER_MINUTE: "100000",
    MAX_CALLS_PER_TASK: "400",
    MAX_CALLS_PER_TRIAL_TASK: "150",
    REGISTRATIONS_PER_IP_PER_DAY: "1000",
    TRIALS_PER_HOUR: "1000",
    ...vars,
  };
}

function fetchWorker(path: string, init: RequestInit = {}): Promise<Response> {
  return worker.fetch(new Request(`https://api.test${path}`, init), env(), ctx);
}

let ipCounter = 0;
async function register(ip = `198.51.100.${++ipCounter}`): Promise<Response> {
  return fetchWorker("/v1/register", { method: "POST", headers: { "cf-connecting-ip": ip }, body: "{}" });
}

async function newInstall(ip?: string): Promise<{ token: string; install_id: string; used: number }> {
  const res = await register(ip);
  expect(res.status).toBe(200);
  return res.json();
}

const appBody = {
  model: "gemini-flash-lite-latest",
  messages: [
    { role: "system", content: "You are DoThis." },
    { role: "user", content: [{ type: "text", text: "open settings" }] },
  ],
  tools: [{ type: "function", function: { name: "tap", description: "Tap", parameters: { type: "object" } } }],
  stream: true,
  stream_options: { include_usage: true },
  reasoning_effort: "medium",
};

function chat(token: string, taskId: string, body: object = appBody, kind?: string): Promise<Response> {
  const headers: Record<string, string> = { authorization: `Bearer ${token}`, "x-task-id": taskId, "content-type": "application/json" };
  if (kind) headers["x-task-kind"] = kind;
  return fetchWorker("/v1/openai/chat/completions", { method: "POST", headers, body: JSON.stringify(body) });
}

async function usageOf(token: string): Promise<any> {
  const res = await fetchWorker("/v1/usage", { headers: { authorization: `Bearer ${token}` } });
  expect(res.status).toBe(200);
  return res.json();
}

const count = (rs: Response[], status: number) => rs.filter((r) => r.status === status).length;

function active(expiresAt: number): SubscriptionStatus {
  return { active: true, expiresAt, state: "SUBSCRIPTION_STATE_ACTIVE", needsAck: false };
}

async function buyPro(token: string, purchaseToken: string, expiresAt: number): Promise<Response> {
  verify.mockResolvedValueOnce(active(expiresAt));
  return fetchWorker("/v1/purchase", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({ purchaseToken, productId: PRO }),
  });
}

const googleFetch = vi.fn(async (url: string, init: RequestInit) => {
  googleBodies.push(JSON.parse(String(init.body)));
  const status = googleStatus.shift() ?? 200;
  if (status !== 200) return new Response('{"error":{"message":"busy"}}', { status, headers: { "content-type": "application/json" } });
  const sse = 'data: {"choices":[{"delta":{"content":"ok"},"finish_reason":"stop"}]}\n\n' +
    'data: {"choices":[],"usage":{"prompt_tokens":1000,"completion_tokens":20}}\n\ndata: [DONE]\n\n';
  return new Response(sse, { status: 200, headers: { "content-type": "text/event-stream" } });
});

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(T0);
  db = FakeD1.migrated();
  vars = {};
  pending = [];
  googleStatus = [];
  googleBodies = [];
  googleFetch.mockClear();
  verify.mockReset();
  verifyOnce.mockReset();
  vi.stubGlobal("fetch", googleFetch);
  // Failures are logged by message only; keep the test output quiet.
  consoleError = vi.spyOn(console, "error").mockImplementation(() => undefined);
});

afterEach(async () => {
  await Promise.all(pending);
  vi.unstubAllGlobals();
  vi.useRealTimers();
  consoleError.mockRestore();
});

describe("1. tasks and calls are reserved before Google is called", () => {
  it("parallel first calls of different tasks open no more than the trial's 3 tasks", async () => {
    const { token } = await newInstall();
    const rs = await Promise.all(Array.from({ length: 20 }, (_, i) => chat(token, `task-${i}`)));
    expect(count(rs, 200)).toBe(3);
    expect(count(rs, 402)).toBe(17);
    expect(googleFetch).toHaveBeenCalledTimes(3);
    const refused = await rs.find((r) => r.status === 402)!.json();
    expect(refused).toEqual({ error: "limit", plan: "trial", used: 3, limit: 3, resets_at: null });
    expect(await usageOf(token)).toMatchObject({ plan: "trial", used: 3, limit: 3 });
  });

  it("parallel calls of one task stop at the per-task call cap and count one task", async () => {
    vars.MAX_CALLS_PER_TRIAL_TASK = "5";
    const { token } = await newInstall();
    const rs = await Promise.all(Array.from({ length: 12 }, () => chat(token, "same-task")));
    expect(count(rs, 200)).toBe(5);
    expect(count(rs, 429)).toBe(7);
    expect(googleFetch).toHaveBeenCalledTimes(5);
    expect(await rs.find((r) => r.status === 429)!.json()).toMatchObject({ error: "task_too_long", max_calls: 5 });
    expect((await usageOf(token)).used).toBe(1);
  });

  it("a failed first call gives its task back; failed later calls do not count toward the cap", async () => {
    vars.MAX_CALLS_PER_TRIAL_TASK = "2";
    const { token } = await newInstall();
    googleStatus = [503];
    expect((await chat(token, "t1")).status).toBe(503);
    expect((await usageOf(token)).used).toBe(0);
    expect(db.rows("SELECT * FROM tasks")).toEqual([]);

    googleStatus = [200, 500, 200];
    expect((await chat(token, "t1")).status).toBe(200);
    expect((await chat(token, "t1")).status).toBe(500);
    expect((await chat(token, "t1")).status).toBe(200);
    const over = await chat(token, "t1");
    expect(over.status).toBe(429);
    expect(googleFetch).toHaveBeenCalledTimes(4);
    expect((await usageOf(token)).used).toBe(1);
  });

  it("a bad request never holds a task", async () => {
    const { token } = await newInstall();
    expect((await chat(token, "t1", { ...appBody, model: "gemini-2.5-pro" })).status).toBe(403);
    expect((await chat(token, "t2", { ...appBody, tools: [{ type: "google_search" }] })).status).toBe(400);
    expect(googleFetch).not.toHaveBeenCalled();
    expect((await usageOf(token)).used).toBe(0);
  });

  it("meters calls and tokens of a successful call", async () => {
    const { token, install_id } = await newInstall();
    const res = await chat(token, "t1");
    expect(await res.text()).toContain('"usage"');
    await Promise.all(pending);
    expect(db.rows("SELECT tasks, calls, input_tokens, output_tokens FROM usage WHERE owner = ?", install_id)).toEqual([
      { tasks: 1, calls: 1, input_tokens: 1000, output_tokens: 20 },
    ]);
  });
});

describe("2. free trials cannot be farmed", () => {
  it("registrations per minute count an IPv6 /64 as one address", async () => {
    for (let i = 1; i <= 10; i++) expect((await register(`2001:db8:1:2::${i.toString(16)}`)).status).toBe(200);
    const blocked = await register("2001:db8:1:2:ffff:ffff:ffff:ffff");
    expect(blocked.status).toBe(429);
    expect(await blocked.json()).toMatchObject({ error: "rate_limited" });
    expect((await register("2001:db8:1:3::1")).status).toBe(200);
  });

  it("a day's share of free trials per IP; the next ones there can only buy, and a flood is turned away", async () => {
    vars.REGISTRATIONS_PER_IP_PER_DAY = "1";
    expect((await newInstall("203.0.113.9")).used).toBe(0);
    // A second phone behind the same address: nothing free, but a plan can be bought.
    const second = await newInstall("203.0.113.9");
    expect(second.used).toBe(3);
    expect((await chat(second.token, "t1")).status).toBe(402);
    expect((await chat(second.token, "s1", appBody, "setup")).status).toBe(402);
    expect((await buyPro(second.token, "from-a-crowd", T0 + 30 * DAY)).status).toBe(200);
    expect((await chat(second.token, "t2")).status).toBe(200);
    // Someone else is not touched by it, nor is the hour's count of trials.
    expect((await newInstall("203.0.113.10")).used).toBe(0);
    expect(db.rows("SELECT count FROM rate WHERE key = 'trials'")).toEqual([{ count: 2 }]);

    for (let i = 3; i <= 20; i++) {
      vi.setSystemTime(T0 + i * 60_000);
      expect((await register("203.0.113.9")).status).toBe(200);
    }
    const blocked = await register("203.0.113.9");
    expect(blocked.status).toBe(429);
    expect(blocked.headers.get("retry-after")).toBe(String(14 * 3600 - 20 * 60)); // until UTC midnight
    vi.setSystemTime(T0 + DAY);
    expect((await newInstall("203.0.113.9")).used).toBe(0);
  });

  it("past the hourly trial cap a new install can subscribe but gets nothing free", async () => {
    vars.TRIALS_PER_HOUR = "2";
    expect((await newInstall()).used).toBe(0);
    expect((await newInstall()).used).toBe(0);
    const late = await newInstall();
    expect(late).toMatchObject({ plan: "trial", used: 3, limit: 3 });
    const res = await chat(late.token, "t1");
    expect(res.status).toBe(402);
    const setup = await chat(late.token, "s1", appBody, "setup");
    expect(setup.status).toBe(402);
    expect(await setup.json()).toMatchObject({ error: "setup_limit" });
    expect(googleFetch).not.toHaveBeenCalled();
    expect((await buyPro(late.token, "late-purchase", T0 + 30 * DAY)).status).toBe(200);
    expect((await chat(late.token, "t2")).status).toBe(200);

    vi.setSystemTime(T0 + HOUR);
    expect((await newInstall()).used).toBe(0);
  });

  it("a trial task makes at most 150 calls by default, a paid one 400", async () => {
    vars = { MAX_CALLS_PER_TRIAL_TASK: undefined, MAX_CALLS_PER_TASK: undefined }; // the defaults
    const trial = await newInstall();
    expect((await chat(trial.token, "t1")).status).toBe(200);
    db.sql.prepare("UPDATE tasks SET calls = 149 WHERE install_id = ?").run(trial.install_id);
    expect((await chat(trial.token, "t1")).status).toBe(200);
    const over = await chat(trial.token, "t1");
    expect(over.status).toBe(429);
    expect(await over.json()).toMatchObject({ error: "task_too_long", max_calls: 150 });

    const paid = await newInstall();
    await buyPro(paid.token, "p1", T0 + 30 * DAY);
    expect((await chat(paid.token, "t1")).status).toBe(200);
    db.sql.prepare("UPDATE tasks SET calls = 399 WHERE install_id = ?").run(paid.install_id);
    expect((await chat(paid.token, "t1")).status).toBe(200);
    expect(await (await chat(paid.token, "t1")).json()).toMatchObject({ error: "task_too_long", max_calls: 400 });
  });
});

describe("3. one call's cost has a ceiling", () => {
  it("the native generateContent routes are gone", async () => {
    const { token } = await newInstall();
    for (const method of ["generateContent", "streamGenerateContent"]) {
      const res = await fetchWorker(`/v1/models/gemini-flash-latest:${method}`, {
        method: "POST",
        headers: { authorization: `Bearer ${token}`, "x-task-id": "t1" },
        body: "{}",
      });
      expect(res.status).toBe(404);
    }
  });

  it("the app's request reaches Google with one answer, capped output and effort", async () => {
    const { token } = await newInstall();
    expect((await chat(token, "t1", { ...appBody, n: 4, reasoning_effort: "high", max_tokens: 200_000 })).status).toBe(200);
    expect(googleBodies[0]).toMatchObject({ reasoning_effort: "medium", max_tokens: 16_384, stream: true });
    expect(googleBodies[0].n).toBeUndefined();
    expect((await chat(token, "t1")).status).toBe(200);
    expect(googleBodies[1]).toEqual({ ...appBody, max_tokens: 16_384 });
  });

  it("refuses bodies over 8 MB before reading them", async () => {
    const { token } = await newInstall();
    const res = await fetchWorker("/v1/openai/chat/completions", {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "x-task-id": "t1", "content-length": String(8 * 1024 * 1024 + 1) },
      body: "{}",
    });
    expect(res.status).toBe(413);
    expect(await res.json()).toMatchObject({ error: "too_large" });
  });

  it("decisions go to Google with our key", async () => {
    const { token } = await newInstall();
    const res = await fetchWorker("/v1/decisions", {
      method: "POST",
      headers: { "x-goog-api-key": token, "x-task-id": "t1" },
      body: JSON.stringify({ model: "gemini-decision-2", input: "screen", questions: {} }),
    });
    expect(res.status).toBe(200);
    const [url, init] = googleFetch.mock.calls[0];
    expect(url).toBe("https://generativelanguage.googleapis.com/v1beta/decisions");
    expect((init.headers as Record<string, string>)["x-goog-api-key"]).toBe("OUR_GEMINI_KEY");
  });
});

describe("4. paid usage is counted per subscription", () => {
  it("moving a subscription to a fresh install keeps the month's count", async () => {
    vars.PRO_TASKS_PER_MONTH = "3";
    const a = await newInstall();
    expect((await buyPro(a.token, "purchase-1", T0 + 30 * DAY)).status).toBe(200);
    expect((await chat(a.token, "a1")).status).toBe(200);
    expect((await chat(a.token, "a2")).status).toBe(200);
    expect(await usageOf(a.token)).toMatchObject({ plan: "pro", used: 2, limit: 3 });

    const b = await newInstall();
    const moved = await buyPro(b.token, "purchase-1", T0 + 30 * DAY);
    expect(await moved.json()).toMatchObject({ plan: "pro", used: 2, limit: 3 });
    expect(await usageOf(b.token)).toMatchObject({ plan: "pro", used: 2 });
    expect((await chat(b.token, "b1")).status).toBe(200);
    const over = await chat(b.token, "b2");
    expect(over.status).toBe(402);
    expect(await over.json()).toMatchObject({ error: "limit", plan: "pro", used: 3, limit: 3 });
    expect((await usageOf(a.token)).plan).toBe("trial");
  });

  it("a change of plan in Google Play ends the old one, also on another phone", async () => {
    const a = await newInstall();
    expect((await buyPro(a.token, "pro-old", T0 + 30 * DAY)).status).toBe(200);
    // Down to Plus: Play's new purchase names the one it took the place of.
    verify.mockResolvedValueOnce({ ...active(T0 + 60 * DAY), replaced: "pro-old" });
    const b = await newInstall();
    const changed = await fetchWorker("/v1/purchase", {
      method: "POST",
      headers: { authorization: `Bearer ${b.token}` },
      body: JSON.stringify({ purchaseToken: "plus-new", productId: "dothis_plus_yearly" }),
    });
    expect(await changed.json()).toMatchObject({ plan: "plus" });
    expect((await usageOf(a.token)).plan).toBe("trial");
    expect(db.rows("SELECT purchase_token, state FROM purchases ORDER BY purchase_token")).toEqual([
      { purchase_token: "plus-new", state: "SUBSCRIPTION_STATE_ACTIVE" },
      { purchase_token: "pro-old", state: "SUBSCRIPTION_STATE_EXPIRED" },
    ]);
  });
});

describe("5. paid plans are re-checked with Play when they expire", () => {
  async function expiredPro(): Promise<{ token: string; install_id: string }> {
    const install = await newInstall();
    expect((await buyPro(install.token, "renewing", T0 + HOUR)).status).toBe(200);
    vi.setSystemTime(T0 + 2 * HOUR);
    return install;
  }

  it("a renewal keeps the plan", async () => {
    const { token } = await expiredPro();
    verify.mockResolvedValueOnce(active(T0 + 31 * DAY));
    expect(await usageOf(token)).toMatchObject({ plan: "pro", expires_at: new Date(T0 + 31 * DAY).toISOString() });
    expect((await chat(token, "t1")).status).toBe(200);
    expect(verify).toHaveBeenCalledTimes(2); // the purchase and one re-check
  });

  it("a refunded or revoked subscription loses the plan", async () => {
    const { token, install_id } = await expiredPro();
    verify.mockResolvedValueOnce({ active: false, expiresAt: T0 + 90 * 60_000, state: "SUBSCRIPTION_STATE_EXPIRED", needsAck: false });
    expect((await usageOf(token)).plan).toBe("trial");
    expect(db.rows("SELECT plan, purchase_token FROM installs WHERE id = ?", install_id)).toEqual([{ plan: "trial", purchase_token: null }]);
    expect(db.rows("SELECT state FROM purchases")).toEqual([{ state: "SUBSCRIPTION_STATE_EXPIRED" }]);
    await usageOf(token);
    expect(verify).toHaveBeenCalledTimes(2);
  });

  it("a purchase Play no longer knows loses the plan", async () => {
    const { token } = await expiredPro();
    verify.mockRejectedValueOnce(new PlayError(402, "Google Play does not know this purchase"));
    expect((await usageOf(token)).plan).toBe("trial");
  });

  it("while Play is unreachable the plan holds for 3 days past its expiry, asking Play every 15 minutes", async () => {
    const { token } = await expiredPro();
    verify.mockRejectedValue(new PlayError(503, "Google Play check failed (500)"));
    expect((await usageOf(token)).plan).toBe("pro");
    expect((await chat(token, "t1")).status).toBe(200);
    expect(verify).toHaveBeenCalledTimes(2);

    vi.setSystemTime(T0 + 2 * HOUR + 16 * 60_000);
    expect((await usageOf(token)).plan).toBe("pro");
    expect(verify).toHaveBeenCalledTimes(3);

    vi.setSystemTime(T0 + HOUR + 3 * DAY + 60_000);
    expect((await usageOf(token)).plan).toBe("trial");
    await usageOf(token);
    expect(verify).toHaveBeenCalledTimes(4);

    verify.mockResolvedValueOnce(active(T0 + 40 * DAY));
    vi.setSystemTime(T0 + HOUR + 3 * DAY + 20 * 60_000);
    expect((await usageOf(token)).plan).toBe("pro");
  });

  it("a renewal Play has not settled yet holds the plan too", async () => {
    const { token } = await expiredPro();
    verify.mockResolvedValueOnce({ active: false, expiresAt: T0 + HOUR, state: "SUBSCRIPTION_STATE_ACTIVE", needsAck: false });
    expect((await usageOf(token)).plan).toBe("pro");
  });
});

describe("10. bookkeeping after Google answered never fails the call", () => {
  it("a failing usage write still returns Google's answer", async () => {
    const { token } = await newInstall();
    db.failOn = /input_tokens = input_tokens/;
    const res = await chat(token, "t1");
    expect(res.status).toBe(200);
    expect(await res.text()).toContain("[DONE]");
    await expect(Promise.all(pending)).resolves.toBeDefined();
    expect(consoleError).toHaveBeenCalledWith("meter", "D1_ERROR: injected failure");
    expect(googleFetch).toHaveBeenCalledTimes(1);
  });

  it("a failing release still returns Google's error, not a 500", async () => {
    const { token } = await newInstall();
    db.failOn = /DELETE FROM tasks|calls = calls - 1/;
    googleStatus = [429];
    const res = await chat(token, "t1");
    expect(res.status).toBe(429);
    expect(await res.json()).toEqual({ error: { message: "busy" } });
  });
});

describe("statuses stay what the app expects", () => {
  it("plus (and the old own-key product) is refused with 402 byok", async () => {
    for (const productId of ["dothis_plus_monthly", "dothis_byok_monthly"]) {
      const install = await newInstall();
      verify.mockResolvedValueOnce(active(T0 + 30 * DAY));
      await fetchWorker("/v1/purchase", {
        method: "POST",
        headers: { authorization: `Bearer ${install.token}` },
        body: JSON.stringify({ purchaseToken: `own-key-${productId}`, productId }),
      });
      const res = await chat(install.token, "t1");
      expect(res.status).toBe(402);
      expect(await res.json()).toMatchObject({ error: "byok", plan: "plus", used: 0, limit: 0 });
    }
  });
});

describe("one-time Own it", () => {
  async function buyOwnIt(token: string, purchaseToken: string): Promise<Response> {
    verifyOnce.mockResolvedValueOnce({ active: true, state: "PURCHASED", needsAck: false });
    return fetchWorker("/v1/purchase", {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: JSON.stringify({ purchaseToken, productId: "dothis_own_it" }),
    });
  }

  it("gives Plus, checked with Play's one-time API, and holds for a month before asking again", async () => {
    const { token } = await newInstall();
    const res = await buyOwnIt(token, "once-1");
    expect(res.status).toBe(200);
    expect(await res.json()).toMatchObject({ plan: "plus", limit: 0 });
    expect(verifyOnce).toHaveBeenCalledWith("{}", "bot.thee.dothis", "dothis_own_it", "once-1");
    expect(verify).not.toHaveBeenCalled();
    vi.setSystemTime(T0 + 29 * DAY);
    expect(await usageOf(token)).toMatchObject({ plan: "plus" });
    expect(verifyOnce).toHaveBeenCalledTimes(1);
  });

  it("still bought a month later: Plus goes on; refunded: back to free", async () => {
    const { token } = await newInstall();
    await buyOwnIt(token, "once-2");
    vi.setSystemTime(T0 + 31 * DAY);
    verifyOnce.mockResolvedValueOnce({ active: true, state: "PURCHASED", needsAck: false });
    expect(await usageOf(token)).toMatchObject({ plan: "plus" });
    vi.setSystemTime(T0 + 62 * DAY);
    verifyOnce.mockResolvedValueOnce({ active: false, state: "CANCELED", needsAck: false });
    expect(await usageOf(token)).toMatchObject({ plan: "trial" });
  });

  it("a pending one-time purchase is not active yet", async () => {
    const { token } = await newInstall();
    verifyOnce.mockResolvedValueOnce({ active: false, state: "PENDING", needsAck: false });
    const res = await fetchWorker("/v1/purchase", {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
      body: JSON.stringify({ purchaseToken: "once-3", productId: "dothis_own_it" }),
    });
    expect(res.status).toBe(402);
    expect(await res.json()).toMatchObject({ error: "purchase_inactive" });
  });
});

describe("setup runs (the bot fetching the person's own key)", () => {
  it("never use a demo task, work on Plus too, and stop after SETUP_TASKS", async () => {
    const { token } = await newInstall();
    googleStatus = [200, 200, 200];
    expect((await chat(token, "s1", appBody, "setup")).status).toBe(200);
    expect((await chat(token, "s2", appBody, "setup")).status).toBe(200);
    await Promise.all(pending);
    expect(await usageOf(token)).toMatchObject({ plan: "trial", used: 0, limit: 3 });
    const third = await chat(token, "s3", appBody, "setup");
    expect(third.status).toBe(402);
    expect(await third.json()).toMatchObject({ error: "setup_limit", limit: 2 });
    // One run is short: it goes the same way every time.
    db.sql.prepare("UPDATE tasks SET calls = 80 WHERE task_id = 's1'").run();
    expect(await (await chat(token, "s1", appBody, "setup")).json()).toMatchObject({ error: "task_too_long", max_calls: 80 });

    const plus = await newInstall();
    verify.mockResolvedValueOnce(active(T0 + 30 * DAY));
    await fetchWorker("/v1/purchase", {
      method: "POST",
      headers: { authorization: `Bearer ${plus.token}` },
      body: JSON.stringify({ purchaseToken: "plus-setup", productId: "dothis_plus_monthly" }),
    });
    expect((await chat(plus.token, "s1", appBody, "setup")).status).toBe(200);
    expect((await chat(plus.token, "t1")).status).toBe(402);
  });
});

describe("sales switch (early access until the Play products exist)", () => {
  it("is told without a token, and with the usage, so the app can hide the plans", async () => {
    const closed = await fetchWorker("/v1/config");
    expect(closed.status).toBe(200);
    expect(await closed.json()).toEqual({ sales: false });
    const install = await newInstall();
    expect(await usageOf(install.token)).toMatchObject({ plan: "trial", sales: false });

    vars.SALES = "open";
    expect(await (await fetchWorker("/v1/config")).json()).toEqual({ sales: true });
    expect(await usageOf(install.token)).toMatchObject({ plan: "trial", sales: true });
    const registered = await (await register()).json();
    expect(registered).toMatchObject({ plan: "trial", sales: true });
  });
});

describe("the website copy's code update", () => {
  it("answers the manifest without a token, and with a bundle when one is set", async () => {
    vars.UPDATE_VERSION = "3";
    const bare = await fetchWorker("/v1/app-update");
    expect(bare.status).toBe(200);
    expect(await bare.json()).toEqual({ version: "3" });

    vars.UPDATE_BUNDLE_URL = "https://cdn.test/update-3.dex";
    vars.UPDATE_BUNDLE_SHA256 = "A".repeat(64);
    vars.UPDATE_BUNDLE_SIZE = "2048";
    const withBundle = await fetchWorker("/v1/app-update");
    expect(await withBundle.json()).toEqual({
      version: "3",
      bundle: { url: "https://cdn.test/update-3.dex", sha256: "a".repeat(64), size: 2048 },
    });
  });

  it("answers with a default version when nothing is set", async () => {
    expect(await (await fetchWorker("/v1/app-update")).json()).toEqual({ version: "1" });
  });
});
