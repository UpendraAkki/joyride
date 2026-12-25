// Where a web checkout ends: a small page in the browser that leads back to the app. The app notices the payment by
// itself and usually comes to the front before anyone has read this. It looks like dothis.bot, where they came from.

type Kind = "paid" | "wait" | "none";

const WORDS: Record<Kind, [title: string, line: string]> = {
  paid: ["Thank you!", "It's yours. Go back to the app and just say what you need."],
  wait: ["Almost done", "Your payment is still being checked. The app switches it on by itself."],
  none: ["Nothing was charged", "You can try again in the app whenever you like."],
};

const BODY = "M1.4 5.5C.7 2 2.5.5 5.4 1.2 10 2.3 17.8 5.2 21.4 7.1 24 8.4 24.3 11.5 21.4 12.5L16.2 14C15 14.3 14.4 14.8 13.9 15.8L11.5 21.1C10.2 23.8 7.3 24.1 6 20.9 4.3 16.8 2.4 10.2 1.4 5.5Z";
const GLAD = '<path d="M5.9 10.6q1.4-2.2 2.8 0M10.9 10.6q1.4-2.2 2.8 0" fill="none" stroke="#161522" stroke-width="1.1" stroke-linecap="round"/>';
const OPEN = '<g class="eyes" fill="#161522"><ellipse cx="7.3" cy="10" rx="1.2" ry="1.9"/><ellipse cx="12.3" cy="10" rx="1.2" ry="1.9"/></g>';

/** Paper bits that burst from behind the bot and fall. Spread by the golden angle, so they look thrown, not counted. */
function confetti(): string {
  const colors = ["#FFD23F", "#FF6A5E", "#FFFFFF", "#8BEFFF", "#3DDC97", "#C9B3FF"];
  return Array.from({ length: 44 }, (_, i) => {
    const angle = i * 2.39996;
    const far = 120 + ((i * 53) % 150);
    const x = Math.round(Math.cos(angle) * far);
    const y = Math.round(Math.sin(angle) * far * 0.9 - 70);
    const shape = i % 3 === 0 ? "width:11px;height:11px;border-radius:50%" : `width:${8 + (i % 4)}px;height:${14 + (i % 5)}px;border-radius:3px`;
    return `<i style="--x:${x}px;--y:${y}px;--r:${(i * 97) % 720}deg;--d:${(i % 7) * 25}ms;background:${colors[i % colors.length]};${shape}"></i>`;
  }).join("");
}

/** The shop adds ?status= to the address. Nothing from the address is ever written into the page. */
export function paidPage(status: string | null): Response {
  const kind: Kind = status === "succeeded" || status === "active" ? "paid" : status === "failed" ? "none" : "wait";
  const [title, line] = WORDS[kind];
  const html = `<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="${kind === "paid" ? "#2F6BFF" : "#E9E4FF"}">
<title>DoThis bot</title>
<style>
  @font-face { font-family: Bricolage; src: url(https://dothis.bot/phone/bricolage.woff2) format("woff2"); font-weight: 200 800; font-display: swap; }
  * { box-sizing: border-box; margin: 0; }
  body { min-height: 100vh; min-height: 100svh; display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 28px 24px max(28px, env(safe-area-inset-bottom)); overflow: hidden; background: #E9E4FF; color: #17172B; font: 500 20px/1.4 Bricolage, system-ui, sans-serif; text-align: center; }
  .stage { position: relative; width: 150px; height: 150px; margin-bottom: 30px; }
  .bot { position: relative; width: 100%; height: 100%; overflow: visible; }
  h1 { font-size: clamp(44px, 13vw, 68px); font-weight: 800; line-height: .98; letter-spacing: -.045em; }
  p { max-width: 17em; margin-top: 16px; }
  a { margin-top: 38px; padding: 19px 34px; border-radius: 36px; border: 3px solid #17172B; box-shadow: 0 6px 0 #17172B; background: #FFD23F; color: #17172B; font-weight: 800; font-size: 21px; letter-spacing: -.02em; text-decoration: none; }
  a:active { transform: translateY(5px); box-shadow: 0 1px 0 #17172B; }
  .paid { background: #2F6BFF; color: #fff; }
  .stage i { position: absolute; left: 50%; top: 50%; opacity: 0; }
  .ring { position: absolute; inset: 0; border-radius: 50%; border: 6px solid #fff; opacity: 0; }
  .tick { position: absolute; right: -14px; bottom: -6px; width: 58px; height: 58px; }
  @media (prefers-reduced-motion: no-preference) {
    .paid .bot { animation: land .75s cubic-bezier(.2, 1.5, .4, 1) both, sway 3.2s ease-in-out 1.1s infinite; }
    .paid .ring { animation: ring .8s ease-out .28s; }
    .paid i { animation: burst 2.6s cubic-bezier(.12, .75, .35, 1) calc(.3s + var(--d)) both; }
    .tick { animation: land .5s cubic-bezier(.2, 1.7, .4, 1) .65s both; }
    .tick path { stroke-dasharray: 30; animation: draw .35s ease-out .95s both; }
    .paid h1, .paid p, .paid a { animation: rise .6s cubic-bezier(.22, 1, .36, 1) both; }
    .paid h1 { animation-delay: .45s; } .paid p { animation-delay: .57s; } .paid a { animation-delay: .69s; }
    .wait .bot { animation: sway 2.4s ease-in-out infinite; }
    .eyes { transform-origin: 9.8px 10px; animation: blink 4s infinite; }
  }
  @keyframes land { from { transform: scale(0) rotate(-40deg); } }
  @keyframes sway { 50% { transform: translateY(-9px) rotate(5deg); } }
  @keyframes ring { from { transform: scale(.4); opacity: .9; } to { transform: scale(2.3); opacity: 0; } }
  @keyframes burst { 0% { opacity: 1; transform: translate(-50%, -50%) scale(.2); } 38% { opacity: 1; transform: translate(var(--x), var(--y)) rotate(var(--r)); } 78% { opacity: 1; } 100% { opacity: 0; transform: translate(calc(var(--x) * 1.15), calc(var(--y) + 330px)) rotate(calc(var(--r) * 2.2)); } }
  @keyframes draw { from { stroke-dashoffset: 30; } to { stroke-dashoffset: 0; } }
  @keyframes rise { from { opacity: 0; transform: translateY(24px); } }
  @keyframes blink { 0%, 94%, 100% { transform: none; } 97% { transform: scaleY(.1); } }
</style>
<body class="${kind}">
<div class="stage" aria-hidden="true">${kind === "paid" ? `<div class="ring"></div>${confetti()}` : ""}
  <svg class="bot" viewBox="0 0 25 24.5"><defs><radialGradient id="p" cx="7.3" cy="6.4" r="18" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#fff"/><stop offset=".55" stop-color="#E7EBFC"/><stop offset="1" stop-color="#A4AFDD"/></radialGradient></defs><path fill="url(#p)" stroke="#17172B" stroke-width=".9" stroke-linejoin="round" d="${BODY}"/>${kind === "paid" ? GLAD : OPEN}</svg>
  ${kind === "paid" ? '<svg class="tick" viewBox="0 0 32 32"><circle cx="16" cy="16" r="14" fill="#3DDC97" stroke="#17172B" stroke-width="2.6"/><path d="M10 16.5l4.3 4.3L22.5 12" fill="none" stroke="#17172B" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"/></svg>' : ""}
</div>
<h1>${title}</h1>
<p>${line}</p>
<a href="dothis://paid">Back to DoThis bot</a>
</body>
</html>
`;
  return new Response(html, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "referrer-policy": "no-referrer",
      "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'; font-src https://dothis.bot; frame-ancestors 'none'; base-uri 'none'",
    },
  });
}
