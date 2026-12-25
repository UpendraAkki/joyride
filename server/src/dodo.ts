// Plans bought on the web, for copies of the app that didn't come from Google Play. Dodo Payments is the seller: it
// takes the payment, handles the tax and sends the receipt. Docs: https://docs.dodopayments.com. What people pay with
// never reaches us, and neither do we keep their email.
//
// Its signed messages only say that something happened. What is true now is always read from its API, so a message that
// comes twice, late or in the wrong order can't do harm, and one that never comes is made up for by asking. A
// subscription is judged by its own state and by the newest payment that went through for it.
import { list, type Env } from "./env";
import { productKind, productPlan } from "./plans";
import type { SubscriptionStatus } from "./play";

/** A web purchase is kept as "dodo:<subscription ID, or payment ID when paid once>", where one from Play has Play's token. */
const PREFIX = "dodo:";
/** A renewal can be charged days late (banks in India ask the buyer first): a running plan holds this long past its date. */
export const WEB_GRACE_MS = 3 * 86_400_000;
const DAY_MS = 86_400_000;
/** Paid once, for good. Only money that went back ends it. */
export const FOR_GOOD = Date.UTC(2126, 0, 1);
/** The money went back (refund or dispute). Only a new payment brings the plan back, not a subscription that goes on. */
export const MONEY_BACK = "MONEY_BACK";

export const isWeb = (purchaseToken: string) => purchaseToken.startsWith(PREFIX);

/** The code that brings a plan to another phone: the ID on the buyer's receipt. */
export const webCode = (purchaseToken: string) => purchaseToken.slice(PREFIX.length);
export const webToken = (code: string) => PREFIX + code;

export interface WebShop {
  api: string;
  key: string;
  secret: string;
  /** Our product IDs to theirs, for what is sold now. */
  products: Map<string, string>;
  /** Their product IDs to ours, also for what was sold before. */
  known: Map<string, string>;
}

/** The web checkout, or null while any part of it is not set up. */
export function webShop(env: Env): WebShop | null {
  const products = new Map<string, string>();
  const known = new Map<string, string>();
  for (const pair of list(env.DODO_PRODUCTS)) {
    const [ours, theirs] = pair.split("=").map((s) => s.trim());
    if (!theirs || !productPlan(ours)) continue;
    products.set(ours, theirs);
    known.set(theirs, ours);
  }
  if (!env.DODO_API_KEY || !env.DODO_WEBHOOK_SECRET || products.size === 0) return null;
  return { api: env.DODO_API || "https://live.dodopayments.com", key: env.DODO_API_KEY, secret: env.DODO_WEBHOOK_SECRET, products, known };
}

/** The shop didn't answer, or not with what we asked for. [status] is what it said. */
export class ShopError extends Error {
  constructor(
    message: string,
    readonly status = 0,
  ) {
    super(message);
  }
}

/** The shop knows no such thing, or it is in no state for what was asked. That is an answer. Anything else is worth asking again. */
export function saidNo(e: unknown): null {
  if (e instanceof ShopError && [400, 404, 409, 410, 422].includes(e.status)) return null;
  throw e;
}

async function call(shop: WebShop, method: string, path: string, body?: unknown): Promise<any> {
  const res = await fetch(shop.api + path, {
    method,
    headers: { authorization: `Bearer ${shop.key}`, "content-type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  // Only the kind of thing asked for: IDs stay out of the logs.
  if (!res.ok) throw new ShopError(`${method} ${path.split(/[/?]/)[1]} answered ${res.status}`, res.status);
  return res.json();
}

/**
 * Opens a checkout for one product. The metadata comes back with the payment: [installId], so the plan finds its way to
 * the app, and [replaces], the subscriptions that this one takes the place of.
 */
export async function openCheckout(
  shop: WebShop,
  productId: string,
  installId: string,
  replaces: string[],
  returnUrl: string,
): Promise<{ id: string; url: string }> {
  const made = await call(shop, "POST", "/checkouts", {
    product_cart: [{ product_id: shop.products.get(productId), quantity: 1 }],
    metadata: { install_id: installId, ...(replaces.length > 0 ? { replaces: replaces.join(",") } : {}) },
    minimal_address: true,
    // One page with as little to fill in as possible: every field loses buyers. What is paid in the end, tax and all,
    // stays on it: buyers have to see that before they pay.
    customization: { checkout_variant: "express", theme: "system" },
    feature_flags: { redirect_immediately: true, allow_phone_number_collection: false, allow_tax_id: false, allow_discount_code: false },
    return_url: returnUrl,
  });
  if (typeof made?.session_id !== "string" || !String(made?.checkout_url).startsWith("https://")) throw new ShopError("no checkout page");
  return { id: made.session_id, url: made.checkout_url };
}

/** The payment a checkout ended in, or null while there is none. */
export async function checkoutPayment(shop: WebShop, checkoutId: string): Promise<string | null> {
  const session = await call(shop, "GET", `/checkouts/${encodeURIComponent(checkoutId)}`);
  return session?.payment_status === "succeeded" && typeof session.payment_id === "string" ? session.payment_id : null;
}

export interface WebIds {
  paymentId?: string;
  subscriptionId?: string;
}

/** Which purchase a message is about, or null when it is of no use to us. */
export function messageIds(message: any): WebIds | null {
  const type = String(message?.type ?? "");
  if (type !== "payment.succeeded" && type !== "refund.succeeded" && !/^(subscription|dispute)\./.test(type)) return null;
  const text = (v: unknown) => (typeof v === "string" && v ? v : undefined);
  const ids = { paymentId: text(message.data?.payment_id), subscriptionId: text(message.data?.subscription_id) };
  return ids.paymentId || ids.subscriptionId ? ids : null;
}

/** The IDs behind a purchase we know, or behind a code someone typed (the ID on their receipt); null for anything else. */
export function idsOf(code: string): WebIds | null {
  if (/^sub_[A-Za-z0-9_-]{6,100}$/.test(code)) return { subscriptionId: code };
  if (/^pay_[A-Za-z0-9_-]{6,100}$/.test(code)) return { paymentId: code };
  return null;
}

/** One purchase as the shop describes it now. Its status is in Play's words, so both kinds are treated alike. */
export interface WebPurchase {
  token: string;
  productId: string;
  /** The install it was bought on; empty when the shop can't tell. */
  installId: string;
  /** The shop's own ID of whoever bought it. */
  customerId: string;
  status: SubscriptionStatus;
  /** Its newest payment went through, and the money is still here. */
  paid: boolean;
  /** The buyer will be charged for it again. */
  goesOn: boolean;
  /** The subscriptions this one takes the place of. */
  replaces: string[];
  /** When the shop was asked. */
  askedAt: number;
}

const GONE: SubscriptionStatus = { active: false, expiresAt: 0, state: MONEY_BACK, needsAck: false };

/**
 * Asks the shop about a purchase. Null when it isn't one of ours, or nothing was paid. Whichever payment of a
 * subscription a message or a code names, its newest one decides: an old receipt brings no plan back whose money was
 * given back since, and money given back for an old month takes nothing from the one that runs.
 */
export async function lookUp(shop: WebShop, ids: WebIds): Promise<WebPurchase | null> {
  const askedAt = Date.now();
  const named = ids.paymentId ? await call(shop, "GET", `/payments/${encodeURIComponent(ids.paymentId)}`) : null;
  const went = named?.status === "succeeded";
  if (named && !went && !ids.subscriptionId) return null;
  const subscriptionId = named?.subscription_id ?? ids.subscriptionId;
  if (!subscriptionId) {
    const productId = shop.known.get(named?.product_cart?.[0]?.product_id);
    // Paid once: a plan for good, or a pack of tasks. Only money that went back ends either.
    if (!productId || productKind(productId) === "subs") return null;
    const paid = !moneyBack(named);
    const status = paid ? { active: true, expiresAt: FOR_GOOD, state: "SUBSCRIPTION_STATE_ACTIVE", needsAck: false } : GONE;
    return { token: webToken(named.payment_id), productId, status, paid, goesOn: false, askedAt, ...buyerOf(named) };
  }
  const id = encodeURIComponent(subscriptionId);
  const [s, payments] = await Promise.all([
    call(shop, "GET", `/subscriptions/${id}`),
    call(shop, "GET", `/payments?subscription_id=${id}&status=succeeded&sort_by=created_at&sort_order=desc&page_size=1`),
  ]);
  const productId = shop.known.get(s?.product_id);
  if (!productId) return null;
  const last = newer(payments?.items?.[0], went ? named : null);
  const back = last != null && moneyBack(last);
  return {
    token: webToken(subscriptionId),
    productId,
    status: back ? GONE : subscriptionStatus(s, last, askedAt),
    paid: last != null && !back,
    goesOn: ["active", "past_due", "on_hold", "paused"].includes(s.status) && !s.cancel_at_next_billing_date,
    askedAt,
    ...buyerOf(s, named, last),
  };
}

/** The newer one of a subscription's payments; of the same one, `named`, which was read whole. */
function newer(listed: any, named: any): any {
  if (!listed || !named) return listed ?? named ?? null;
  return Date.parse(listed.created_at) > Date.parse(named.created_at) ? listed : named;
}

/** Refunded in full, or a dispute that is open or lost. A payment from the list names only its last dispute. */
function moneyBack(payment: any): boolean {
  const disputes: any[] = Array.isArray(payment.disputes) ? payment.disputes : payment.dispute_status ? [payment] : [];
  return payment.refund_status === "full" || disputes.some((d) => !/(won|cancelled)$/.test(String(d?.dispute_status)));
}

/** Who bought it and what it replaces, from the metadata of its checkout. The shop promises that only for the payment. */
function buyerOf(...sources: any[]): { installId: string; customerId: string; replaces: string[] } {
  const find = (get: (from: any) => unknown): string => {
    for (const from of sources) {
      const found = from ? get(from) : null;
      if (typeof found === "string" && found) return found;
    }
    return "";
  };
  return { installId: find((x) => x.metadata?.install_id), customerId: find((x) => x.customer?.customer_id), replaces: list(find((x) => x.metadata?.replaces)) };
}

/** The end of the period that `payment` paid for; 0 when that can't be told. */
function paidUntil(s: any, payment: any): number {
  const end = new Date(payment?.created_at ?? Number.NaN);
  const count = Number(s?.payment_frequency_count);
  if (Number.isNaN(end.getTime()) || !(count > 0)) return 0;
  switch (s.payment_frequency_interval) {
    case "Day":
      return end.setUTCDate(end.getUTCDate() + count);
    case "Week":
      return end.setUTCDate(end.getUTCDate() + 7 * count);
    case "Month":
      return end.setUTCMonth(end.getUTCMonth() + count);
    case "Year":
      return end.setUTCFullYear(end.getUTCFullYear() + count);
    default:
      return 0;
  }
}

/**
 * Pure: how a subscription's plan runs, from its own status and dates, and from the newest payment that went through.
 * Once a renewal has failed, its next date may already be the one after it, so what is paid is reckoned from the payment.
 */
export function subscriptionStatus(s: any, payment: any, now: number): SubscriptionStatus {
  const next = Date.parse(s?.next_billing_date ?? "") || 0;
  const paid = paidUntil(s, payment);
  const off = (state: string): SubscriptionStatus => ({ active: false, expiresAt: 0, state, needsAck: false });
  const until = (expiresAt: number, state: string, after: string): SubscriptionStatus =>
    expiresAt > now ? { active: true, expiresAt, state, needsAck: false } : { active: false, expiresAt, state: after, needsAck: false };
  // What is paid for stays: a cancelled plan runs to the end of its period (a day more or less is how we and the shop count).
  const ends = () => until(paid ? Math.min(next, paid + DAY_MS) : next, "SUBSCRIPTION_STATE_CANCELED", "SUBSCRIPTION_STATE_EXPIRED");
  switch (s?.status) {
    case "active":
      return s.cancel_at_next_billing_date ? ends() : until(next + WEB_GRACE_MS, "SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_ACTIVE");
    // A renewal failed and is tried again: the plan holds for a few days, then it waits for its buyer.
    case "past_due":
      return until((paid || now) + WEB_GRACE_MS, "SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_ON_HOLD");
    case "cancelled":
      return ends();
    case "on_hold":
    case "paused":
      return off("SUBSCRIPTION_STATE_ON_HOLD");
    case "failed":
    case "expired":
      return off("SUBSCRIPTION_STATE_EXPIRED");
    default:
      return off("SUBSCRIPTION_STATE_PENDING");
  }
}

/**
 * Stops a subscription from being charged again: it ends with the period that is paid, or `atOnce`, when a renewal didn't
 * go through and the shop would go on trying.
 */
export async function stopCharging(shop: WebShop, subscriptionId: string, atOnce: boolean): Promise<void> {
  const change = atOnce ? { status: "cancelled" } : { cancel_at_next_billing_date: true };
  await call(shop, "PATCH", `/subscriptions/${encodeURIComponent(subscriptionId)}`, change);
}

/** The shop's own page, already signed in, where a buyer sees receipts, changes the card or cancels. */
export async function portalUrl(shop: WebShop, customerId: string): Promise<string> {
  const portal = await call(shop, "POST", `/customers/${encodeURIComponent(customerId)}/customer-portal/session`);
  if (!String(portal?.link).startsWith("https://")) throw new ShopError("no portal");
  return portal.link;
}

/** The Standard Webhooks signature (standardwebhooks.com), over the body as it came. Older than 5 minutes is refused. */
export async function signedByShop(raw: string, headers: Headers, secret: string, now: number): Promise<boolean> {
  const id = headers.get("webhook-id");
  const at = headers.get("webhook-timestamp");
  const signatures = headers.get("webhook-signature");
  if (!id || !at || !signatures || !(Math.abs(now / 1000 - Number(at)) <= 300)) return false;
  const bytes = (b64: string) => Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("raw", bytes(secret.replace(/^whsec_/, "")), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
  const data = new TextEncoder().encode(`${id}.${at}.${raw}`);
  for (const s of signatures.split(" ")) {
    try {
      if (s.startsWith("v1,") && (await crypto.subtle.verify("HMAC", key, bytes(s.slice(3)), data))) return true;
    } catch {
      // Not base64: not a signature.
    }
  }
  return false;
}
