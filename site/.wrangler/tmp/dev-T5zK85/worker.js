var __defProp = Object.defineProperty;
var __name = (target, value) => __defProp(target, "name", { value, configurable: true });

// .wrangler/tmp/bundle-315hpO/strip-cf-connecting-ip-header.js
function stripCfConnectingIPHeader(input, init) {
  const request = new Request(input, init);
  request.headers.delete("CF-Connecting-IP");
  return request;
}
__name(stripCfConnectingIPHeader, "stripCfConnectingIPHeader");
globalThis.fetch = new Proxy(globalThis.fetch, {
  apply(target, thisArg, argArray) {
    return Reflect.apply(target, thisArg, [
      stripCfConnectingIPHeader.apply(null, argArray)
    ]);
  }
});

// ../server/prices.json
var prices_default = {
  note: "What people pay in the web shop, tax included: US cents, and paise for India. Read by scripts/shop.mjs and by the page on dothis.bot.",
  dothis_pack_60: { usd: 299, inr: 19900 },
  dothis_own_it: { usd: 9900, inr: 49900 },
  dothis_plus_monthly: { usd: 799, inr: 14900 },
  dothis_plus_yearly: { usd: 5999, inr: 39900 },
  dothis_pro_monthly: { usd: 1999, inr: 59900 },
  dothis_pro_yearly: { usd: 14999, inr: 649900 }
};

// src/worker.ts
var PAGES = { "/": "/index.html", "/privacy": "/privacy.html", "/terms": "/terms.html", "/do": "/do.html" };
var APK = "DoThis-bot.apk";
function readRelease(x) {
  const fits = /^\d+(\.\d+){1,3}$/.test(x?.version) && x.size > 0 && /^[0-9a-f]{64}$/.test(x.sha256) && !Number.isNaN(Date.parse(x.date));
  return fits ? { version: x.version, size: Number(x.size), sha256: x.sha256, date: x.date } : null;
}
__name(readRelease, "readRelease");
async function latest(env) {
  try {
    const cf = { cacheEverything: true, cacheTtlByStatus: { "200-299": 300, "300-399": 60, "400-599": 0 } };
    const res = await fetch(`${env.RELEASES}/latest/download/latest.json`, { cf });
    return res.ok ? readRelease(await res.json()) : null;
  } catch {
    return null;
  }
}
__name(latest, "latest");
var money = /* @__PURE__ */ __name((n, inr) => inr ? "\u20B9" + (n / 100).toLocaleString("en-IN") : "$" + (n / 100).toFixed(n % 100 ? 2 : 0), "money");
function fill(html, release, country) {
  const inr = country === "IN";
  const p = prices_default;
  const cost = /* @__PURE__ */ __name((id) => money(inr ? p[id].inr : p[id].usd, inr), "cost");
  const values = {
    STATE: release ? "ready" : "soon",
    VERSION: release?.version ?? "",
    SIZE: release ? `${Math.max(1, Math.round(release.size / 1e6))} MB` : "",
    DATE: release ? new Date(release.date).toLocaleDateString("en-GB", { day: "numeric", month: "long", year: "numeric", timeZone: "UTC" }) : "",
    SHA256: release?.sha256 ?? "",
    FREE: money(0, inr),
    PACK: cost("dothis_pack_60"),
    OWN: cost("dothis_own_it"),
    PLUS_MONTH: cost("dothis_plus_monthly"),
    PLUS_YEAR: cost("dothis_plus_yearly"),
    PRO_MONTH: cost("dothis_pro_monthly"),
    PRO_YEAR: cost("dothis_pro_yearly")
  };
  return html.replace(/\{\{([A-Z0-9_]+)\}\}/g, (all, name) => values[name] ?? all);
}
__name(fill, "fill");
async function download(env, method) {
  const release = await latest(env);
  if (!release)
    return Response.redirect("https://dothis.bot/#get", 302);
  const file = await fetch(`${env.RELEASES}/download/v${release.version}/${APK}`, { method });
  if (!file.ok)
    return Response.redirect("https://dothis.bot/#get", 302);
  return new Response(file.body, {
    headers: {
      "content-type": "application/vnd.android.package-archive",
      "content-disposition": `attachment; filename="${APK}"`,
      "content-length": String(release.size),
      "cache-control": "no-store",
      "x-content-type-options": "nosniff"
    }
  });
}
__name(download, "download");
async function team(url) {
  const page = await fetch(new URL("/" + url.search, url.origin).href, { headers: { accept: "text/html" } });
  const html = (await page.text()).replace('<a class="logo" href="/">', '<a class="logo" href="/team">').replaceAll('"https://dothis.bot/"', '"https://dothis.bot/team"').replace('src="site.js"', 'src="/site.js"');
  return new Response(html, { status: page.status, headers: { "content-type": "text/html; charset=utf-8", "cache-control": "public, max-age=0, must-revalidate" } });
}
__name(team, "team");
var worker_default = {
  async fetch(req, env) {
    const url = new URL(req.url);
    const path = url.pathname.length > 1 ? url.pathname.replace(/\/+$/, "") : "/";
    const reads = req.method === "GET" || req.method === "HEAD";
    if (!reads)
      return fetch(req);
    if (path === "/download")
      return download(env, req.method);
    if (path === "/latest.json") {
      const release2 = await latest(env);
      return Response.json(release2 ?? { error: "none_yet" }, { status: release2 ? 200 : 404, headers: { "cache-control": "public, max-age=300", "access-control-allow-origin": "*" } });
    }
    if (path === "/team")
      return team(url);
    if (path === "/.well-known/assetlinks.json" && env.CERT_SHA256) {
      const cert = env.CERT_SHA256.replace(/[^0-9a-fA-F]/g, "").toUpperCase().match(/../g).join(":");
      return Response.json([{ relation: ["delegate_permission/common.handle_all_urls"], target: { namespace: "android_app", package_name: "bot.thee.dothis", sha256_cert_fingerprints: [cert] } }]);
    }
    if (path === "/sitemap.xml") {
      const at = ["", "privacy", "terms", "team"].map((p) => `<url><loc>https://dothis.bot/${p}</loc></url>`).join("");
      return new Response(`<?xml version="1.0" encoding="UTF-8"?><urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">${at}</urlset>`, { headers: { "content-type": "application/xml" } });
    }
    if (path.startsWith("/phone/")) {
      const file = await env.ASSETS.fetch(req);
      const headers = new Headers(file.headers);
      headers.set("cache-control", "public, max-age=86400");
      return new Response(file.body, { status: file.status, headers });
    }
    const page = PAGES[path];
    if (!page)
      return fetch(req);
    const [html, release] = await Promise.all([env.ASSETS.fetch(new Request(new URL(page, url.origin))).then((r) => r.text()), path === "/" || path === "/do" ? latest(env) : null]);
    const country = req.cf?.country;
    return new Response(req.method === "HEAD" ? null : fill(html, release, country), {
      headers: {
        "content-type": "text/html; charset=utf-8",
        "cache-control": "private, max-age=0, must-revalidate",
        "x-content-type-options": "nosniff",
        "referrer-policy": "strict-origin-when-cross-origin",
        "content-security-policy": "default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; img-src 'self' data:; base-uri 'none'; frame-ancestors 'none'; form-action 'none'"
      }
    });
  }
};

// ../server/node_modules/wrangler/templates/middleware/middleware-ensure-req-body-drained.ts
var drainBody = /* @__PURE__ */ __name(async (request, env, _ctx, middlewareCtx) => {
  try {
    return await middlewareCtx.next(request, env);
  } finally {
    try {
      if (request.body !== null && !request.bodyUsed) {
        const reader = request.body.getReader();
        while (!(await reader.read()).done) {
        }
      }
    } catch (e) {
      console.error("Failed to drain the unused request body.", e);
    }
  }
}, "drainBody");
var middleware_ensure_req_body_drained_default = drainBody;

// ../server/node_modules/wrangler/templates/middleware/middleware-miniflare3-json-error.ts
function reduceError(e) {
  return {
    name: e?.name,
    message: e?.message ?? String(e),
    stack: e?.stack,
    cause: e?.cause === void 0 ? void 0 : reduceError(e.cause)
  };
}
__name(reduceError, "reduceError");
var jsonError = /* @__PURE__ */ __name(async (request, env, _ctx, middlewareCtx) => {
  try {
    return await middlewareCtx.next(request, env);
  } catch (e) {
    const error = reduceError(e);
    return Response.json(error, {
      status: 500,
      headers: { "MF-Experimental-Error-Stack": "true" }
    });
  }
}, "jsonError");
var middleware_miniflare3_json_error_default = jsonError;

// .wrangler/tmp/bundle-315hpO/middleware-insertion-facade.js
var __INTERNAL_WRANGLER_MIDDLEWARE__ = [
  middleware_ensure_req_body_drained_default,
  middleware_miniflare3_json_error_default
];
var middleware_insertion_facade_default = worker_default;

// ../server/node_modules/wrangler/templates/middleware/common.ts
var __facade_middleware__ = [];
function __facade_register__(...args) {
  __facade_middleware__.push(...args.flat());
}
__name(__facade_register__, "__facade_register__");
function __facade_invokeChain__(request, env, ctx, dispatch, middlewareChain) {
  const [head, ...tail] = middlewareChain;
  const middlewareCtx = {
    dispatch,
    next(newRequest, newEnv) {
      return __facade_invokeChain__(newRequest, newEnv, ctx, dispatch, tail);
    }
  };
  return head(request, env, ctx, middlewareCtx);
}
__name(__facade_invokeChain__, "__facade_invokeChain__");
function __facade_invoke__(request, env, ctx, dispatch, finalMiddleware) {
  return __facade_invokeChain__(request, env, ctx, dispatch, [
    ...__facade_middleware__,
    finalMiddleware
  ]);
}
__name(__facade_invoke__, "__facade_invoke__");

// .wrangler/tmp/bundle-315hpO/middleware-loader.entry.ts
var __Facade_ScheduledController__ = class {
  constructor(scheduledTime, cron, noRetry) {
    this.scheduledTime = scheduledTime;
    this.cron = cron;
    this.#noRetry = noRetry;
  }
  #noRetry;
  noRetry() {
    if (!(this instanceof __Facade_ScheduledController__)) {
      throw new TypeError("Illegal invocation");
    }
    this.#noRetry();
  }
};
__name(__Facade_ScheduledController__, "__Facade_ScheduledController__");
function wrapExportedHandler(worker) {
  if (__INTERNAL_WRANGLER_MIDDLEWARE__ === void 0 || __INTERNAL_WRANGLER_MIDDLEWARE__.length === 0) {
    return worker;
  }
  for (const middleware of __INTERNAL_WRANGLER_MIDDLEWARE__) {
    __facade_register__(middleware);
  }
  const fetchDispatcher = /* @__PURE__ */ __name(function(request, env, ctx) {
    if (worker.fetch === void 0) {
      throw new Error("Handler does not export a fetch() function.");
    }
    return worker.fetch(request, env, ctx);
  }, "fetchDispatcher");
  return {
    ...worker,
    fetch(request, env, ctx) {
      const dispatcher = /* @__PURE__ */ __name(function(type, init) {
        if (type === "scheduled" && worker.scheduled !== void 0) {
          const controller = new __Facade_ScheduledController__(
            Date.now(),
            init.cron ?? "",
            () => {
            }
          );
          return worker.scheduled(controller, env, ctx);
        }
      }, "dispatcher");
      return __facade_invoke__(request, env, ctx, dispatcher, fetchDispatcher);
    }
  };
}
__name(wrapExportedHandler, "wrapExportedHandler");
function wrapWorkerEntrypoint(klass) {
  if (__INTERNAL_WRANGLER_MIDDLEWARE__ === void 0 || __INTERNAL_WRANGLER_MIDDLEWARE__.length === 0) {
    return klass;
  }
  for (const middleware of __INTERNAL_WRANGLER_MIDDLEWARE__) {
    __facade_register__(middleware);
  }
  return class extends klass {
    #fetchDispatcher = (request, env, ctx) => {
      this.env = env;
      this.ctx = ctx;
      if (super.fetch === void 0) {
        throw new Error("Entrypoint class does not define a fetch() function.");
      }
      return super.fetch(request);
    };
    #dispatcher = (type, init) => {
      if (type === "scheduled" && super.scheduled !== void 0) {
        const controller = new __Facade_ScheduledController__(
          Date.now(),
          init.cron ?? "",
          () => {
          }
        );
        return super.scheduled(controller);
      }
    };
    fetch(request) {
      return __facade_invoke__(
        request,
        this.env,
        this.ctx,
        this.#dispatcher,
        this.#fetchDispatcher
      );
    }
  };
}
__name(wrapWorkerEntrypoint, "wrapWorkerEntrypoint");
var WRAPPED_ENTRY;
if (typeof middleware_insertion_facade_default === "object") {
  WRAPPED_ENTRY = wrapExportedHandler(middleware_insertion_facade_default);
} else if (typeof middleware_insertion_facade_default === "function") {
  WRAPPED_ENTRY = wrapWorkerEntrypoint(middleware_insertion_facade_default);
}
var middleware_loader_entry_default = WRAPPED_ENTRY;
export {
  __INTERNAL_WRANGLER_MIDDLEWARE__,
  middleware_loader_entry_default as default,
  fill,
  readRelease
};
//# sourceMappingURL=worker.js.map
