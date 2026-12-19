"""DoThis bot's character: a cream cursor with eyes ("Peeky"), the app icon and its moods, as SVG.

Run:  python design/peeky.py   (writes design/peeky/*.svg and design/peeky.html)
Colours are sampled from the chosen ChatGPT logo sheet (design/logo-options.jpg).
ui/theme/Toon.kt draws the same shapes in Compose; keep them in step.
"""
from pathlib import Path

INK, CREAM, BLUSH = "#211D36", "#FDF9F8", "#FB7B4E"
SUN, LILAC, SKY, PINK, MINT = "#FDD02F", "#B380F6", "#4EADFF", "#FC517D", "#88F8C0"
SUNSET = ("#FA833F", "#FE6658", "#FC517D")
MINTSKY = ("#88F8C0", "#50D6F3")

# The cursor body in a 200 x 200 box: tip at the top left, tail notch at the bottom.
BODY = ("M60 34 C50 36 47 46 48 58 L56 150 C57 168 75 172 84 158 L99 134 L141 126 "
        "C158 123 162 106 147 97 L76 40 C71 36 66 33 60 34 Z")
# The icon's peekaboo cursor in the 108 x 108 adaptive-icon canvas, rising from the bottom edge.
PEEK = "M18 112 C25 84 37 54 47 37 Q54 26 61 37 C71 54 83 84 90 112 Z"


def grad(id_, stops, vertical=True):
    xy = 'x1="0" y1="0" x2="0" y2="1"' if vertical else 'x1="0" y1="0" x2="1" y2="1"'
    n = len(stops) - 1
    s = "".join(f'<stop offset="{i / n:.2f}" stop-color="{c}"/>' for i, c in enumerate(stops))
    return f'<linearGradient id="{id_}" {xy}>{s}</linearGradient>'


def marks(lines, color=INK, w=4):
    return "".join(f'<path d="{d}" fill="none" stroke="{color}" stroke-width="{w}" stroke-linecap="round"/>' for d in lines)


def body(eyes):
    return (f'<ellipse cx="100" cy="182" rx="46" ry="7" fill="{INK}" opacity="0.10"/>'
            f'<path d="{BODY}" fill="{CREAM}" stroke="{INK}" stroke-width="6" stroke-linejoin="round"/>' + eyes)


def oval(x, y, rx=7, ry=10):
    return f'<ellipse cx="{x}" cy="{y}" rx="{rx}" ry="{ry}" fill="{INK}"/>'


BLUSHES = f'<ellipse cx="72" cy="118" rx="7" ry="4" fill="{BLUSH}"/><ellipse cx="118" cy="112" rx="7" ry="4" fill="{BLUSH}"/>'

MOODS = {
    "hello": body(oval(80, 98) + oval(104, 94) + BLUSHES)
    + marks(["M34 30 l-10 -6", "M30 46 l-12 0", "M46 18 l-5 -10"]),
    "thinking": body(oval(78, 92, 6.5, 9) + oval(102, 88, 6.5, 9) + BLUSHES)
    + "".join(f'<circle cx="{x}" cy="30" r="6" fill="{c}"/>' for x, c in ((120, PINK), (140, LILAC), (160, SKY))),
    "working": body(oval(82, 100) + oval(106, 96)
                    + f'<path d="M72 88 L92 90 M96 86 L116 84" stroke="{INK}" stroke-width="5" stroke-linecap="round"/>' + BLUSHES)
    + marks(["M170 140 l14 0", "M166 156 l18 0", "M172 172 l10 0"]),
    "ask": body(oval(80, 98, 8, 11) + oval(106, 94, 8, 11) + BLUSHES)
    + f'<rect x="128" y="18" width="46" height="40" rx="14" fill="{SUN}" stroke="{INK}" stroke-width="5"/>'
    + marks(["M143 32 q8 -8 15 0 q3 8 -7 10 l0 3"], INK, 5) + f'<circle cx="151" cy="50" r="3" fill="{INK}"/>',
    "yay": body(marks(["M72 100 q8 -12 16 0", "M96 96 q8 -12 16 0"], INK, 5) + BLUSHES)
    + "".join(f'<rect x="{x}" y="{y}" width="8" height="14" rx="3" fill="{c}" transform="rotate({a} {x} {y})"/>'
              for x, y, c, a in ((26, 40, SUN, -20), (150, 40, PINK, 25), (170, 90, SKY, -15), (20, 110, LILAC, 30), (110, 10, MINT, 10))),
    "sleepy": body(marks(["M72 98 q8 6 16 0", "M96 94 q8 6 16 0"], INK, 5) + BLUSHES)
    + marks(["M140 40 h14 l-14 16 h14", "M164 18 h10 l-10 12 h10"], LILAC, 4),
}


def icon(bg):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="216" height="216">'
            f'<defs>{bg[0]}<clipPath id="sq"><rect width="108" height="108" rx="28"/></clipPath></defs>'
            f'<g clip-path="url(#sq)"><rect width="108" height="108" fill="{bg[1]}"/>'
            f'<path d="{PEEK}" fill="{CREAM}" stroke="{INK}" stroke-width="3.2" stroke-linejoin="round"/>'
            f'<ellipse cx="47" cy="66" rx="3.8" ry="5" fill="{INK}"/><ellipse cx="61" cy="66" rx="3.8" ry="5" fill="{INK}"/>'
            + marks(["M31 47 l5 4", "M29 57 l6 0", "M77 47 l-5 4", "M79 57 l-6 0"], INK, 2.6)
            + "</g></svg>")


ICONS = {
    "icon-sunshine": icon(("", SUN)),
    "icon-sunset": icon((grad("g1", SUNSET), "url(#g1)")),
    "icon-ink": icon(("", INK)).replace(f'stroke="{INK}" stroke-width="2.6"', f'stroke="{SUN}" stroke-width="2.6"'),
}


def main():
    root = Path(__file__).parent
    out = root / "peeky"
    out.mkdir(exist_ok=True)
    cards = []
    for name, art in MOODS.items():
        svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 200" width="200" height="200">{art}</svg>'
        (out / f"peeky-{name}.svg").write_text(svg, encoding="utf-8")
        cards.append(f'<div class="c">{svg}<b>{name}</b></div>')
    for name, svg in ICONS.items():
        (out / f"{name}.svg").write_text(svg, encoding="utf-8")
        cards.append(f'<div class="c">{svg}<b>{name}</b></div>')
    page = ("<!DOCTYPE html><html><head><meta charset='utf-8'><style>body{margin:0;font-family:sans-serif}"
            ".t{padding:24px;display:grid;grid-template-columns:repeat(auto-fill,minmax(170px,1fr));gap:14px}"
            ".l{background:#F7F5F1}.d{background:#121019;color:#fff}.c{border-radius:26px;padding:12px;text-align:center}"
            ".l .c{background:#fff}.d .c{background:#1D1A28}svg{width:150px;height:150px}b{display:block}</style></head><body>"
            f"<div class='t l'>{''.join(cards)}</div><div class='t d'>{''.join(cards)}</div></body></html>")
    (root / "peeky.html").write_text(page, encoding="utf-8")


if __name__ == "__main__":
    main()
