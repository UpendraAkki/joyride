export interface Env {
  DB: D1Database;
  // Secrets
  GEMINI_API_KEY: string;
  TOKEN_SECRET: string;
  PLAY_SERVICE_ACCOUNT?: string;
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
  /** "open" once the Play products exist: the app shows the plans and their limits. Anything else: early access. */
  SALES?: string;
}

export function list(value: string | undefined): string[] {
  return (value ?? "").split(",").map((s) => s.trim()).filter(Boolean);
}

export function int(value: string | undefined, fallback: number): number {
  const n = Number.parseInt(value ?? "", 10);
  return Number.isFinite(n) ? n : fallback;
}
