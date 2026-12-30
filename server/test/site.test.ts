import { afterEach, describe, expect, it, vi } from "vitest";
import site, { fill, part, readRelease, withCard } from "../../site/src/worker";
import { FakeD1 } from "./d1";
import live from "../wrangler.toml?raw";
import test from "../wrangler.test.toml?raw";
import prices from "../prices.json";
import home from "../../site/public/index.html?raw";
import terms from "../../site/public/terms.html?raw";

const RELEASE = { version: "1.2.0", size: 14_200_000, sha256: "a".repeat(64), date: "2026-12-26" };
const env = {
  ASSETS: { fetch: async (r: Request) => new Response(`asset ${new URL(r.url).pathname} {{VERSION}}`) },
  RELEASES: "https://github.test/releases",
};
const get = (path: string, init?: RequestInit) => site.fetch(new Request("https://dothis.bot" + path, init), env);

/** What the outside answers, and what was asked for. */
function outside(release: unknown = RELEASE) {
  const asked: string[] = [];
  vi.stubGlobal("fetch", async (r: string | Request) => {
    const url = typeof r === "string" ? r : r.url;
    asked.push(url);
    if (url.endsWith("/latest/download/latest.json")) return release ? Response.json(release) : new Response("", { status: 404 });
    if (url.endsWith("/DoThis-bot.apk")) return new Response("the app");
    return new Response('older <a class="logo" href="/"> site');
  });
  return asked;
}
afterEach(() => vi.unstubAllGlobals());

describe("dothis.bot", () => {
  it("offers the newest version by itself", async () => {
    const asked = outside();
    expect(await (await get("/")).text()).toBe("asset /index.html 1.2.0");
    const file = await get("/download");
    expect(asked.at(-1)).toBe("https://github.test/releases/download/v1.2.0/DoThis-bot.apk");
    expect(file.headers.get("content-disposition")).toContain("DoThis-bot.apk");
    expect(await file.text()).toBe("the app");
  });

  it("says so while there is no version, and never gives a broken file", async () => {
    outside(null);
    expect((await get("/download")).headers.get("location")).toBe("https://dothis.bot/#get");
    expect((await get("/latest.json")).status).toBe(404);
    expect(fill(home, null, "IN")).toContain('data-state="soon"');
    for (const bad of [{}, { ...RELEASE, version: "1.0/../x" }, { ...RELEASE, sha256: "x" }, { ...RELEASE, size: 0 }]) expect(readRelease(bad)).toBeNull();
  });

  it("leaves the older product's addresses alone", async () => {
    const asked = outside();
    for (const path of ["/release/manifest.json", "/api/verify", "/odds", "/site.css", "/favicon.svg"]) await get(path);
    await get("/api/install", { method: "POST", body: "{}" });
    await get("/", { method: "POST", body: "{}" });
    expect(asked.map((u) => new URL(u).pathname)).toEqual(["/release/manifest.json", "/api/verify", "/odds", "/site.css", "/favicon.svg", "/api/install", "/"]);
    expect(await (await get("/team")).text()).toContain('href="/team"');
  });

  it("shows rupees in India and dollars elsewhere, with nothing left to fill in", () => {
    expect(fill("{{FREE}} {{PACK}} {{PRO_YEAR}}", RELEASE, "IN")).toBe("₹0 ₹199 ₹6,499");
    expect(fill("{{FREE}} {{PACK}} {{OWN}}", RELEASE, "DE")).toBe("$0 $2.99 $99");
    for (const page of [home, terms]) expect(fill(page, RELEASE, undefined)).not.toMatch(/\{\{/);
  });

  it("shows a picture for every page that is shared", () => {
    for (const page of [home, withCard(terms, "/terms"), withCard("<head></head>", "/privacy"), withCard("<head></head>", "/do")]) {
      expect(page.match(/property="og:image" content="https:\/\/dothis\.bot\/phone\/share\.png"/g)).toHaveLength(1);
      expect(page).toContain("summary_large_image");
    }
  });

  it("keeps an email once, and only a real one from our own page", async () => {
    const asked = outside();
    const db = FakeD1.migrated();
    const send = (body: unknown, origin = "https://dothis.bot") =>
      site.fetch(new Request("https://dothis.bot/join", { method: "POST", headers: { origin }, body: typeof body === "string" ? body : JSON.stringify(body) }), { ...env, DB: db.d1 });
    expect((await send({ email: " Asha@Example.com " })).status).toBe(200);
    expect((await send({ email: "asha@example.com" })).status).toBe(200);
    expect((await send({ email: "bot@example.com", website: "spam" })).status).toBe(200);
    for (const bad of [{}, { email: "asha" }, { email: "a@b" }, { email: "a b@example.com" }, { email: "<x>@example.com" }, { email: ["a@example.com"] }, "not json", { email: "a@example.com", pad: "x".repeat(3000) }]) expect((await send(bad)).status).toBe(400);
    expect((await send({ email: "other@example.com" }, "https://elsewhere.test")).status).toBe(403);
    expect(db.rows("SELECT email FROM waitlist")).toEqual([{ email: "asha@example.com" }]);
    expect(asked).toEqual([]);
    for (let i = 0; i < 299; i++) db.sql.prepare("INSERT INTO waitlist VALUES (?, NULL, ?)").run(`p${i}@example.com`, Math.floor(Date.now() / 1000));
    expect((await send({ email: "late@example.com" })).status).toBe(429);
    db.failOn = /INSERT/;
    expect((await send({ email: "late@example.com" })).status).toBe(503);
  });

  it("offers the file to download and still asks for an email", () => {
    expect(home.match(/data-join/g)!.length).toBeGreaterThanOrEqual(2);
    expect(home.match(/href="\/download"/g)!.length).toBeGreaterThanOrEqual(1);
  });

  it("gives a film in the parts a player asks for", async () => {
    const film = () => new Response("0123456789", { headers: { "content-type": "video/mp4" } });
    for (const [range, status, body, at] of [[null, 200, "0123456789", null], ["bytes=0-1", 206, "01", "bytes 0-1/10"], ["bytes=7-", 206, "789", "bytes 7-9/10"], ["bytes=-2", 206, "89", "bytes 8-9/10"], ["bytes=4-99", 206, "456789", "bytes 4-9/10"], ["bytes=20-", 416, "", "bytes */10"], ["junk", 200, "0123456789", null]] as const) {
      const res = await part(film(), range);
      expect([res.status, await res.text(), res.headers.get("content-range")]).toEqual([status, body, at]);
    }
    expect((await get("/phone/film-wide.mp4", { headers: { range: "bytes=0-4" } })).status).toBe(206);
  });

  it("charges what the page says", () => {
    for (const toml of [live, test]) {
      const rupees = JSON.parse(/WEB_PRICES = '(.*)'/.exec(toml)![1]).IN;
      for (const [id, p] of Object.entries(prices)) if (typeof p === "object") expect(rupees[id]).toBe(p.inr / 100);
      for (const id of Object.keys(prices)) if (id !== "note") expect(toml).toContain(`${id}=pdt_`);
    }
  });
});
