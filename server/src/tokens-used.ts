// Reads token counts out of Gemini responses (pure, unit tested). Bodies are only scanned for usage,
// never stored or logged.

export interface TokenCount {
  input: number;
  output: number;
}

const ZERO: TokenCount = { input: 0, output: 0 };

/** Usage from one parsed JSON object of any of the three response shapes. */
export function usageOf(obj: unknown): TokenCount | null {
  if (!obj || typeof obj !== "object") return null;
  const o = obj as Record<string, any>;
  // OpenAI-compatible chat completions (also the final chunk of a stream with include_usage).
  if (o.usage && typeof o.usage.prompt_tokens === "number") {
    return { input: o.usage.prompt_tokens, output: o.usage.completion_tokens ?? 0 };
  }
  // Decisions API: input tokens only.
  if (o.usage && typeof o.usage.total_input_tokens === "number") {
    return { input: o.usage.total_input_tokens, output: 0 };
  }
  // Native generateContent / streamGenerateContent.
  if (o.usageMetadata && typeof o.usageMetadata.promptTokenCount === "number") {
    const m = o.usageMetadata;
    return { input: m.promptTokenCount, output: (m.candidatesTokenCount ?? 0) + (m.thoughtsTokenCount ?? 0) };
  }
  return null;
}

/** Usage from a whole non-streamed JSON body, or a JSON array (streamGenerateContent without alt=sse). */
export function usageOfJson(text: string): TokenCount {
  try {
    const parsed = JSON.parse(text);
    if (Array.isArray(parsed)) return lastUsage(parsed);
    return usageOf(parsed) ?? ZERO;
  } catch {
    return ZERO;
  }
}

/** Usage from a server-sent-events body: the last `data:` event that carries usage wins (counts are cumulative). */
export function usageOfSse(text: string): TokenCount {
  let found: TokenCount = ZERO;
  for (const line of text.split("\n")) {
    const t = line.trim();
    if (!t.startsWith("data:")) continue;
    const data = t.slice(5).trim();
    if (!data || data === "[DONE]") continue;
    try {
      found = usageOf(JSON.parse(data)) ?? found;
    } catch {
      /* partial or non-JSON line */
    }
  }
  return found;
}

function lastUsage(items: unknown[]): TokenCount {
  let found: TokenCount = ZERO;
  for (const item of items) found = usageOf(item) ?? found;
  return found;
}
