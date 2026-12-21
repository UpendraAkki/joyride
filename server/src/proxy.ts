// Forwards model calls to Google with our key. Request and response bodies are never logged or stored (they hold
// the user's screen). Requests pass through apart from the model check and the per-call cost ceilings below.
import { usageOfJson, usageOfSse, type TokenCount } from "./tokens-used";

const GOOGLE = "https://generativelanguage.googleapis.com/v1beta";

/**
 * Largest request body. The app attaches at most ~6 MB of base64 images to one request (its ImageBudget: photos
 * and PDF pages of its 2 latest messages, each at most 1280 px JPEG), plus its trimmed text and one 1280 px
 * screenshot; 8 MB leaves headroom without letting text alone reach the model's context window.
 */
export const MAX_BODY_BYTES = 8 * 1024 * 1024;
/**
 * Characters of a request apart from its image data. The app trims its input near 300K characters; 1M leaves
 * room for instructions, tool schemas and JSON escaping, and caps one call's text input near 250K tokens.
 */
export const MAX_TEXT_CHARS = 1_000_000;
/** Images in one chat request. The app sends at most ~25 (attachments of its 2 latest messages and one screenshot). */
export const MAX_IMAGES = 32;
/** Default ceiling on one answer's tokens (Gemini counts thinking in it). The app never asks for more. */
export const DEFAULT_MAX_OUTPUT_TOKENS = 16_384;
/** Reasoning efforts passed through; anything above (e.g. "high") is lowered to "medium". */
const EFFORTS = new Set(["none", "minimal", "low", "medium"]);

export type Route =
  | { kind: "chat" } // OpenAI-compatible chat/completions (what the app uses for Gemini)
  | { kind: "decisions" };

export interface Prepared {
  url: string;
  headers: Record<string, string>;
  body: string;
  model: string;
}

export class BadRequest extends Error {
  constructor(
    readonly code: string,
    message: string,
    readonly status = 400,
  ) {
    super(message);
  }
}

export function normaliseModel(model: unknown): string {
  return typeof model === "string" ? model.replace(/^models\//, "") : "";
}

/** Image parts of chat messages and the characters of their data. */
function imagesIn(messages: unknown): { count: number; chars: number } {
  let count = 0;
  let chars = 0;
  if (!Array.isArray(messages)) return { count, chars };
  for (const m of messages) {
    const content = (m as { content?: unknown } | null)?.content;
    if (!Array.isArray(content)) continue;
    for (const part of content) {
      if ((part as { type?: unknown } | null)?.type !== "image_url") continue;
      count++;
      const url = (part as { image_url?: { url?: unknown } }).image_url?.url;
      if (typeof url === "string") chars += url.length;
    }
  }
  return { count, chars };
}

/**
 * Caps what one chat call can cost: a single answer, at most `maxOutputTokens` (added when the request sets
 * none, since Google's default is the model's maximum), reasoning effort at most "medium", function tools only,
 * and none of Google's extra_body settings (they carry thinking budgets past the effort cap).
 */
function capChat(body: Record<string, any>, rawLength: number, maxOutputTokens: number): void {
  const { count, chars } = imagesIn(body.messages);
  if (count > MAX_IMAGES) throw new BadRequest("too_large", `At most ${MAX_IMAGES} images per request`, 413);
  if (rawLength - chars > MAX_TEXT_CHARS) throw new BadRequest("too_large", "Request text is too long", 413);
  if (body.tools != null) {
    if (!Array.isArray(body.tools) || body.tools.some((t: any) => t?.type !== "function")) {
      throw new BadRequest("tool_not_allowed", "Only function tools are allowed");
    }
  }
  delete body.n;
  delete body.extra_body;
  if (typeof body.reasoning_effort === "string") {
    if (!EFFORTS.has(body.reasoning_effort)) body.reasoning_effort = "medium";
  } else {
    delete body.reasoning_effort;
  }
  let capped = false;
  for (const key of ["max_tokens", "max_completion_tokens"]) {
    if (body[key] == null) continue;
    const n = body[key];
    body[key] = typeof n === "number" && n >= 1 ? Math.min(Math.floor(n), maxOutputTokens) : maxOutputTokens;
    capped = true;
  }
  if (!capped) body.max_tokens = maxOutputTokens;
}

/** Checks the model against the allow-lists and builds the upstream request. Pure apart from JSON parsing. */
export function prepare(
  route: Route,
  rawBody: string,
  apiKey: string,
  chatModels: string[],
  decisionModels: string[],
  maxOutputTokens = DEFAULT_MAX_OUTPUT_TOKENS,
): Prepared {
  let body: any;
  try {
    body = rawBody ? JSON.parse(rawBody) : {};
  } catch {
    throw new BadRequest("bad_json", "Body is not JSON");
  }
  if (body == null || typeof body !== "object" || Array.isArray(body)) throw new BadRequest("bad_json", "Body is not a JSON object");
  if (route.kind === "chat") {
    const model = normaliseModel(body.model);
    if (!chatModels.includes(model)) throw new BadRequest("model_not_allowed", `Model not available: ${model}`, 403);
    body.model = model;
    capChat(body, rawBody.length, maxOutputTokens);
    // Usage in the stream lets us meter tokens.
    if (body.stream === true) body.stream_options = { ...(body.stream_options ?? {}), include_usage: true };
    return {
      url: `${GOOGLE}/openai/chat/completions`,
      headers: { "content-type": "application/json", authorization: `Bearer ${apiKey}` },
      body: JSON.stringify(body),
      model,
    };
  }
  const model = normaliseModel(body.model);
  if (!decisionModels.includes(model)) throw new BadRequest("model_not_allowed", `Model not available: ${model}`, 403);
  // Decisions bill only their input, and the app's is a short text (no images).
  if (rawBody.length > MAX_TEXT_CHARS) throw new BadRequest("too_large", "Request text is too long", 413);
  return {
    url: `${GOOGLE}/decisions`,
    headers: { "content-type": "application/json", "x-goog-api-key": apiKey },
    body: rawBody,
    model,
  };
}

export interface Forwarded {
  response: Response;
  ok: boolean;
  /** Resolves with the tokens used once the body has been fully sent to the app. */
  tokens: Promise<TokenCount>;
}

export async function forward(prepared: Prepared): Promise<Forwarded> {
  const upstream = await fetch(prepared.url, { method: "POST", headers: prepared.headers, body: prepared.body });
  const headers = new Headers({ "cache-control": "no-store" });
  const type = upstream.headers.get("content-type");
  if (type) headers.set("content-type", type);
  const retry = upstream.headers.get("retry-after");
  if (retry) headers.set("retry-after", retry);

  const none = Promise.resolve({ input: 0, output: 0 });
  const unavailable = () => ({
    response: Response.json({ error: "upstream", message: "The hosted AI is unavailable right now." }, { status: 502 }),
    ok: false,
    tokens: none,
  });
  // Google refusing OUR key is our problem, not the user's: never let the app say "check your API key".
  if (upstream.status === 401 || upstream.status === 403) return unavailable();
  if (!upstream.ok || !upstream.body) {
    const text = await upstream.text();
    if (upstream.status === 400 && isKeyError(text)) return unavailable();
    return { response: new Response(text, { status: upstream.status, headers }), ok: false, tokens: none };
  }
  const [toApp, toMeter] = upstream.body.tee();
  const sse = (type ?? "").includes("text/event-stream");
  const tokens = new Response(toMeter)
    .text()
    .then((text) => (sse ? usageOfSse(text) : usageOfJson(text)))
    .catch(() => ({ input: 0, output: 0 }));
  return { response: new Response(toApp, { status: upstream.status, headers }), ok: true, tokens };
}

/** Google answers an invalid or revoked key with 400 INVALID_ARGUMENT. */
export function isKeyError(body: string): boolean {
  return body.includes("API_KEY_INVALID") || /valid API key/i.test(body);
}
