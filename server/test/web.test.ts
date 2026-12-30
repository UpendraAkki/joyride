// Plans bought on the web, end to end: the whole Worker and real SQL against a stand-in for Dodo Payments that keeps
// payments and subscriptions the way its API describes them.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Env } from "../src/env";
import worker from "../src/index";
import { FakeD1 } from "./d1";

const T0 = Date.UTC(2026, 11, 21, 10, 0, 0);
const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const SECRET = btoa("a secret of the shop");
const PRODUCTS = {
  dothis_plus_monthly: "pdt_plus_m",
  dothis_plus_yearly: "pdt_plus_y",
  dothis_own_it: "pdt_own",
  dothis_pro_monthly: "pdt_pro_m",
  dothis_pro_yearly: "pdt_pro_y",
  dothis_pack_60: "pdt_pack",
};
/** Paid once: no subscription comes of them. */
const ONCE = [PRODUCTS.dothis_own_it, PRODUCTS.dothis_pack_60];

let db: FakeD1;
let vars: Partial<Env>;
let shop: FakeShop;
let consoleError: ReturnType<typeof vi.spyOn>;
const ctx = { waitUntil: () => undefined, passThroughOnException: () => undefined } as unknown as ExecutionContext;

const iso = (time: number) => new Date(time).toISOString();

/** Dodo Payments with the few calls we use. [asked] lists them, as "METHOD /path". */
class FakeShop {
  payments: Record<string, any> = {};
  subscriptions: Record<string, any> = {};
  sessions: Record<string, any> = {};
  asked: string[] = [];
  opened: any[] = [];
  /** What it answers instead of an answer: down, over its limit, or no longer taking our key. */
  refuses = 0;
  /** Whether a checkout's metadata is on the subscription, too. Its docs promise it only for the payment. */
  tellsSubscriptions = true;
  private count = 0;

  fetch = async (url: string, init: RequestInit = {}): Promise<Response> => {
    const { pathname, searchParams } = new URL(url);
    const method = init.method ?? "GET";
    const body = init.body ? JSON.parse(String(init.body)) : undefined;
    this.asked.push(`${method} ${pathname}`);
    if (this.refuses) return new Response("no", { status: this.refuses });
    if (new Headers(init.headers).get("authorization") !== "Bearer shop-key") return new Response("no", { status: 401 });
    const [, kind, id, rest] = pathname.split("/");
    const found = (thing: any) => (thing ? Response.json(thing) : new Response("unknown", { status: 404 }));
    if (method === "POST" && pathname === "/checkouts") {
      const session = { session_id: `cks_${++this.count}`, checkout_url: `https://checkout.example/${this.count}` };
      this.opened.push(body);
      this.sessions[session.session_id] = { id: session.session_id, payment_id: null, payment_status: null, body };
      return Response.json(session);
    }
    if (method === "POST" && rest === "customer-portal") return Response.json({ link: `https://portal.example/${id}` });
    if (method === "PATCH" && kind === "subscriptions") {
      if (!this.subscriptions[id] || this.subscriptions[id].status === "cancelled") return new Response("not active", { status: 409 });
      Object.assign(this.subscriptions[id], body);
    }
    if (method === "GET" && pathname === "/payments") {
      const items = Object.values(this.payments)
        .filter((p) => p.subscription_id === searchParams.get("subscription_id") && p.status === searchParams.get("status"))
        .sort((a, b) => Date.parse(b.created_at) - Date.parse(a.created_at))
        // An item of the list has no disputes, only what became of the last one.
        .map(({ disputes, product_cart, ...item }) => ({ ...item, dispute_status: disputes.at(-1)?.dispute_status ?? null }));
      return Response.json({ items: items.slice(0, Number(searchParams.get("page_size"))) });
    }
    return found((this as any)[kind === "checkouts" ? "sessions" : kind]?.[id]);
  };

  /** Someone pays on the page of a checkout; for a subscription, [until] is the next billing date. */
  pay(sessionId: string, until = Date.now() + 30 * DAY): { paymentId: string; subscriptionId: string | null } {
    const session = this.sessions[sessionId];
    const product = session.body.product_cart[0].product_id;
    const paymentId = `pay_payment${++this.count}`;
    const subscriptionId = ONCE.includes(product) ? null : `sub_subscription${this.count}`;
    const common = { metadata: session.body.metadata, customer: { customer_id: `cus_${this.count}` } };
    this.payments[paymentId] = {
      payment_id: paymentId,
      subscription_id: subscriptionId,
      status: "succeeded",
      refund_status: null,
      disputes: [],
      created_at: iso(Date.now()),
      product_cart: subscriptionId ? null : session.body.product_cart,
      ...common,
    };
    if (subscriptionId) {
      this.subscriptions[subscriptionId] = {
        subscription_id: subscriptionId,
        product_id: product,
        status: "active",
        next_billing_date: iso(until),
        cancel_at_next_billing_date: false,
        payment_frequency_count: 1,
        payment_frequency_interval: product.endsWith("_y") ? "Year" : "Month",
        ...common,
        ...(this.tellsSubscriptions ? {} : { metadata: {} }),
      };
    }
    Object.assign(session, { payment_id: paymentId, payment_status: "succeeded" });
    return { paymentId, subscriptionId };
  }

  /** The next payment of a subscription. */
  renew(subscriptionId: string, until: number): string {
    const paymentId = `pay_payment${++this.count}`;
    const { metadata, customer } = this.subscriptions[subscriptionId];
    const paid = { payment_id: paymentId, subscription_id: subscriptionId, status: "succeeded", refund_status: null, disputes: [], created_at: iso(Date.now()) };
    this.payments[paymentId] = { ...paid, metadata, customer };
    Object.assign(this.subscriptions[subscriptionId], { status: "active", next_billing_date: iso(until) });
    return paymentId;
  }
}

function env(): Env {
  return {
    DB: db.d1,
    GEMINI_API_KEY: "k",
    TOKEN_SECRET: "test-secret",
    PLAY_PACKAGE_NAME: "bot.thee.dothis",
    CHAT_MODELS: "m",
    DECISION_MODELS: "d",
    TRIAL_TASKS: "3",
    PRO_TASKS_PER_MONTH: "300",
    RATE_PER_MINUTE: "100000",
    MAX_CALLS_PER_TASK: "400",
    REGISTRATIONS_PER_IP_PER_DAY: "1000",
    TRIALS_PER_HOUR: "1000",
    SALES: "web",
    DODO_API_KEY: "shop-key",
    DODO_WEBHOOK_SECRET: `whsec_${SECRET}`,
    DODO_PRODUCTS: Object.entries(PRODUCTS).map((p) => p.join("=")).join(", "),
    ...vars,
  };
}

const fetchWorker = (path: string, init: RequestInit = {}) => worker.fetch(new Request(`https://api.test${path}`, init), env(), ctx);

async function newInstall(): Promise<string> {
  const res = await fetchWorker("/v1/register", { method: "POST", headers: { "x-shop": "web" }, body: "{}" });
  return ((await res.json()) as any).token;
}

function post(token: string, path: string, body: object = {}): Promise<Response> {
  return fetchWorker(path, { method: "POST", headers: { authorization: `Bearer ${token}`, "x-shop": "web" }, body: JSON.stringify(body) });
}

async function usageOf(token: string): Promise<any> {
  return (await fetchWorker("/v1/usage", { headers: { authorization: `Bearer ${token}`, "x-shop": "web" } })).json();
}

/** Opens a checkout in the app and pays there. */
async function buy(token: string, productId: string, until?: number) {
  const res = await post(token, "/v1/checkout", { productId });
  expect(res.status).toBe(200);
  const { id, url } = (await res.json()) as any;
  expect(url).toMatch(/^https:/);
  return { checkout: id as string, ...shop.pay(id, until) };
}

async function sign(id: string, seconds: number, raw: string, secret = SECRET): Promise<string> {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(atob(secret)), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const made = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(`${id}.${seconds}.${raw}`));
  return `v1,${btoa(String.fromCharCode(...new Uint8Array(made)))}`;
}

/** A signed message from the shop. */
async function message(type: string, data: object, change: { secret?: string; sentAt?: number } = {}): Promise<Response> {
  const raw = JSON.stringify({ business_id: "bus", type, timestamp: iso(Date.now()), data });
  const seconds = Math.floor((change.sentAt ?? Date.now()) / 1000);
  return fetchWorker("/v1/webhooks/dodo", {
    method: "POST",
    headers: { "webhook-id": "msg_1", "webhook-timestamp": String(seconds), "webhook-signature": `v1,AAAA ${await sign("msg_1", seconds, raw, change.secret)}` },
    body: raw,
  });
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(T0);
  db = FakeD1.migrated();
  shop = new FakeShop();
  vars = {};
  vi.stubGlobal("fetch", shop.fetch);
  consoleError = vi.spyOn(console, "error").mockImplementation(() => undefined);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
  consoleError.mockRestore();
});

describe("whether the web shop is open", () => {
  const config = async (headers: Record<string, string> = { "x-shop": "web" }) => (await fetchWorker("/v1/config", { headers })).json() as Promise<any>;

  it("needs SALES and a finished set-up, and says nothing about Google Play", async () => {
    expect(await config()).toEqual({ sales: true, prices: null, portal: null, products: Object.keys(PRODUCTS) });
    // Only what the shop is set up to sell is offered.
    vars = { DODO_PRODUCTS: "dothis_own_it=pdt_own" };
    expect((await config()).products).toEqual(["dothis_own_it"]);
    vars = {};
    expect(await config({})).toEqual({ sales: false });
    vars = { SALES: "closed" };
    expect(await config()).toEqual({ sales: false });
    vars = { DODO_WEBHOOK_SECRET: undefined };
    expect(await config()).toEqual({ sales: false });
    vars = { DODO_PRODUCTS: "typo=pdt_1" };
    expect(await config()).toEqual({ sales: false });
  });

  it("tells the prices of the country someone is in", async () => {
    vars = { WEB_PRICES: '{"IN":{"currency":"INR","dothis_own_it":4999}}', DODO_PORTAL: "https://portal.example/login" };
    expect(await config({ "x-shop": "web", "cf-ipcountry": "IN" })).toEqual({
      sales: true,
      prices: { currency: "INR", dothis_own_it: 4999 },
      portal: "https://portal.example/login",
      products: Object.keys(PRODUCTS),
    });
    expect((await config({ "x-shop": "web", "cf-ipcountry": "US" })).prices).toBeNull();
  });

  it("opens no checkout while it is closed, or for something it doesn't sell", async () => {
    const token = await newInstall();
    expect((await post(token, "/v1/checkout", { productId: "dothis_byok_monthly" })).status).toBe(400);
    vars = { SALES: "play" };
    expect((await post(token, "/v1/checkout", { productId: "dothis_own_it" })).status).toBe(403);
    expect(shop.asked).toEqual([]);
  });
});

describe("buying", () => {
  it("a message from the shop turns the plan on, for the install that opened the checkout", async () => {
    const token = await newInstall();
    const other = await newInstall();
    const { paymentId, subscriptionId } = await buy(token, "dothis_pro_monthly", T0 + 30 * DAY);
    expect(shop.opened[0]).toMatchObject({
      product_cart: [{ product_id: "pdt_pro_m", quantity: 1 }],
      minimal_address: true,
      return_url: "https://api.test/paid",
    });
    vars = { PAID_URL: "https://dothis.bot/paid" };
    await post(other, "/v1/checkout", { productId: "dothis_own_it" });
    expect(shop.opened[1]).toMatchObject({ return_url: "https://dothis.bot/paid" });
    expect((await usageOf(token)).plan).toBe("trial");

    expect((await message("payment.succeeded", { payment_id: paymentId, subscription_id: subscriptionId })).status).toBe(200);
    expect(await usageOf(token)).toMatchObject({
      plan: "pro",
      used: 0,
      limit: 300,
      sales: true,
      bought: { product: "dothis_pro_monthly", shop: "web", code: subscriptionId, goes_on: "renews", at: iso(T0 + 30 * DAY) },
    });
    expect((await usageOf(other)).plan).toBe("trial");
  });

  it("asking about the checkout does too, when the message got lost, but only for whoever opened it", async () => {
    const token = await newInstall();
    const other = await newInstall();
    const opened = (await (await post(token, "/v1/checkout", { productId: "dothis_own_it" })).json()) as any;
    expect(await (await post(token, "/v1/checkout/check", { id: opened.id })).json()).toMatchObject({ plan: "trial", done: false });
    const { paymentId } = shop.pay(opened.id);
    expect(await (await post(other, "/v1/checkout/check", { id: opened.id })).json()).toMatchObject({ plan: "trial", done: false });
    expect(await (await post(token, "/v1/checkout/check", { id: opened.id })).json()).toMatchObject({
      plan: "plus",
      done: true,
      bought: { product: "dothis_own_it", shop: "web", code: paymentId, goes_on: "for_good" },
    });
    // For good: still there years later, without asking anyone.
    vi.setSystemTime(T0 + 3000 * DAY);
    const asked = shop.asked.length;
    expect((await usageOf(token)).plan).toBe("plus");
    expect(shop.asked.length).toBe(asked);
  });

  it("the same subscription can't be bought twice, and nothing of Plus once it is theirs for good", async () => {
    const token = await newInstall();
    const { paymentId } = await buy(token, "dothis_plus_yearly");
    await message("payment.succeeded", { payment_id: paymentId });
    expect((await post(token, "/v1/checkout", { productId: "dothis_plus_yearly" })).status).toBe(409);

    const owner = await newInstall();
    await message("payment.succeeded", { payment_id: (await buy(owner, "dothis_own_it")).paymentId });
    // Also while Pro is what runs.
    await message("payment.succeeded", { payment_id: (await buy(owner, "dothis_pro_monthly")).paymentId });
    for (const productId of ["dothis_own_it", "dothis_plus_yearly", "dothis_plus_monthly"]) {
      const res = await post(owner, "/v1/checkout", { productId });
      expect(res.status).toBe(409);
      expect(await res.json()).toEqual({ error: "already_bought" });
    }
    expect((await post(owner, "/v1/checkout", { productId: "dothis_pro_yearly" })).status).toBe(200);
  });

  it("finds its install when only the payment carries what we gave the checkout", async () => {
    shop.tellsSubscriptions = false;
    const token = await newInstall();
    const opened = (await (await post(token, "/v1/checkout", { productId: "dothis_pro_yearly" })).json()) as any;
    const { paymentId, subscriptionId } = shop.pay(opened.id, T0 + 365 * DAY);
    // The first message is about the subscription alone: its payment is not in the list yet.
    const payment = shop.payments[paymentId];
    delete shop.payments[paymentId];
    expect((await message("subscription.active", { subscription_id: subscriptionId })).status).toBe(200);
    expect((await usageOf(token)).plan).toBe("trial");
    shop.payments[paymentId] = payment;
    await message("payment.succeeded", { payment_id: paymentId });
    expect((await usageOf(token)).plan).toBe("pro");
  });

  it("a plan sold under an older product goes on, and the newest product is the one sold", async () => {
    const token = await newInstall();
    const { paymentId } = await buy(token, "dothis_own_it");
    vars = { DODO_PRODUCTS: "dothis_own_it=pdt_own, dothis_own_it=pdt_own_new" };
    await message("payment.succeeded", { payment_id: paymentId });
    expect((await usageOf(token)).plan).toBe("plus");
    await post(await newInstall(), "/v1/checkout", { productId: "dothis_own_it" });
    expect(shop.opened.at(-1).product_cart[0].product_id).toBe("pdt_own_new");
  });

  it("a copy from Google Play neither opens a checkout nor the shop's page", async () => {
    const token = await newInstall();
    await message("payment.succeeded", { payment_id: (await buy(token, "dothis_plus_yearly")).paymentId });
    const play = (path: string, body: object) =>
      fetchWorker(path, { method: "POST", headers: { authorization: `Bearer ${token}` }, body: JSON.stringify(body) });
    expect((await play("/v1/checkout", { productId: "dothis_pro_yearly" })).status).toBe(403);
    expect((await play("/v1/manage", {})).status).toBe(404);
  });

  it("a plan that takes another's place stops the old one from renewing, once", async () => {
    const token = await newInstall();
    const plus = await buy(token, "dothis_plus_monthly", T0 + 30 * DAY);
    await message("payment.succeeded", { payment_id: plus.paymentId });
    const pro = await buy(token, "dothis_pro_monthly", T0 + 30 * DAY);
    expect(shop.opened[1].metadata.replaces).toBe(plus.subscriptionId);
    await message("payment.succeeded", { payment_id: pro.paymentId });
    await message("payment.succeeded", { payment_id: pro.paymentId });
    expect(shop.asked.filter((a) => a.startsWith("PATCH"))).toEqual([`PATCH /subscriptions/${plus.subscriptionId}`]);
    expect(shop.subscriptions[plus.subscriptionId!].cancel_at_next_billing_date).toBe(true);
    expect((await usageOf(token)).plan).toBe("pro");
  });

  it("a plan that takes the place of one nobody could renew ends that at once, so it is never charged after all", async () => {
    const token = await newInstall();
    const plus = await buy(token, "dothis_plus_monthly", T0 + 30 * DAY);
    await message("payment.succeeded", { payment_id: plus.paymentId });
    vi.setSystemTime(T0 + 30 * DAY);
    shop.subscriptions[plus.subscriptionId!].status = "on_hold";
    await message("subscription.on_hold", { subscription_id: plus.subscriptionId });
    // The same plan again, with another card.
    const again = await buy(token, "dothis_plus_monthly", T0 + 60 * DAY);
    await message("payment.succeeded", { payment_id: again.paymentId });
    expect(shop.subscriptions[plus.subscriptionId!].status).toBe("cancelled");
    expect(await usageOf(token)).toMatchObject({ plan: "plus", bought: { code: again.subscriptionId, goes_on: "renews" } });
  });

  it("Plus bought for good is back when Pro ends", async () => {
    const token = await newInstall();
    await message("payment.succeeded", { payment_id: (await buy(token, "dothis_own_it")).paymentId });
    const pro = await buy(token, "dothis_pro_monthly", T0 + 30 * DAY);
    await message("payment.succeeded", { payment_id: pro.paymentId });
    expect((await usageOf(token)).plan).toBe("pro");
    Object.assign(shop.subscriptions[pro.subscriptionId!], { status: "expired" });
    await message("subscription.expired", { subscription_id: pro.subscriptionId });
    expect(await usageOf(token)).toMatchObject({ plan: "plus", bought: { goes_on: "for_good" } });
  });
});

describe("how a subscription goes on", () => {
  async function onPro() {
    const token = await newInstall();
    const bought = await buy(token, "dothis_pro_monthly", T0 + 30 * DAY);
    await message("payment.succeeded", { payment_id: bought.paymentId });
    return { token, subscription: shop.subscriptions[bought.subscriptionId!], id: bought.subscriptionId!, paymentId: bought.paymentId };
  }

  it("a cancelled one runs to the end of what is paid", async () => {
    const { token, subscription, id } = await onPro();
    subscription.cancel_at_next_billing_date = true;
    await message("subscription.updated", { subscription_id: id });
    expect(await usageOf(token)).toMatchObject({ plan: "pro", bought: { goes_on: "ends", at: iso(T0 + 30 * DAY) } });
    vi.setSystemTime(T0 + 30 * DAY + HOUR);
    expect((await usageOf(token)).plan).toBe("trial");
  });

  it("one whose renewal failed ends where the money ended, however it is cancelled", async () => {
    const { token, subscription, id } = await onPro();
    vi.setSystemTime(T0 + 32 * DAY);
    // The shop has already written the date after the one that failed.
    Object.assign(subscription, { status: "cancelled", next_billing_date: iso(T0 + 61 * DAY) });
    await message("subscription.cancelled", { subscription_id: id });
    expect((await usageOf(token)).plan).toBe("trial");
    expect(await (await post(token, "/v1/restore", { code: id })).json()).toMatchObject({ error: "purchase_inactive", state: "SUBSCRIPTION_STATE_EXPIRED" });
  });

  it("a year that is cancelled halfway runs to its end", async () => {
    const token = await newInstall();
    const { paymentId, subscriptionId } = await buy(token, "dothis_plus_yearly", T0 + 365 * DAY);
    await message("payment.succeeded", { payment_id: paymentId });
    vi.setSystemTime(T0 + 100 * DAY);
    shop.subscriptions[subscriptionId!].status = "cancelled";
    await message("subscription.cancelled", { subscription_id: subscriptionId });
    expect(await usageOf(token)).toMatchObject({ plan: "plus", bought: { goes_on: "ends", at: iso(T0 + 365 * DAY) } });
  });

  it("a payment that failed is said, then the plan stops, and comes back when it is paid", async () => {
    const { token, subscription, id } = await onPro();
    vi.setSystemTime(T0 + 30 * DAY);
    subscription.status = "past_due";
    await message("subscription.past_due", { subscription_id: id });
    expect(await usageOf(token)).toMatchObject({ plan: "pro", bought: { goes_on: "unpaid" } });
    // The shop goes on trying for weeks; the plan doesn't go on that long without money.
    vi.setSystemTime(T0 + 36 * DAY);
    expect(await usageOf(token)).toMatchObject({ plan: "trial", bought: { goes_on: "unpaid" } });
    subscription.status = "on_hold";
    await message("subscription.on_hold", { subscription_id: id });
    expect(await usageOf(token)).toMatchObject({ plan: "trial", bought: { product: "dothis_pro_monthly", goes_on: "unpaid" } });
    const paymentId = shop.renew(id, T0 + 60 * DAY);
    await message("payment.succeeded", { payment_id: paymentId });
    expect(await usageOf(token)).toMatchObject({ plan: "pro", bought: { goes_on: "renews", at: iso(T0 + 60 * DAY) } });
  });

  it("a renewal whose message got lost is asked for, at most every 15 minutes", async () => {
    const { token, id } = await onPro();
    vi.setSystemTime(T0 + 34 * DAY);
    shop.refuses = 500;
    const before = shop.asked.length;
    expect((await usageOf(token)).plan).toBe("pro");
    const once = shop.asked.length;
    expect(once).toBeGreaterThan(before);
    expect((await usageOf(token)).plan).toBe("pro");
    expect(shop.asked.length).toBe(once);
    shop.refuses = 0;
    shop.renew(id, T0 + 60 * DAY);
    vi.setSystemTime(T0 + 34 * DAY + 16 * 60_000);
    expect(await usageOf(token)).toMatchObject({ plan: "pro", bought: { goes_on: "renews", at: iso(T0 + 60 * DAY) } });
  });

  it("one the shop no longer knows is over", async () => {
    const { token, id } = await onPro();
    vi.setSystemTime(T0 + 34 * DAY);
    delete shop.subscriptions[id];
    expect((await usageOf(token)).plan).toBe("trial");
  });

  it("money that went back ends it, also while the subscription itself goes on", async () => {
    const { token, id, paymentId } = await onPro();
    shop.payments[paymentId].refund_status = "partial";
    await message("refund.succeeded", { payment_id: paymentId });
    expect((await usageOf(token)).plan).toBe("pro");
    shop.payments[paymentId].refund_status = "full";
    await message("refund.succeeded", { payment_id: paymentId });
    await message("subscription.updated", { subscription_id: id });
    expect((await usageOf(token)).plan).toBe("trial");
    expect((await post(token, "/v1/restore", { code: id })).status).toBe(402);
    // Nobody is charged again for what they gave back.
    expect(shop.subscriptions[id].cancel_at_next_billing_date).toBe(true);
    expect(shop.asked.filter((a) => a.startsWith("PATCH"))).toHaveLength(1);
    vi.setSystemTime(T0 + HOUR);
    await message("payment.succeeded", { payment_id: shop.renew(id, T0 + 60 * DAY) });
    expect((await usageOf(token)).plan).toBe("pro");
  });

  it("only the newest payment counts: an old receipt brings nothing back, and an old refund takes nothing away", async () => {
    const { token, id, paymentId: first } = await onPro();
    vi.setSystemTime(T0 + 30 * DAY);
    const second = shop.renew(id, T0 + 60 * DAY);
    await message("payment.succeeded", { payment_id: second });
    shop.payments[first].refund_status = "full";
    await message("refund.succeeded", { payment_id: first });
    expect(await usageOf(token)).toMatchObject({ plan: "pro", bought: { goes_on: "renews" } });
    expect(shop.asked.filter((a) => a.startsWith("PATCH"))).toEqual([]);

    shop.payments[first].refund_status = null;
    shop.payments[second].refund_status = "full";
    await message("refund.succeeded", { payment_id: second });
    expect((await usageOf(token)).plan).toBe("trial");
    for (const code of [first, second, id]) expect((await post(await newInstall(), "/v1/restore", { code })).status).toBe(402);
  });

  it("money given back and an end that arrive together leave nothing on, in whatever order", async () => {
    for (const order of [[0, 1], [1, 0]]) {
      const { token, subscription, id, paymentId } = await onPro();
      shop.payments[paymentId].refund_status = "full";
      subscription.status = "cancelled";
      const both = [() => message("refund.succeeded", { payment_id: paymentId }), () => message("subscription.cancelled", { subscription_id: id })];
      await Promise.all(order.map((i) => both[i]()));
      expect((await usageOf(token)).plan).toBe("trial");
    }
  });

  it("a dispute holds the plan back until it is won", async () => {
    const { token, paymentId } = await onPro();
    shop.payments[paymentId].disputes = [{ dispute_id: "dp_1", dispute_status: "dispute_opened" }];
    await message("dispute.opened", { payment_id: paymentId });
    expect((await usageOf(token)).plan).toBe("trial");
    shop.payments[paymentId].disputes[0].dispute_status = "dispute_won";
    await message("dispute.won", { payment_id: paymentId });
    expect((await usageOf(token)).plan).toBe("pro");
  });

  it("opens the shop's own page to change or cancel it, signed in only for the one who bought it", async () => {
    const { token, subscription, id } = await onPro();
    expect(await (await post(token, "/v1/manage")).json()).toEqual({ url: `https://portal.example/${subscription.customer.customer_id}` });
    const other = await newInstall();
    expect((await post(other, "/v1/manage")).status).toBe(404);
    // Whoever got the code from the buyer has the plan, but not their name, address and receipts.
    expect((await post(other, "/v1/restore", { code: id })).status).toBe(200);
    expect((await post(other, "/v1/manage")).status).toBe(503);
    vars = { DODO_PORTAL: "https://portal.example/login" };
    expect(await (await post(other, "/v1/manage")).json()).toEqual({ url: "https://portal.example/login" });
  });
});

describe("on another phone", () => {
  it("the code brings the plan over, with its month's count, and the old phone keeps nothing", async () => {
    const old = await newInstall();
    const { paymentId, subscriptionId } = await buy(old, "dothis_pro_yearly", T0 + 365 * DAY);
    await message("payment.succeeded", { payment_id: paymentId });
    const fresh = await newInstall();
    // The payment's ID, as on the receipt.
    expect(await (await post(fresh, "/v1/restore", { code: ` ${paymentId} ` })).json()).toMatchObject({ plan: "pro", bought: { code: subscriptionId } });
    expect((await usageOf(old)).plan).toBe("trial");
    // It stays there, whatever the shop says next.
    await message("subscription.updated", { subscription_id: subscriptionId });
    expect((await usageOf(fresh)).plan).toBe("pro");
    expect((await usageOf(old)).plan).toBe("trial");
  });

  it("a wrong code changes nothing, and can't be guessed", async () => {
    const token = await newInstall();
    for (const code of ["", "hello", "pay_nobodyhasthis", "../customers/cus_1", 7]) expect((await post(token, "/v1/restore", { code })).status).toBe(404);
    for (let i = 0; i < 5; i++) await post(token, "/v1/restore", { code: "pay_nobodyhasthis" });
    expect((await post(token, "/v1/restore", { code: "pay_nobodyhasthis" })).status).toBe(429);
  });

  it("a shop that doesn't take our key, or has had enough of us, is not the buyer's mistake", async () => {
    const token = await newInstall();
    const { paymentId } = await buy(token, "dothis_own_it");
    for (const status of [401, 403, 429, 500]) {
      shop.refuses = status;
      expect((await post(token, "/v1/restore", { code: paymentId })).status).toBe(503);
      expect((await message("payment.succeeded", { payment_id: paymentId })).status).toBe(503);
    }
    for (const status of [400, 404, 422]) {
      shop.refuses = status;
      expect((await post(token, "/v1/restore", { code: paymentId })).status).toBe(404);
    }
  });

  it("the app's word is never enough for something bought on the web", async () => {
    const token = await newInstall();
    const res = await post(token, "/v1/purchase", { purchaseToken: "dodo:pay_payment1", productId: "dothis_own_it" });
    expect(res.status).toBe(400);
  });
});

describe("messages", () => {
  it("count only with the shop's signature, made in the last minutes", async () => {
    const token = await newInstall();
    const { paymentId } = await buy(token, "dothis_own_it");
    const data = { payment_id: paymentId };
    expect((await message("payment.succeeded", data, { secret: btoa("someone else") })).status).toBe(401);
    expect((await message("payment.succeeded", data, { sentAt: T0 - 6 * 60_000 })).status).toBe(401);
    expect((await fetchWorker("/v1/webhooks/dodo", { method: "POST", body: "{}" })).status).toBe(401);
    expect((await usageOf(token)).plan).toBe("trial");
    vars = { DODO_WEBHOOK_SECRET: undefined };
    expect((await message("payment.succeeded", data)).status).toBe(404);
  });

  it("come again when the shop can't say more yet, and are done with when they are not for us", async () => {
    const token = await newInstall();
    const { paymentId } = await buy(token, "dothis_own_it");
    shop.refuses = 500;
    expect((await message("payment.succeeded", { payment_id: paymentId })).status).toBe(503);
    expect((await usageOf(token)).plan).toBe("trial");
    shop.refuses = 0;
    expect((await message("payment.succeeded", { payment_id: paymentId })).status).toBe(200);
    expect((await usageOf(token)).plan).toBe("plus");

    const asked = shop.asked.length;
    for (const type of ["payment.failed", "license_key.created", "customer.updated"]) expect((await message(type, { payment_id: "pay_other123" })).status).toBe(200);
    expect(shop.asked.length).toBe(asked);
    // A payment its own API doesn't have yet.
    expect((await message("payment.succeeded", { payment_id: "pay_example1" })).status).toBe(503);
  });

  it("about a subscription that was never paid leave nothing behind", async () => {
    const token = await newInstall();
    const { subscriptionId } = await buy(token, "dothis_plus_monthly");
    Object.assign(shop.subscriptions[subscriptionId!], { status: "failed" });
    expect((await message("subscription.failed", { subscription_id: subscriptionId })).status).toBe(200);
    expect(db.rows("SELECT * FROM purchases")).toEqual([]);
  });
});

describe("the page after paying", () => {
  const page = async (query: string) => (await fetchWorker(`/paid${query}`)).text();

  it("leads back to the app, and repeats nothing from its address", async () => {
    expect(await page("?status=succeeded&payment_id=pay_1")).toContain("Thank you!");
    expect(await page("?status=processing")).toContain("Almost done");
    expect(await page("?status=failed")).toContain("Nothing was charged");
    const odd = await page("?status=%3Cscript%3E&payment_id=%3Cscript%3E");
    expect(odd).toContain('href="dothis://paid"');
    expect(odd).not.toContain("<script>");
  });
});

describe("a pack of tasks", () => {
  const PACK = "dothis_pack_60";

  /** One model call of a task; our AI's answer stands in for Google's. */
  const call = (token: string, taskId: string) =>
    fetchWorker("/v1/openai/chat/completions", {
      method: "POST",
      headers: { authorization: `Bearer ${token}`, "x-shop": "web", "x-task-id": taskId },
      body: JSON.stringify({ model: "m", messages: [] }),
    });

  beforeEach(() => {
    vi.stubGlobal("fetch", (url: string, init?: RequestInit) =>
      String(url).startsWith("https://generativelanguage.") ? Promise.resolve(Response.json({ choices: [], usage: {} })) : shop.fetch(url, init),
    );
  });

  /** Uses up the free tasks. */
  async function usedUp(): Promise<string> {
    const token = await newInstall();
    for (const task of ["a", "b", "c"]) expect((await call(token, task)).status).toBe(200);
    expect((await call(token, "d")).status).toBe(402);
    return token;
  }

  it("goes on where the free tasks ended, and is no plan", async () => {
    const token = await usedUp();
    const { paymentId } = await buy(token, PACK);
    expect(shop.opened[0].product_cart).toEqual([{ product_id: "pdt_pack", quantity: 1 }]);
    await message("payment.succeeded", { payment_id: paymentId });
    const now = await usageOf(token);
    expect(now).toMatchObject({ plan: "trial", used: 3, limit: 63, pack_tasks: 60 });
    expect(now.bought).toBeUndefined();

    expect((await call(token, "d")).status).toBe(200);
    // A task counts once, however many calls it makes.
    expect((await call(token, "d")).status).toBe(200);
    expect(await usageOf(token)).toMatchObject({ plan: "trial", used: 4, limit: 63 });
  });

  it("asking about the checkout turns it on when the message got lost", async () => {
    const token = await usedUp();
    const { checkout } = await buy(token, PACK);
    expect(await (await post(token, "/v1/checkout/check", { id: checkout })).json()).toMatchObject({ done: true, plan: "trial", limit: 63 });
  });

  it("ends with its last task, and a second one goes on from there", async () => {
    const token = await usedUp();
    await message("payment.succeeded", { payment_id: (await buy(token, PACK)).paymentId });
    for (let i = 0; i < 60; i++) expect((await call(token, `p${i}`)).status).toBe(200);
    const over = await call(token, "one-more");
    expect(over.status).toBe(402);
    expect(await over.json()).toMatchObject({ error: "limit", plan: "trial", used: 63, limit: 63 });
    // A task that was started is never cut in half.
    expect((await call(token, "p59")).status).toBe(200);

    await message("payment.succeeded", { payment_id: (await buy(token, PACK)).paymentId });
    expect(await usageOf(token)).toMatchObject({ used: 63, limit: 123, pack_tasks: 120 });
    expect((await call(token, "one-more")).status).toBe(200);
  }, 60_000);

  it("comes on top of a plan, and ends none", async () => {
    const token = await newInstall();
    const pro = await buy(token, "dothis_pro_monthly", T0 + 30 * DAY);
    await message("payment.succeeded", { payment_id: pro.paymentId, subscription_id: pro.subscriptionId });
    const { paymentId } = await buy(token, PACK);
    expect(shop.opened[1].metadata.replaces).toBeUndefined();
    await message("payment.succeeded", { payment_id: paymentId });
    expect(shop.asked.filter((a) => a.startsWith("PATCH"))).toEqual([]);
    expect(await usageOf(token)).toMatchObject({ plan: "pro", limit: 360, pack_tasks: 60, bought: { product: "dothis_pro_monthly", goes_on: "renews" } });
  });

  it("works for someone on Plus, whose plan has no tasks on our AI", async () => {
    const token = await newInstall();
    await message("payment.succeeded", { payment_id: (await buy(token, "dothis_own_it")).paymentId });
    expect((await call(token, "a")).status).toBe(402);
    await message("payment.succeeded", { payment_id: (await buy(token, PACK)).paymentId });
    expect(await usageOf(token)).toMatchObject({ plan: "plus", used: 0, limit: 60 });
    expect((await call(token, "a")).status).toBe(200);
    expect(await usageOf(token)).toMatchObject({ plan: "plus", used: 1, limit: 60 });
  });

  it("moves to another phone with what is left of it, not with a new sixty", async () => {
    const old = await usedUp();
    const { paymentId } = await buy(old, PACK);
    await message("payment.succeeded", { payment_id: paymentId });
    for (const task of ["d", "e"]) await call(old, task);
    const fresh = await newInstall();
    expect(await (await post(fresh, "/v1/restore", { code: paymentId })).json()).toMatchObject({ plan: "trial", used: 2, limit: 63 });
    expect(await usageOf(old)).toMatchObject({ used: 3, limit: 3 });
    expect((await call(old, "f")).status).toBe(402);
  });

  it("is gone when its money went back", async () => {
    const token = await usedUp();
    const { paymentId } = await buy(token, PACK);
    await message("payment.succeeded", { payment_id: paymentId });
    shop.payments[paymentId].refund_status = "full";
    await message("refund.succeeded", { payment_id: paymentId });
    const now = await usageOf(token);
    expect(now).toMatchObject({ plan: "trial", used: 3, limit: 3 });
    expect(now.pack_tasks).toBeUndefined();
    expect((await call(token, "d")).status).toBe(402);
  });

  it("is never taken from the app's word, and Google Play has none", async () => {
    const token = await newInstall();
    expect((await post(token, "/v1/purchase", { purchaseToken: "anything", productId: PACK })).status).toBe(400);
    expect((await usageOf(token)).limit).toBe(3);
  });
});
