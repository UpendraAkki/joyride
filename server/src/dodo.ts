// Plans bought on the web, for copies of the app that didn't come from Google Play. Dodo Payments is the seller: it
// takes the payment, handles the tax and sends the receipt. Docs: https://docs.dodopayments.com. What people pay with
// never reaches us, and neither do we keep their email.
//
// Its signed messages only say that something happened. What is true now is always read from its API, so a message that
// comes twice, late or in the wrong order can't do harm, and one that never comes is made up for by asking.
import { list, type Env } from "./env";
import { productKind, productPlan } from "./plans";
import type { SubscriptionStatus } from "./play";

/** A web purchase is kept as "dodo:<subscription ID, or payment ID when paid once>", where one from Play has Play's token. */
const PREFIX = "dodo:";
/** A renewal can be charged days late (banks in India ask the buyer first): a running plan holds this long past its date. */
export const WEB_GRACE_MS = 3 * 86_400_000;
/** Paid once, for good. Only money that went back ends it. */
export const FOR_GOOD = Date.UTC(2126, 0, 1);
/** The money went back (refund or dispute). Only a payment that holds brings the plan back, not a subscription that goes on. */
export const MONEY_BACK = "MONEY_BACK";

export const isWeb = (purchaseToken: string) => purchaseToken.startsWith(PREFIX);

/** The code that brings a plan to another phone: the ID on the buyer's receipt. */
export const webCode = (purchaseToken: string) => purchaseToken.slice(PREFIX.length);
export const webToken = (code: string) => PREFIX + code;

export interface WebShop {
  api: string;
  key: string;
  secret: string;
  /** Our product IDs to theirs. */
  products: Map<string, string>;
}

/** The web checkout, or null while any part of it is not set up. */
export function webShop(env: Env): WebShop | null {
  const products = new Map<string, string>();
  for (const pair of list(env.DODO_PRODUCTS)) {
    const [ours, theirs] = pair.split("=").map((s) => s.trim());
    if (theirs && productPlan(ours)) products.set(ours, theirs);
  }
  if (!env.DODO_API_KEY || !env.DODO_WEBHOOK_SECRET || products.size === 0) return null;
  return { api: env.DODO_API || "https://live.dodopayments.com", key: env.DODO_API_KEY, secret: env.DODO_WEBHOOK_SECRET, products };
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

async function call(shop: WebShop, method: string, path: string, body?: unknown): Promise<any> {
  const res = await fetch(shop.api + path, {
    method,
    headers: { authorization: `Bearer ${shop.key}`, "content-type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  // Only the kind of thing asked for: IDs stay out of the logs.
  if (!res.ok) throw new ShopError(`${method} ${path.split("/")[1]} answered ${res.status}`, res.status);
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
    // One page with as little to fill in as possible: every field loses buyers.
    customization: { checkout_variant: "express", show_order_details: false, theme: "system" },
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
  /** The install it was bought on. */
  installId: string;
  status: SubscriptionStatus;
  /** Looked up by a payment of its own, whose money we have. */
  paid: boolean;
  /** The subscriptions this one takes the place of. */
  replaces: string[];
}

/** Asks the shop about a purchase. Null when it isn't one of ours, or nothing was paid. */
export async function lookUp(shop: WebShop, ids: WebIds, now: number): Promise<WebPurchase | null> {
  const payment = ids.paymentId ? await call(shop, "GET", `/payments/${encodeURIComponent(ids.paymentId)}`) : null;
  if (payment && payment.status !== "succeeded" && !ids.subscriptionId) return null;
  const subscriptionId = payment?.subscription_id ?? ids.subscriptionId;
  const back = payment?.status === "succeeded" && moneyBack(payment);
  const paid = payment?.status === "succeeded" && !back;
  if (subscriptionId) {
    const s = await call(shop, "GET", `/subscriptions/${encodeURIComponent(subscriptionId)}`);
    const productId = ours(shop, s?.product_id);
    if (!productId) return null;
    const status = back ? { active: false, expiresAt: 0, state: MONEY_BACK, needsAck: false } : subscriptionStatus(s, now);
    return { token: webToken(subscriptionId), productId, status, paid, ...from(s) };
  }
  const productId = ours(shop, payment?.product_cart?.[0]?.product_id);
  if (!payment || !productId || productKind(productId) !== "inapp") return null;
  const status = back
    ? { active: false, expiresAt: 0, state: MONEY_BACK, needsAck: false }
    : { active: true, expiresAt: FOR_GOOD, state: "SUBSCRIPTION_STATE_ACTIVE", needsAck: false };
  return { token: webToken(payment.payment_id), productId, status, paid, ...from(payment) };
}

/** Refunded in full, or a dispute that is open or lost. */
function moneyBack(payment: any): boolean {
  const disputes: any[] = Array.isArray(payment.disputes) ? payment.disputes : [];
  return payment.refund_status === "full" || disputes.some((d) => !/(won|cancelled)$/.test(String(d?.dispute_status)));
}

/** Pure: how a subscription's plan runs, from its own status and dates. */
export function subscriptionStatus(s: any, now: number): SubscriptionStatus {
  const next = Date.parse(s?.next_billing_date ?? "") || 0;
  const until = (expiresAt: number, state: string): SubscriptionStatus => ({ active: expiresAt > now, expiresAt, state: expiresAt > now ? state : "SUBSCRIPTION_STATE_EXPIRED", needsAck: false });
  switch (s?.status) {
    case "active":
      return s.cancel_at_next_billing_date
        ? until(next, "SUBSCRIPTION_STATE_CANCELED")
        : { active: next + WEB_GRACE_MS > now, expiresAt: next + WEB_GRACE_MS, state: "SUBSCRIPTION_STATE_ACTIVE", needsAck: false };
    // A renewal that failed and is tried again: the next date may already be the one after it.
    case "past_due":
      return until(now + WEB_GRACE_MS, "SUBSCRIPTION_STATE_IN_GRACE_PERIOD");
    // What is paid for stays: a cancelled plan runs to the end of its period.
    case "cancelled":
      return until(next, "SUBSCRIPTION_STATE_CANCELED");
    case "on_hold":
    case "paused":
      return { active: false, expiresAt: 0, state: "SUBSCRIPTION_STATE_ON_HOLD", needsAck: false };
    case "failed":
    case "expired":
      return { active: false, expiresAt: 0, state: "SUBSCRIPTION_STATE_EXPIRED", needsAck: false };
    default:
      return { active: false, expiresAt: 0, state: "SUBSCRIPTION_STATE_PENDING", needsAck: false };
  }
}

/** Lets a subscription end with the period that is paid: a better plan took its place. */
export async function stopRenewing(shop: WebShop, subscriptionId: string): Promise<void> {
  await call(shop, "PATCH", `/subscriptions/${encodeURIComponent(subscriptionId)}`, { cancel_at_next_billing_date: true });
}

/** The shop's own page, already signed in, where the buyer sees receipts, changes the card or cancels. */
export async function portalUrl(shop: WebShop, purchaseToken: string): Promise<string> {
  const ids = idsOf(webCode(purchaseToken));
  const bought = await call(shop, "GET", ids?.subscriptionId ? `/subscriptions/${ids.subscriptionId}` : `/payments/${ids?.paymentId}`);
  const customer = bought?.customer?.customer_id;
  if (typeof customer !== "string") throw new ShopError("no customer");
  const portal = await call(shop, "POST", `/customers/${encodeURIComponent(customer)}/customer-portal/session`);
  if (!String(portal?.link).startsWith("https://")) throw new ShopError("no portal");
  return portal.link;
}

function ours(shop: WebShop, theirs: unknown): string | undefined {
  for (const [id, product] of shop.products) if (product === theirs) return id;
  return undefined;
}

function from(bought: any): { installId: string; replaces: string[] } {
  const { install_id: installId, replaces } = bought?.metadata ?? {};
  return { installId: typeof installId === "string" ? installId : "", replaces: list(typeof replaces === "string" ? replaces : "") };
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
