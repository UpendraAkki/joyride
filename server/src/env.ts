export interface Env {
  DB: D1Database;
  // Secrets
  GEMINI_API_KEY: string;
  TOKEN_SECRET: string;
  PLAY_SERVICE_ACCOUNT?: string;
  /** The web checkout (src/dodo.ts); it is off while one of these two, or DODO_PRODUCTS, is missing. */
  DODO_API_KEY?: string;
  DODO_WEBHOOK_SECRET?: string;
  // Vars (wrangler.toml)
  PLAY_PACKAGE_NAME: string;
  CHAT_MODELS: string;
  DECISION_MODELS: string;
  TRIAL_TASKS: string;
  PRO_TASKS_PER_MONTH: string;
  RATE_PER_MINUTE: string;
  MAX_CALLS_PER_TASK: string;
  MAX_CALLS_PER_TRIAL_TASK?: string;
  REGISTRATIONS_PER_IP_PER_DAY?: string;
  TRIALS_PER_HOUR?: string;
  MAX_OUTPUT_TOKENS?: string;
  SETUP_TASKS?: string;
  MAX_CALLS_PER_SETUP_TASK?: string;
  /** Where plans are on sale: "web", "play", both ("open"), or nowhere yet: early access, without plans and limits. */
  SALES?: string;
  /**
   * Our product IDs and Dodo's: "dothis_plus_monthly=pdt_...,dothis_own_it=pdt_...". One of ours may stand there more
   * than once: the last one is sold, the ones before it still count for whoever bought them.
   */
  DODO_PRODUCTS?: string;
  /**
   * Where the shop sends the browser after a payment; `/paid` of this server when missing. The shop takes live payments
   * only for websites it has approved, so this is on dothis.bot, which leads on to our `/paid`.
   */
  PAID_URL?: string;
  /** https://test.dodopayments.com while trying it out. */
  DODO_API?: string;
  /** Dodo's page where buyers sign in with their email and find the ID of their payment. */
  DODO_PORTAL?: string;
  /** Prices of the web shop that are not the usual ones in US dollars, by country (see README). */
  WEB_PRICES?: string;
  // The website copy's code update (GET /v1/app-update): the version, and the bundle of new code it brings down.
  UPDATE_VERSION?: string;
  UPDATE_BUNDLE_URL?: string;
  UPDATE_BUNDLE_SHA256?: string;
  UPDATE_BUNDLE_SIZE?: string;
}

export function list(value: string | undefined): string[] {
  return (value ?? "").split(",").map((s) => s.trim()).filter(Boolean);
}

export function int(value: string | undefined, fallback: number): number {
  const n = Number.parseInt(value ?? "", 10);
  return Number.isFinite(n) ? n : fallback;
}
