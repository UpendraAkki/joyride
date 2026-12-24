// Google Play purchase checks: service-account JWT (RS256 via WebCrypto) -> OAuth access token ->
// androidpublisher v3 purchases.subscriptionsv2.get (subscriptions) and purchases.products.get (one-time Own it).
import { b64url } from "./token";

interface ServiceAccount {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

const SCOPE = "https://www.googleapis.com/auth/androidpublisher";
const API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications";
const enc = new TextEncoder();

// Access tokens live an hour; reuse one per isolate until shortly before it expires.
let cached: { token: string; until: number; email: string } | null = null;

export class PlayError extends Error {
  constructor(
    readonly status: number,
    message: string,
  ) {
    super(message);
  }
}

function pemToPkcs8(pem: string): ArrayBuffer {
  const b64 = pem.replace(/-----[^-]+-----/g, "").replace(/\\n/g, "").replace(/\s+/g, "");
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out.buffer;
}

export async function signServiceAccountJwt(sa: ServiceAccount, nowSec: number): Promise<string> {
  const header = b64url(enc.encode(JSON.stringify({ alg: "RS256", typ: "JWT" })));
  const claims = b64url(
    enc.encode(
      JSON.stringify({
        iss: sa.client_email,
        scope: SCOPE,
        aud: sa.token_uri ?? "https://oauth2.googleapis.com/token",
        iat: nowSec,
        exp: nowSec + 3600,
      }),
    ),
  );
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToPkcs8(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, enc.encode(`${header}.${claims}`));
  return `${header}.${claims}.${b64url(sig)}`;
}

async function accessToken(saJson: string): Promise<string> {
  let sa: ServiceAccount;
  try {
    sa = JSON.parse(saJson);
  } catch {
    throw new PlayError(503, "PLAY_SERVICE_ACCOUNT is not valid JSON");
  }
  const now = Date.now();
  if (cached && cached.email === sa.client_email && cached.until > now) return cached.token;
  const assertion = await signServiceAccountJwt(sa, Math.floor(now / 1000));
  const res = await fetch(sa.token_uri ?? "https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }),
  });
  if (!res.ok) throw new PlayError(503, `Google token exchange failed (${res.status})`);
  const body = (await res.json()) as { access_token: string; expires_in: number };
  cached = { token: body.access_token, until: now + (body.expires_in - 120) * 1000, email: sa.client_email };
  return body.access_token;
}

export interface SubscriptionStatus {
  active: boolean;
  expiresAt: number; // unix ms, 0 if unknown
  state: string;
  needsAck: boolean;
  /** The purchase this one took the place of (a change of plan in Google Play): it is over. */
  replaced?: string;
}

const ACTIVE_STATES = new Set(["SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD"]);

/** Pure: reads a subscriptionsv2 response for one product. Cancelled subscriptions stay active until expiry. */
export function subscriptionStatus(resp: any, productId: string, now: number): SubscriptionStatus {
  const state: string = resp?.subscriptionState ?? "UNKNOWN";
  const items: any[] = Array.isArray(resp?.lineItems) ? resp.lineItems : [];
  const expiresAt = items
    .filter((i) => i?.productId === productId)
    .map((i) => Date.parse(i.expiryTime ?? ""))
    .filter((t) => Number.isFinite(t))
    .reduce((a, b) => Math.max(a, b), 0);
  const inTime = expiresAt > now;
  const active = inTime && (ACTIVE_STATES.has(state) || state === "SUBSCRIPTION_STATE_CANCELED");
  const replaced = typeof resp?.linkedPurchaseToken === "string" && resp.linkedPurchaseToken ? { replaced: resp.linkedPurchaseToken } : {};
  return { active, expiresAt, state, needsAck: resp?.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING", ...replaced };
}

export async function verifySubscription(
  saJson: string | undefined,
  packageName: string,
  productId: string,
  purchaseToken: string,
): Promise<SubscriptionStatus> {
  if (!saJson) throw new PlayError(503, "Purchase verification is not configured");
  const token = await accessToken(saJson);
  const url = `${API}/${encodeURIComponent(packageName)}/purchases/subscriptionsv2/tokens/${encodeURIComponent(purchaseToken)}`;
  const res = await fetch(url, { headers: { authorization: `Bearer ${token}` } });
  if (res.status === 400 || res.status === 404 || res.status === 410) {
    throw new PlayError(402, "Google Play does not know this purchase");
  }
  if (!res.ok) throw new PlayError(503, `Google Play check failed (${res.status})`);
  const status = subscriptionStatus(await res.json(), productId, Date.now());
  // Unacknowledged subscriptions are refunded by Play after 3 days. The app should acknowledge too;
  // doing it here as well makes that safe if the app is killed first.
  if (status.active && status.needsAck) {
    const ack = `${API}/${encodeURIComponent(packageName)}/purchases/subscriptions/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(purchaseToken)}:acknowledge`;
    await fetch(ack, { method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" }, body: "{}" }).catch(() => undefined);
  }
  return status;
}

export interface ProductStatus {
  /** Bought and not refunded or cancelled. */
  active: boolean;
  /** PURCHASED, CANCELED (refunded or voided), PENDING, or UNKNOWN. */
  state: string;
  needsAck: boolean;
}

const PRODUCT_STATES = ["PURCHASED", "CANCELED", "PENDING"];

/** Pure: reads a purchases.products.get response (purchaseState 0 bought, 1 cancelled, 2 pending). */
export function productStatus(resp: any): ProductStatus {
  const n = typeof resp?.purchaseState === "number" ? resp.purchaseState : -1;
  const state = PRODUCT_STATES[n] ?? "UNKNOWN";
  return { active: n === 0, state, needsAck: n === 0 && resp?.acknowledgementState === 0 };
}

/** Checks a one-time product (Own it) with Play, and acknowledges it (Play refunds one not acknowledged in 3 days). */
export async function verifyProduct(
  saJson: string | undefined,
  packageName: string,
  productId: string,
  purchaseToken: string,
): Promise<ProductStatus> {
  if (!saJson) throw new PlayError(503, "Purchase verification is not configured");
  const token = await accessToken(saJson);
  const base = `${API}/${encodeURIComponent(packageName)}/purchases/products/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(purchaseToken)}`;
  const res = await fetch(base, { headers: { authorization: `Bearer ${token}` } });
  if (res.status === 400 || res.status === 404 || res.status === 410) {
    throw new PlayError(402, "Google Play does not know this purchase");
  }
  if (!res.ok) throw new PlayError(503, `Google Play check failed (${res.status})`);
  const status = productStatus(await res.json());
  if (status.needsAck) {
    await fetch(`${base}:acknowledge`, { method: "POST", headers: { authorization: `Bearer ${token}`, "content-type": "application/json" }, body: "{}" }).catch(() => undefined);
  }
  return status;
}
