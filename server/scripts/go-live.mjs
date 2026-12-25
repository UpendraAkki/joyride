// The owner's one-time step before the shop and the download open. Run it in a terminal: node server/scripts/go-live.mjs
//
// 1. Signs in to Cloudflare (a browser opens: choose the account that has dothis.bot) and gives the live server the shop's
//    key and webhook secret, from .env.shop-live (made by shop.mjs).
// 2. Makes the key that signs the app, once, in ~/.openphoneuse, and gives GitHub a copy for the Release workflow, along
//    with the Analytics key from env.local. Nothing secret is printed. Safe to run again: a key that is there is kept.
import { execFileSync, spawnSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

const server = fileURLToPath(new URL("..", import.meta.url));
const root = fileURLToPath(new URL("../..", import.meta.url));
const REPO = "UpendraAkki/joyride";
const ACCOUNT = "9352cf03e38b96ca848d2b3a55819885";
const wranglerJs = join(server, "node_modules", "wrangler", "bin", "wrangler.js");
const stop = (why) => { console.error("\n" + why); process.exit(1); };

const wrangler = (args, quiet) => spawnSync(process.execPath, [wranglerJs, ...args], { cwd: server, encoding: "utf8", stdio: quiet ? "pipe" : "inherit" });
const rightAccount = () => (wrangler(["whoami"], true).stdout ?? "").includes(ACCOUNT);

console.log("1/2  Cloudflare");
if (!rightAccount()) {
  console.log("     Your browser opens. Choose the account that has dothis.bot in it, then allow.");
  wrangler(["login"]);
  if (!rightAccount()) stop("That was another Cloudflare account. Run this again and choose the one that has dothis.bot.");
}
if (wrangler(["secret", "bulk", join(root, ".env.shop-live")]).status !== 0) stop("The shop's keys did not reach the server. Run this again.");

console.log("\n2/2  The app's signing key");
const dir = join(homedir(), ".openphoneuse");
const props = join(dir, "keystore.properties");
const store = join(dir, "dothis-release.p12");
if (!existsSync(props)) {
  if (existsSync(store)) stop(`${store} is there without its keystore.properties. Nothing was changed.`);
  mkdirSync(dir, { recursive: true });
  const password = randomBytes(24).toString("base64url");
  // Through the environment, so that it shows in no list of running programs.
  execFileSync("keytool", ["-genkeypair", "-storetype", "PKCS12", "-keystore", store, "-alias", "dothis", "-keyalg", "RSA", "-keysize", "4096", "-validity", "12000", "-dname", "CN=DoThis bot", "-storepass:env", "DOTHIS_PASS"], { env: { ...process.env, DOTHIS_PASS: password }, stdio: "pipe" });
  writeFileSync(props, `storeFile=${store.replaceAll("\\", "/")}\nstorePassword=${password}\nkeyAlias=dothis\nkeyPassword=${password}\n`);
}
const key = Object.fromEntries(readFileSync(props, "utf8").split(/\r?\n/).map((l) => /^(\w+)=(.*)$/.exec(l)).filter(Boolean).map((m) => [m[1], m[2]]));
const listing = execFileSync("keytool", ["-list", "-v", "-keystore", key.storeFile, "-alias", key.keyAlias, "-storepass:env", "DOTHIS_PASS"], { env: { ...process.env, DOTHIS_PASS: key.storePassword }, encoding: "utf8" });
const cert = /SHA256:\s*([0-9A-F:]{95})/.exec(listing)?.[1].replaceAll(":", "").toLowerCase();
if (!cert) stop("The key's certificate can't be read.");

const secret = (name, value) => execFileSync("gh", ["secret", "set", name, "--repo", REPO], { input: value, stdio: ["pipe", "inherit", "inherit"] });
secret("RELEASE_KEYSTORE_BASE64", readFileSync(key.storeFile).toString("base64"));
secret("RELEASE_STORE_PASSWORD", key.storePassword);
secret("RELEASE_KEY_ALIAS", key.keyAlias);
secret("RELEASE_KEY_PASSWORD", key.keyPassword);
const analytics = /^\s*GOOGLE_FIREBASE_API\s*=\s*"?([^"\r\n]+?)"?\s*$/m.exec(readFileSync(join(root, "env.local"), "utf8"))?.[1];
if (analytics) secret("GOOGLE_ANALYTICS_KEY", analytics);
execFileSync("gh", ["variable", "set", "RELEASE_CERT_SHA256", "--repo", REPO, "--body", cert], { stdio: "inherit" });

console.log(`\nDone. Copy the folder ${dir} to a safe place (a USB stick or a password manager).\nWithout it, the app can never be updated again.`);
