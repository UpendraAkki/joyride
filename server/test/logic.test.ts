import { describe, expect, it } from "vitest";
import {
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
  shopOf,
  setupRefusal,
  taskKind,
  resetsAt,
  secondsUntil,
  validTaskId,
  webPrices,
  windowEnd,
  type Limits,
} from "../src/plans";
import { productStatus, subscriptionStatus } from "../src/play";
import { BadRequest, MAX_IMAGES, MAX_TEXT_CHARS, prepare } from "../src/proxy";
import { sha256Hex, signToken, verifyToken } from "../src/token";
import { usageOfJson, usageOfSse } from "../src/tokens-used";

const limits: Limits = { trialTasks: 3, proTasksPerMonth: 300, maxCallsPerTask: 400, maxCallsPerTrialTask: 150, setupTasks: 2, maxCallsPerSetupTask: 80 };
const now = Date.UTC(2026, 11, 20, 12, 0, 0);

describe("plans", () => {
  it("paid plans fall back to trial after expiry", () => {
    expect(effectivePlan("pro", now + 1000, now)).toBe("pro");
    expect(effectivePlan("pro", now - 1000, now)).toBe("trial");
    expect(effectivePlan("byok", null, now)).toBe("trial");
    expect(effectivePlan("plus", now + 1000, now)).toBe("plus");
    expect(effectivePlan("byok", now + 1000, now)).toBe("plus");
    expect(paidPlan("byok") && paidPlan("plus") && paidPlan("pro")).toBe(true);
    expect(paidPlan("trial")).toBe(false);
    expect(effectivePlan("weird", null, now)).toBe("trial");
  });

  it("periods and resets", () => {
    expect(period("trial", now)).toBe("trial");
    expect(period("pro", now)).toBe("2026-12");
    expect(resetsAt("pro", now)).toBe("2027-01-01T00:00:00.000Z");
    expect(resetsAt("trial", now)).toBeNull();
  });

  it("a trial out of tasks gets 402 limit with the usage fields", () => {
    expect(refusal("trial", { kind: "limit", used: 3 }, limits, now)).toEqual({
      status: 402,
      body: { error: "limit", plan: "trial", used: 3, limit: 3, resets_at: null },
    });
  });

  it("reserved tasks and calls go through", () => {
    expect(refusal("trial", { kind: "task" }, limits, now)).toBeNull();
    expect(refusal("pro", { kind: "call" }, limits, now)).toBeNull();
  });

  it("caps calls per task, lower on the trial", () => {
    expect(maxCalls("pro", limits)).toBe(400);
    expect(maxCalls("trial", limits)).toBe(150);
    expect(refusal("pro", { kind: "too_long" }, limits, now)).toMatchObject({ status: 429, body: { error: "task_too_long", max_calls: 400 } });
    expect(refusal("trial", { kind: "too_long" }, limits, now)).toMatchObject({ status: 429, body: { error: "task_too_long", max_calls: 150 } });
  });

  it("pro gets 300 a month with a reset time", () => {
    const r = refusal("pro", { kind: "limit", used: 300 }, limits, now);
    expect(r).toMatchObject({ status: 402, body: { error: "limit", limit: 300, resets_at: "2027-01-01T00:00:00.000Z" } });
  });

  it("plus never uses the proxy, and keeps the error code the app knows", () => {
    expect(ownKeyRefusal(limits, now)).toMatchObject({ status: 402, body: { error: "byok", plan: "plus", used: 0, limit: 0 } });
  });

  it("setup runs have their own small allowance and never open the paywall", () => {
    expect(taskKind("setup")).toBe("setup");
    expect(taskKind(" Setup ")).toBe("setup");
    expect(taskKind(null)).toBe("task");
    expect(taskKind("demo")).toBe("task");
    expect(setupRefusal({ kind: "task" }, limits)).toBeNull();
    expect(setupRefusal({ kind: "call" }, limits)).toBeNull();
    expect(setupRefusal({ kind: "limit", used: 2 }, limits)).toMatchObject({ status: 402, body: { error: "setup_limit", limit: 2 } });
    expect(setupRefusal({ kind: "too_long" }, limits)).toMatchObject({ status: 429, body: { error: "task_too_long", max_calls: 80 } });
  });

  it("fixed windows end on UTC minute, hour and day boundaries", () => {
    const t = Date.UTC(2026, 11, 20, 12, 34, 56);
    const minute = minuteBucket(t);
    expect(windowEnd(t, 1)).toBe(minute);
    expect(windowEnd(t, 60)).toBe(minuteBucket(Date.UTC(2026, 11, 20, 12, 59)));
    expect(windowEnd(t, 1440)).toBe(minuteBucket(Date.UTC(2026, 11, 20, 23, 59)));
    expect(secondsUntil(windowEnd(t, 1), t)).toBe(4);
    expect(secondsUntil(windowEnd(t, 1440), t)).toBe((11 * 60 + 25) * 60 + 4);
  });

  it("rate-limits IPv6 by /64 and IPv4 by address", () => {
    expect(ipRateKey("203.0.113.7")).toBe("203.0.113.7");
    expect(ipRateKey("::ffff:203.0.113.7")).toBe("203.0.113.7");
    const a = ipRateKey("2001:db8:85a3:12:1:2:3:4");
    expect(a).toBe("2001:db8:85a3:12::/64");
    expect(ipRateKey("2001:DB8:85A3:0012:ffff:eeee:dddd:cccc")).toBe(a);
    expect(ipRateKey("2001:db8:85a3:12::99")).toBe(a);
    expect(ipRateKey("2001:db8:85a3:13::1")).not.toBe(a);
    expect(ipRateKey("2001:db8::1")).toBe("2001:db8:0:0::/64");
    expect(ipRateKey("fe80::1%eth0")).toBe("fe80:0:0:0::/64");
    expect(ipRateKey("::1")).toBe("0:0:0:0::/64");
    expect(ipRateKey("unknown")).toBe("unknown");
  });

  it("products, task ids, minute buckets", () => {
    expect(productPlan("dothis_pro_monthly")).toBe("pro");
    expect(productPlan("dothis_pro_yearly")).toBe("pro");
    expect(productPlan("dothis_plus_monthly")).toBe("plus");
    expect(productPlan("dothis_plus_yearly")).toBe("plus");
    expect(productPlan("dothis_own_it")).toBe("plus");
    expect(productPlan("dothis_byok_monthly")).toBe("plus");
    expect(productPlan("other")).toBeNull();
    expect(productKind("dothis_own_it")).toBe("inapp");
    expect(productKind("dothis_plus_yearly")).toBe("subs");
    expect(productKind("other")).toBeNull();
    expect(validTaskId("abc-123_X")).toBe(true);
    expect(validTaskId("")).toBe(false);
    expect(validTaskId("a b")).toBe(false);
    expect(validTaskId(null)).toBe(false);
    expect(minuteBucket(120_500)).toBe(2);
  });
});

describe("tokens", () => {
  it("round-trips and rejects tampering", async () => {
    const t = await signToken({ iid: "install-1", iat: 1 }, "secret");
    expect(await verifyToken(t, "secret")).toEqual({ iid: "install-1", iat: 1 });
    expect(await verifyToken(t, "other")).toBeNull();
    const [p, , s] = t.split(".");
    const forged = `${p}.${btoa(JSON.stringify({ iid: "install-2", iat: 1 })).replace(/=+$/, "")}.${s}`;
    expect(await verifyToken(forged, "secret")).toBeNull();
    expect(await verifyToken("garbage", "secret")).toBeNull();
  });

  it("keys a subscription by the SHA-256 of its purchase token", async () => {
    expect(await sha256Hex("abc")).toBe("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
  });
});

describe("usage parsing", () => {
  it("reads the usage chunk of an OpenAI-style stream", () => {
    const sse = [
      'data: {"choices":[{"delta":{"content":"hi"}}]}',
      'data: {"choices":[],"usage":{"prompt_tokens":1200,"completion_tokens":40}}',
      "data: [DONE]",
    ].join("\n\n");
    expect(usageOfSse(sse)).toEqual({ input: 1200, output: 40 });
  });

  it("reads chat and decisions bodies", () => {
    expect(usageOfJson('{"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"thoughtsTokenCount":2}}')).toEqual({ input: 10, output: 7 });
    expect(usageOfJson('[{"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":1}},{"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":9}}]')).toEqual({ input: 10, output: 9 });
    expect(usageOfJson('{"answers":{},"usage":{"total_input_tokens":800}}')).toEqual({ input: 800, output: 0 });
    expect(usageOfJson("not json")).toEqual({ input: 0, output: 0 });
  });
});

describe("proxy prepare", () => {
  const chat = ["gemini-flash-lite-latest", "gemini-flash-latest"];
  const dec = ["gemini-decision-2"];
  const chatOf = (body: Record<string, unknown>) => JSON.parse(prepare({ kind: "chat" }, JSON.stringify(body), "K", chat, dec).body);

  /** What the app's ChatCompletionsClient.body() sends (system, user text + screenshot, a tool round trip). */
  const appBody = {
    model: "gemini-flash-lite-latest",
    messages: [
      { role: "system", content: "You are DoThis." },
      {
        role: "user",
        content: [
          { type: "text", text: "open settings" },
          { type: "image_url", image_url: { url: "data:image/jpeg;base64,/9j/AAAA" } },
        ],
      },
      {
        role: "assistant",
        content: null,
        tool_calls: [
          {
            id: "c1",
            type: "function",
            function: { name: "tap", arguments: '{"id":3}' },
            extra_content: { google: { thought_signature: "sig" } },
          },
        ],
      },
      { role: "tool", tool_call_id: "c1", content: "ok" },
    ],
    tools: [{ type: "function", function: { name: "tap", description: "Tap", parameters: { type: "object", properties: {} } } }],
    stream: true,
    stream_options: { include_usage: true },
    reasoning_effort: "medium",
  };

  it("passes the app's own request through, adding only the output ceiling", () => {
    const p = prepare({ kind: "chat" }, JSON.stringify(appBody), "KEY", chat, dec);
    expect(p.url).toBe("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions");
    expect(p.headers.authorization).toBe("Bearer KEY");
    expect(JSON.parse(p.body)).toEqual({ ...appBody, max_tokens: 16_384 });
  });

  it("forces usage on streamed chat and strips models/ prefix", () => {
    expect(chatOf({ model: "models/gemini-flash-lite-latest", stream: true })).toEqual({
      model: "gemini-flash-lite-latest",
      stream: true,
      stream_options: { include_usage: true },
      max_tokens: 16_384,
    });
  });

  it("forces one answer and drops Google's extra_body", () => {
    const b = chatOf({ model: "gemini-flash-latest", n: 8, extra_body: { google: { thinking_config: { thinking_budget: 24576 } } } });
    expect(b.n).toBeUndefined();
    expect(b.extra_body).toBeUndefined();
  });

  it("caps output tokens", () => {
    expect(chatOf({ model: "gemini-flash-latest", max_tokens: 1_000_000 }).max_tokens).toBe(16_384);
    expect(chatOf({ model: "gemini-flash-latest", max_tokens: 500 }).max_tokens).toBe(500);
    expect(chatOf({ model: "gemini-flash-latest", max_tokens: "lots" }).max_tokens).toBe(16_384);
    const b = chatOf({ model: "gemini-flash-latest", max_completion_tokens: 99_999 });
    expect(b.max_completion_tokens).toBe(16_384);
    expect(b.max_tokens).toBeUndefined();
    const own = JSON.parse(prepare({ kind: "chat" }, '{"model":"gemini-flash-latest","max_tokens":9000}', "K", chat, dec, 4096).body);
    expect(own.max_tokens).toBe(4096);
  });

  it("lowers reasoning effort above medium", () => {
    expect(chatOf({ model: "gemini-flash-latest", reasoning_effort: "high" }).reasoning_effort).toBe("medium");
    expect(chatOf({ model: "gemini-flash-latest", reasoning_effort: "xhigh" }).reasoning_effort).toBe("medium");
    expect(chatOf({ model: "gemini-flash-latest", reasoning_effort: "low" }).reasoning_effort).toBe("low");
    expect(chatOf({ model: "gemini-flash-latest", reasoning_effort: 7 }).reasoning_effort).toBeUndefined();
    expect(chatOf({ model: "gemini-flash-latest" }).reasoning_effort).toBeUndefined();
  });

  it("allows function tools only", () => {
    const search = { model: "gemini-flash-latest", tools: [{ type: "function", function: { name: "f" } }, { type: "google_search" }] };
    expect(() => chatOf(search)).toThrow(expect.objectContaining({ code: "tool_not_allowed", status: 400 }));
    expect(() => chatOf({ model: "gemini-flash-latest", tools: "all" })).toThrow(BadRequest);
  });

  it("caps text and images but not the image data the app attaches", () => {
    const image = (chars: number) => ({ type: "image_url", image_url: { url: "data:image/jpeg;base64," + "A".repeat(chars) } });
    // 6 MB of attached photos (the app's own image budget) with a little text passes.
    const photos = { model: "gemini-flash-latest", messages: [{ role: "user", content: [{ type: "text", text: "hi" }, ...Array(12).fill(image(500_000))] }] };
    expect(() => chatOf(photos)).not.toThrow();
    const tooMany = { model: "gemini-flash-latest", messages: [{ role: "user", content: Array(MAX_IMAGES + 1).fill(image(10)) }] };
    expect(() => chatOf(tooMany)).toThrow(expect.objectContaining({ code: "too_large", status: 413 }));
    const text = { model: "gemini-flash-latest", messages: [{ role: "user", content: "x".repeat(MAX_TEXT_CHARS) }] };
    expect(() => chatOf(text)).toThrow(expect.objectContaining({ code: "too_large", status: 413 }));
    const decision = JSON.stringify({ model: "gemini-decision-2", input: "x".repeat(MAX_TEXT_CHARS) });
    expect(() => prepare({ kind: "decisions" }, decision, "K", chat, dec)).toThrow(expect.objectContaining({ status: 413 }));
  });

  it("rejects models off the list and bodies that are not objects", () => {
    expect(() => prepare({ kind: "chat" }, '{"model":"gemini-2.5-pro"}', "K", chat, dec)).toThrow(BadRequest);
    expect(() => prepare({ kind: "decisions" }, '{"model":"gemini-flash-latest"}', "K", chat, dec)).toThrow(BadRequest);
    expect(() => prepare({ kind: "chat" }, "null", "K", chat, dec)).toThrow(expect.objectContaining({ code: "bad_json" }));
  });

  it("routes decisions calls with our key", () => {
    const p = prepare({ kind: "decisions" }, '{"model":"gemini-decision-2","input":"x"}', "K", chat, dec);
    expect(p.url).toBe("https://generativelanguage.googleapis.com/v1beta/decisions");
    expect(p.headers["x-goog-api-key"]).toBe("K");
    expect(p.body).toBe('{"model":"gemini-decision-2","input":"x"}');
  });
});

describe("play status", () => {
  const item = (expiry: number) => ({ productId: "dothis_pro_monthly", expiryTime: new Date(expiry).toISOString() });
  it("active, cancelled-but-paid, expired", () => {
    expect(subscriptionStatus({ subscriptionState: "SUBSCRIPTION_STATE_ACTIVE", lineItems: [item(now + 1e6)] }, "dothis_pro_monthly", now).active).toBe(true);
    expect(subscriptionStatus({ subscriptionState: "SUBSCRIPTION_STATE_CANCELED", lineItems: [item(now + 1e6)] }, "dothis_pro_monthly", now).active).toBe(true);
    expect(subscriptionStatus({ subscriptionState: "SUBSCRIPTION_STATE_EXPIRED", lineItems: [item(now - 1)] }, "dothis_pro_monthly", now).active).toBe(false);
    expect(subscriptionStatus({ subscriptionState: "SUBSCRIPTION_STATE_ACTIVE", lineItems: [item(now + 1e6)] }, "dothis_byok_monthly", now).active).toBe(false);
    expect(subscriptionStatus({ subscriptionState: "SUBSCRIPTION_STATE_ON_HOLD", lineItems: [item(now + 1e6)] }, "dothis_pro_monthly", now).active).toBe(false);
    const changed = { subscriptionState: "SUBSCRIPTION_STATE_ACTIVE", lineItems: [item(now + 1e6)], linkedPurchaseToken: "the-old-one" };
    expect(subscriptionStatus(changed, "dothis_pro_monthly", now).replaced).toBe("the-old-one");
  });

  it("reads one-time purchases: bought, refunded, pending", () => {
    expect(productStatus({ purchaseState: 0, acknowledgementState: 0 })).toEqual({ active: true, state: "PURCHASED", needsAck: true });
    expect(productStatus({ purchaseState: 0, acknowledgementState: 1 })).toEqual({ active: true, state: "PURCHASED", needsAck: false });
    expect(productStatus({ purchaseState: 1 })).toEqual({ active: false, state: "CANCELED", needsAck: false });
    expect(productStatus({ purchaseState: 2 })).toEqual({ active: false, state: "PENDING", needsAck: false });
    expect(productStatus({})).toEqual({ active: false, state: "UNKNOWN", needsAck: false });
  });
});

describe("sales switch", () => {
  it("opens both shops with one word, or each by its name", () => {
    for (const shop of ["play", "web"] as const) {
      expect(salesOpen("open", shop)).toBe(true);
      expect(salesOpen(" Open ", shop)).toBe(true);
      expect(salesOpen("web, play", shop)).toBe(true);
      expect(salesOpen("closed", shop)).toBe(false);
      expect(salesOpen("", shop)).toBe(false);
      expect(salesOpen(undefined, shop)).toBe(false);
    }
    expect(salesOpen("web", "web")).toBe(true);
    expect(salesOpen("web", "play")).toBe(false);
    expect(salesOpen("play", "web")).toBe(false);
  });

  it("takes a copy of the app that doesn't say where it sells for one from Play", () => {
    expect(shopOf(null)).toBe("play");
    expect(shopOf("Web")).toBe("web");
    expect(shopOf("elsewhere")).toBe("play");
  });
});

describe("prices of the web shop", () => {
  const PRICES = '{"IN":{"currency":"INR","dothis_own_it":4999},"BR":{"currency":"BRL","dothis_own_it":0},"MX":{"currency":"MXN","typo":10}}';

  it("differ only where the setting says so, and only when all of it makes sense", () => {
    expect(webPrices(PRICES, "IN")).toEqual({ currency: "INR", dothis_own_it: 4999 });
    for (const country of ["US", "BR", "MX", null]) expect(webPrices(PRICES, country)).toBeNull();
    expect(webPrices("{oops", "IN")).toBeNull();
    expect(webPrices(undefined, "IN")).toBeNull();
  });
});
