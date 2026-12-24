// Where a web checkout ends: a small page in the browser that leads back to the app. The app notices the payment by
// itself and usually comes to the front before anyone has read this.

const WORDS: Record<string, [title: string, line: string]> = {
  paid: ["Thank you!", "Your plan is on. Go back to the app and just say what you need."],
  wait: ["Almost done", "Your payment is still being checked. Your plan switches on by itself."],
  none: ["Nothing was charged", "You can try again in the app whenever you like."],
};

/** The shop adds ?status= to the address. Nothing from the address is ever written into the page. */
export function paidPage(status: string | null): Response {
  const [title, line] = WORDS[status === "succeeded" || status === "active" ? "paid" : status === "failed" ? "none" : "wait"];
  const html = `<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="light dark">
<title>DoThis bot</title>
<style>
  body { margin: 0; min-height: 100vh; min-height: 100svh; display: flex; flex-direction: column; justify-content: center; align-items: center; gap: 12px; padding: 24px; box-sizing: border-box; background: #f5f5f7; color: #101014; font: 17px/1.45 system-ui, sans-serif; text-align: center; }
  h1 { margin: 0; font-size: 30px; line-height: 1.2; letter-spacing: -.02em; }
  p { margin: 0; max-width: 20em; color: #6e6e73; }
  a { margin-top: 20px; padding: 17px 36px; border-radius: 30px; background: linear-gradient(#408bff, #1a5fe0); color: #fff; font-weight: 700; text-decoration: none; }
  @media (prefers-color-scheme: dark) { body { background: #101014; color: #e6e6e6; } p { color: #a1a1a6; } }
</style>
<h1>${title}</h1>
<p>${line}</p>
<a href="dothis://paid">Back to DoThis bot</a>
</html>
`;
  return new Response(html, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "referrer-policy": "no-referrer",
      "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'",
    },
  });
}
