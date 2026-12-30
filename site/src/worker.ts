// dothis.bot for the phone app: the page, privacy, terms and the download. Everything else on the domain belongs to the
// AI team for startups, an older product with installs that fetch /release/ and /api/ from here, and goes there untouched.
import prices from "../../server/prices.json";

export interface Env {
  ASSETS: { fetch(req: Request): Promise<Response> };
  RELEASES: string;
  CERT_SHA256?: string;
  /** The server's database; the page only adds to its waitlist. */
  DB?: D1Database;
}

/** latest.json, which the Release workflow puts beside the app. */
export interface Release {
  version: string;
  size: number;
  sha256: string;
  date: string;
}

const PAGES: Record<string, string> = { "/": "/index.html", "/privacy": "/privacy.html", "/terms": "/terms.html", "/do": "/do.html" };
/** What a shared link to the smaller pages shows; the home has its own words in its file. */
const CARDS: Record<string, [title: string, line: string]> = {
  "/privacy": ["Privacy · DoThis bot", "What the app reads, where it goes, and what stays on your phone."],
  "/terms": ["Terms · DoThis bot", "Prices, cancelling and getting your money back, in plain words."],
  "/do": ["Someone shared a task with you", "Open it in DoThis bot, and your phone does it while you watch."],
};
const APK = "DoThis-bot.apk";

export function readRelease(x: any): Release | null {
  const fits = /^\d+(\.\d+){1,3}$/.test(x?.version) && x.size > 0 && /^[0-9a-f]{64}$/.test(x.sha256) && !Number.isNaN(Date.parse(x.date));
  return fits ? { version: x.version, size: Number(x.size), sha256: x.sha256, date: x.date } : null;
}

/** The newest published version, at most a few minutes old; null while there is none, or GitHub doesn't answer. */
async function latest(env: Env): Promise<Release | null> {
  try {
    const cf = { cacheEverything: true, cacheTtlByStatus: { "200-299": 300, "300-399": 60, "400-599": 0 } };
    const res = await fetch(`${env.RELEASES}/latest/download/latest.json`, { cf } as RequestInit);
    return res.ok ? readRelease(await res.json()) : null;
  } catch {
    return null;
  }
}

/** Adds the picture and words that chats and social apps show for a link. */
export function withCard(html: string, path: string): string {
  const card = CARDS[path];
  if (!card) return html;
  const [title, line] = card;
  const image = "https://dothis.bot/phone/share.png";
  const og = { type: "website", site_name: "DoThis bot", url: `https://dothis.bot${path}`, title, description: line, image, "image:width": "1200", "image:height": "630", "image:alt": "Say it. Your phone does it." };
  const tags = Object.entries(og).map(([k, v]) => `<meta property="og:${k}" content="${v}">`).join("");
  return html.replace("</head>", `${tags}<meta name="twitter:card" content="summary_large_image"><link rel="icon" href="/phone/icon.svg" type="image/svg+xml"></head>`);
}

const money = (n: number, inr: boolean) => (inr ? "₹" + (n / 100).toLocaleString("en-IN") : "$" + (n / 100).toFixed(n % 100 ? 2 : 0));

/** Fills the {{names}} of a page. Only our own values go in, never anything from the address. */
export function fill(html: string, release: Release | null, country: string | undefined): string {
  const inr = country === "IN";
  const p = prices as unknown as Record<string, { usd: number; inr: number }>;
  const cost = (id: string) => money(inr ? p[id].inr : p[id].usd, inr);
  const values: Record<string, string> = {
    STATE: release ? "ready" : "soon",
    VERSION: release?.version ?? "",
    SIZE: release ? `${Math.max(1, Math.round(release.size / 1_000_000))} MB` : "",
    DATE: release ? new Date(release.date).toLocaleDateString("en-GB", { day: "numeric", month: "long", year: "numeric", timeZone: "UTC" }) : "",
    SHA256: release?.sha256 ?? "",
    FREE: money(0, inr),
    PACK: cost("dothis_pack_60"),
    OWN: cost("dothis_own_it"),
    PLUS_MONTH: cost("dothis_plus_monthly"),
    PLUS_YEAR: cost("dothis_plus_yearly"),
    PRO_MONTH: cost("dothis_pro_monthly"),
    PRO_YEAR: cost("dothis_pro_yearly"),
  };
  return html.replace(/\{\{([A-Z0-9_]+)\}\}/g, (all, name) => values[name] ?? all);
}

async function download(env: Env, method: string): Promise<Response> {
  const release = await latest(env);
  if (!release) return Response.redirect("https://dothis.bot/#get", 302);
  // By its version, never "latest": a version that comes out in between can't give a file that doesn't match the page.
  const file = await fetch(`${env.RELEASES}/download/v${release.version}/${APK}`, { method });
  if (!file.ok) return Response.redirect("https://dothis.bot/#get", 302);
  return new Response(file.body, {
    headers: {
      "content-type": "application/vnd.android.package-archive",
      "content-disposition": `attachment; filename="${APK}"`,
      "content-length": String(release.size),
      "cache-control": "no-store",
      "x-content-type-options": "nosniff",
    },
  });
}

/** Sign-ups an hour, across everyone. Far more than we get; it only stops a script from filling the table. */
const JOINS_PER_HOUR = 300;

export function readEmail(x: unknown): string | null {
  const email = typeof x === "string" ? x.trim().toLowerCase() : "";
  return email.length <= 254 && /^[^\s@<>"',;:()]+@[^\s@<>"',;:()]+\.[a-z0-9-]{2,}$/.test(email) ? email : null;
}

/** Someone wants to hear when the app is in a store. The answer never says whether an address was there already. */
async function join(req: Request, env: Env, origin: string): Promise<Response> {
  const say = (status: number, body: object) => Response.json(body, { status, headers: { "cache-control": "no-store" } });
  if (req.headers.get("origin") !== origin) return say(403, { error: "origin" });
  const text = await req.text();
  let body: any = null;
  try {
    body = text.length < 2000 ? JSON.parse(text) : null;
  } catch {}
  // A field people can't see: only a script fills it in.
  if (body?.website) return say(200, { ok: true });
  const email = readEmail(body?.email);
  if (!email) return say(400, { error: "email" });
  const now = Math.floor(Date.now() / 1000);
  const country = (req as unknown as { cf?: { country?: string } }).cf?.country ?? null;
  try {
    const done = await env.DB!.prepare(
      "INSERT INTO waitlist (email, country, joined_at) SELECT ?1, ?2, ?3 WHERE (SELECT COUNT(*) FROM waitlist WHERE joined_at > ?3 - 3600) < ?4 ON CONFLICT (email) DO UPDATE SET country = excluded.country RETURNING email",
    ).bind(email, country, now, JOINS_PER_HOUR).first();
    return done ? say(200, { ok: true }) : say(429, { error: "busy" });
  } catch {
    return say(503, { error: "busy" });
  }
}

/** The older product's page, one step down. Its own files stay where they are, at the top. */
async function team(url: URL): Promise<Response> {
  const page = await fetch(new URL("/" + url.search, url.origin).href, { headers: { accept: "text/html" } });
  const html = (await page.text())
    .replace('<a class="logo" href="/">', '<a class="logo" href="/team">')
    .replaceAll('"https://dothis.bot/"', '"https://dothis.bot/team"')
    .replace('src="site.js"', 'src="/site.js"');
  return new Response(html, { status: page.status, headers: { "content-type": "text/html; charset=utf-8", "cache-control": "public, max-age=0, must-revalidate" } });
}

/** One part of a file. Safari plays a film only from a server that can give it in parts. */
export async function part(file: Response, range: string | null): Promise<Response> {
  const headers = new Headers(file.headers);
  headers.set("accept-ranges", "bytes");
  const asked = file.status === 200 && /^bytes=(\d*)-(\d*)$/.exec(range ?? "");
  if (!asked || (!asked[1] && !asked[2])) return new Response(file.body, { status: file.status, headers });
  const all = await file.arrayBuffer();
  const size = all.byteLength;
  const from = asked[1] ? Number(asked[1]) : Math.max(0, size - Number(asked[2]));
  const to = asked[1] && asked[2] ? Math.min(Number(asked[2]), size - 1) : size - 1;
  if (from > to) return new Response(null, { status: 416, headers: { "content-range": `bytes */${size}` } });
  headers.set("content-range", `bytes ${from}-${to}/${size}`);
  headers.set("content-length", String(to - from + 1));
  return new Response(all.slice(from, to + 1), { status: 206, headers });
}

export default {
  async fetch(req: Request, env: Env): Promise<Response> {
    const url = new URL(req.url);
    const path = url.pathname.length > 1 ? url.pathname.replace(/\/+$/, "") : "/";
    const reads = req.method === "GET" || req.method === "HEAD";
    if (path === "/join" && req.method === "POST") return join(req, env, url.origin);
    if (!reads) return fetch(req);

    if (path === "/download") return download(env, req.method);
    if (path === "/latest.json") {
      const release = await latest(env);
      return Response.json(release ?? { error: "none_yet" }, { status: release ? 200 : 404, headers: { "cache-control": "public, max-age=300", "access-control-allow-origin": "*" } });
    }
    // Where a payment ends. The shop puts the buyer's email and the payment's ID in the address: only the outcome goes on.
    if (path === "/paid") {
      const status = url.searchParams.get("status") ?? "";
      return Response.redirect("https://api.thee.bot/paid" + (/^[a-z_]{1,20}$/.test(status) ? `?status=${status}` : ""), 302);
    }
    if (path === "/team") return team(url);
    if (path === "/.well-known/assetlinks.json" && env.CERT_SHA256) {
      const cert = env.CERT_SHA256.replace(/[^0-9a-fA-F]/g, "").toUpperCase().match(/../g)!.join(":");
      return Response.json([{ relation: ["delegate_permission/common.handle_all_urls"], target: { namespace: "android_app", package_name: "bot.thee.dothis", sha256_cert_fingerprints: [cert] } }]);
    }
    if (path === "/sitemap.xml") {
      const at = ["", "privacy", "terms", "team"].map((p) => `<url><loc>https://dothis.bot/${p}</loc></url>`).join("");
      return new Response(`<?xml version="1.0" encoding="UTF-8"?><urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${at}</urlset>`, { headers: { "content-type": "application/xml" } });
    }
    if (path.startsWith("/phone/")) {
      // The whole file: part() cuts it, so a range must not reach the store as well.
      const file = await env.ASSETS.fetch(path.endsWith(".mp4") ? new Request(req.url, { method: req.method }) : req);
      const headers = new Headers(file.headers);
      headers.set("cache-control", "public, max-age=86400");
      // The thank-you page of a payment, on api.thee.bot, uses the same font.
      headers.set("access-control-allow-origin", "*");
      const out = new Response(file.body, { status: file.status, headers });
      return path.endsWith(".mp4") && req.method === "GET" ? part(out, req.headers.get("range")) : out;
    }
    const page = PAGES[path];
    if (!page) return fetch(req);

    const [html, release] = await Promise.all([env.ASSETS.fetch(new Request(new URL(page, url.origin))).then((r) => r.text()), path === "/" || path === "/do" ? latest(env) : null]);
    const country = (req as unknown as { cf?: { country?: string } }).cf?.country;
    return new Response(req.method === "HEAD" ? null : withCard(fill(html, release, country), path), {
      headers: {
        "content-type": "text/html; charset=utf-8",
        "cache-control": "private, max-age=0, must-revalidate",
        "x-content-type-options": "nosniff",
        "referrer-policy": "strict-origin-when-cross-origin",
        "content-security-policy": "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; img-src 'self' data:; base-uri 'none'; frame-ancestors 'none'; form-action 'none'",
      },
    });
  },
};
