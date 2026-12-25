// Sets up the web shop at Dodo Payments: the products, their prices in rupees, and the webhook. Safe to run again: what is
// there already is kept, and only missing things and changed prices are written.
//
//   node scripts/shop.mjs test https://dothis-api-test.<subdomain>.workers.dev
//   node scripts/shop.mjs live https://api.thee.bot
//
// The key comes from env.local in the project's folder (DODO_PAYMENTS_API_KEY_TEST or DODO_PAYMENTS_API_KEY_LIVE). The
// product IDs are printed; the webhook's secret goes into ../.env.shop-<mode>, which git ignores, and is never printed.
import { readFileSync, writeFileSync } from "node:fs";

const [mode, server] = process.argv.slice(2);
if (!["test", "live"].includes(mode)) throw new Error("say test or live");
const root = new URL("../../", import.meta.url);
const env = Object.fromEntries(
  readFileSync(new URL("env.local", root), "utf8").split(/\r?\n/).map((l) => /^\s*([A-Z0-9_]+)\s*=\s*"?([^"]*?)"?\s*$/.exec(l)).filter(Boolean).map((m) => [m[1], m[2]]),
);
const name = `DODO_PAYMENTS_API_KEY_${mode.toUpperCase()}`;
const key = env[name];
if (!key) throw new Error(`env.local has no ${name}`);

const month = ["Month", 1];
const year = ["Year", 1];
const PRICES = JSON.parse(readFileSync(new URL("../prices.json", import.meta.url), "utf8"));
const PRODUCTS = [
  { id: "dothis_pack_60", name: "DoThis bot: 60 tasks", text: "60 tasks on our AI. Paid once, no end date, no subscription." },
  { id: "dothis_own_it", name: "DoThis bot Plus, for good", text: "Unlimited shortcuts and phone routines, with your own AI key. Paid once." },
  { id: "dothis_plus_monthly", name: "DoThis bot Plus, monthly", every: month, text: "Unlimited shortcuts and phone routines, with your own AI key." },
  { id: "dothis_plus_yearly", name: "DoThis bot Plus, yearly", every: year, text: "Unlimited shortcuts and phone routines, with your own AI key." },
  { id: "dothis_pro_monthly", name: "DoThis bot Pro, monthly", every: month, text: "300 tasks a month on our AI, with nothing to set up, and everything in Plus." },
  { id: "dothis_pro_yearly", name: "DoThis bot Pro, yearly", every: year, text: "300 tasks a month on our AI, with nothing to set up, and everything in Plus." },
].map((p) => ({ ...p, ...PRICES[p.id] }));
const EVENTS = [
  "payment.succeeded", "refund.succeeded",
  "subscription.active", "subscription.renewed", "subscription.on_hold", "subscription.cancelled", "subscription.failed", "subscription.expired", "subscription.plan_changed", "subscription.updated",
  "dispute.opened", "dispute.expired", "dispute.accepted", "dispute.cancelled", "dispute.challenged", "dispute.won", "dispute.lost",
];

async function call(method, path, body) {
  const res = await fetch(`https://${mode}.dodopayments.com${path}`, {
    method,
    headers: { authorization: `Bearer ${key}`, "content-type": "application/json" },
    body: body && JSON.stringify(body),
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${method} ${path}: ${res.status} ${text.slice(0, 400)}`);
  return text ? JSON.parse(text) : null;
}

const price = (p) => ({
  currency: "USD", price: p.usd, discount: 0, purchasing_power_parity: false, tax_inclusive: true,
  ...(p.every
    ? { type: "recurring_price", payment_frequency_interval: p.every[0], payment_frequency_count: p.every[1], subscription_period_interval: "Year", subscription_period_count: 20 }
    : { type: "one_time_price" }),
});

const there = (await call("GET", "/products?page_size=100")).items ?? [];
const ids = [];
for (const p of PRODUCTS) {
  let id = there.find((x) => x.metadata?.dothis === p.id)?.product_id;
  if (!id) {
    id = (await call("POST", "/products", { name: p.name, description: p.text, tax_category: "saas", pricing_mode: "by_country", metadata: { dothis: p.id }, price: price(p) })).product_id;
    console.log("made", p.id);
  }
  const full = await call("GET", `/products/${id}`);
  if (full.price.price !== p.usd || full.price.currency !== "USD") console.log(`! ${p.id} costs ${full.price.price} ${full.price.currency} there, ${p.usd} USD here`);
  const rules = await call("GET", `/products/${id}/localized-prices`);
  const india = (rules.items ?? rules).find((r) => r.country_code === "IN");
  if (!india) await call("POST", `/products/${id}/localized-prices`, { currency: "INR", amount: p.inr, country_code: "IN" });
  else if (india.amount !== p.inr) await call("PATCH", `/products/${id}/localized-prices/${india.id}`, { amount: p.inr });
  ids.push(`${p.id}=${id}`);
}
console.log(`DODO_PRODUCTS = "${ids.join(",")}"`);
console.log(`WEB_PRICES = '${JSON.stringify({ IN: { currency: "INR", ...Object.fromEntries(PRODUCTS.map((p) => [p.id, p.inr / 100])) } })}'`);

if (server) {
  const url = `${server.replace(/\/$/, "")}/v1/webhooks/dodo`;
  const hooks = (await call("GET", "/webhooks")).data ?? [];
  const hook = hooks.find((h) => h.url === url) ?? (await call("POST", "/webhooks", { url, description: "DoThis bot server", filter_types: EVENTS }));
  const { secret } = await call("GET", `/webhooks/${hook.id}/secret`);
  writeFileSync(new URL(`.env.shop-${mode}`, root), JSON.stringify({ DODO_API_KEY: key, DODO_WEBHOOK_SECRET: secret }));
  console.log(`webhook ${url} is there; its secret is in .env.shop-${mode}`);
}
