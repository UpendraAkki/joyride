"""One drawing of every icon: reads the app's icons (ui/theme/Icons.kt), writes the sheet to judge them by eye
(icons.html, next to this file) and the widgets' and notifications' drawables. Run it after a change to Icons.kt:

    python bench/screens/icons.py
"""
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parents[2]
KOTLIN = ROOT / "app/src/main/java/com/phoneuse/ui/theme/Icons.kt"
DRAWABLES = ROOT / "app/src/main/res/drawable"
SHEET = pathlib.Path(__file__).with_name("icons.html")
LINE = 2.4


def num(value):
    text = f"{value:.3f}".rstrip("0").rstrip(".")
    return "0" if text in ("-0", "") else text


def dot(cx, cy, r):
    n = num
    return f"M{n(cx - r)} {n(cy)}a{n(r)} {n(r)} 0 1 0 {n(2 * r)} 0a{n(r)} {n(r)} 0 1 0 {n(-2 * r)} 0Z"


def box(x, y, w, h, r):
    n, q = num, num(r)
    return (f"M{n(x + r)} {n(y)}h{n(w - 2 * r)}a{q} {q} 0 0 1 {q} {q}v{n(h - 2 * r)}a{q} {q} 0 0 1 -{q} {q}"
            f"h{n(2 * r - w)}a{q} {q} 0 0 1 -{q} -{q}v{n(2 * r - h)}a{q} {q} 0 0 1 {q} -{q}Z")


def solid(path, soft=0.0):
    return path, True, soft


def line(path, width=LINE):
    return path, False, width


def icon(name, *parts):
    return parts


WORDS = {"solid": solid, "line": line, "dot": dot, "box": box, "icon": icon, "pointing": icon}

# Only the widgets show these; they are drawn here, in the same words as Icons.kt.
WIDGET_ONLY = {
    "Bell": icon("bell",
                 solid("M12 2.5a6.9 6.9 0 0 0-6.9 6.9v3.1c0 .55-.18 1.1-.5 1.55l-.95 1.3A1.75 1.75 0 0 0 5.05 18.1h13.9a1.75 1.75 0 0 0 1.4-2.75l-.95-1.3a2.65 2.65 0 0 1-.5-1.55V9.4A6.9 6.9 0 0 0 12 2.5z"),
                 solid("M8.9 19.7h6.2a3.15 3.15 0 0 1-6.2 0z")),
    "Clock": icon("clock", solid(dot(12, 12, 9.75) + "M13.15 7.4v3.95l2.75 1.95a1.15 1.15 0 0 1-1.33 1.88l-3.24-2.3a1.15 1.15 0 0 1-.48-.94V7.4a1.15 1.15 0 0 1 2.3 0z")),
    "Edit": icon("edit",
                 solid("M12.75 5.95l5.3 5.3-7.9 7.9a3.4 3.4 0 0 1-1.75 .93l-3.3 .65a1.55 1.55 0 0 1-1.82-1.82l.65-3.3a3.4 3.4 0 0 1 .93-1.75z"),
                 solid("M14 4.7l1.1-1.1a3.1 3.1 0 0 1 4.4 0l.9 .9a3.1 3.1 0 0 1 0 4.4L19.3 10z")),
    "Home": icon("home", solid("M10.05 3.1a3 3 0 0 1 3.9 0l6.2 5.3a4 4 0 0 1 1.4 3.05v6.05a4 4 0 0 1-4 4h-2.2a.6 .6 0 0 1-.6-.6v-4.15a2.75 2.75 0 0 0-5.5 0v4.15a.6 .6 0 0 1-.6 .6h-2.2a4 4 0 0 1-4-4v-6.05a4 4 0 0 1 1.4-3.05z")),
    "Moon": icon("moon", solid("M11.35 3.6a.95 .95 0 0 0-1.05-1.4 9.75 9.75 0 1 0 11.5 11.5 .95 .95 0 0 0-1.4-1.05A6.75 6.75 0 0 1 11.35 3.6z")),
    "Open": icon("open", line("M13.75 4.5h4.75a1 1 0 0 1 1 1v4.75M18.9 5.1L11.5 12.5M9.75 5.25H8A3.25 3.25 0 0 0 4.75 8.5V16A3.25 3.25 0 0 0 8 19.25h7.5A3.25 3.25 0 0 0 18.75 16v-1.75")),
    "Refresh": icon("refresh", line("M19.4 12.6a7.45 7.45 0 1 1-2.2-5.85l2.15 2.1M19.5 4.4v3.6a1 1 0 0 1-1 1h-3.6")),
    "Reply": icon("reply", line("M9 6L4.9 10.1a1 1 0 0 0 0 1.4L9 15.6M5.5 10.8h8a5.75 5.75 0 0 1 5.75 5.75v1.7")),
    "Spark": icon("spark", solid("M10.4 3.4a1.3 1.3 0 0 1 2.45 0l1.55 4.35a3 3 0 0 0 1.82 1.82l4.35 1.55a1.3 1.3 0 0 1 0 2.45l-4.35 1.55a3 3 0 0 0-1.82 1.82l-1.55 4.35a1.3 1.3 0 0 1-2.45 0l-1.55-4.35a3 3 0 0 0-1.82-1.82l-4.35-1.55a1.3 1.3 0 0 1 0-2.45l4.35-1.55a3 3 0 0 0 1.82-1.82z")),
}

DRAWN = {
    "ic_widget_add": "Plus", "ic_widget_bell": "Bell", "ic_widget_bolt": "Bolt", "ic_widget_clock": "Clock",
    "ic_widget_edit": "Edit", "ic_widget_home": "Home", "ic_widget_mic": "Mic", "ic_widget_moon": "Moon",
    "ic_widget_open": "Open", "ic_widget_play": "Play", "ic_widget_refresh": "Refresh", "ic_widget_reply": "Reply",
    "ic_widget_search": "Search", "ic_widget_spark": "Spark", "ic_stat_reminder": "Bell",
}


def read():
    source = KOTLIN.read_text(encoding="utf-8")
    icons = {}
    for name in re.findall(r"^    val (\w+) by lazy", source, re.M):
        at = re.compile(r"(icon|pointing)\(").search(source, source.index(f"val {name} by lazy")).start()
        depth, end, quoted = 0, at, False
        while True:
            c = source[end]
            if c == '"':
                quoted = not quoted
            elif not quoted and c == "(":
                depth += 1
            elif not quoted and c == ")":
                depth -= 1
                if depth == 0:
                    break
            end += 1
        # Kotlin's numbers end in f; the rest of the words are the same in both languages.
        pieces = source[at:end + 1].split('"')
        words = '"'.join(part if i % 2 else re.sub(r"(\d)f\b", r"\1", part) for i, part in enumerate(pieces))
        icons[name] = eval(words, {"__builtins__": {}}, WORDS)
    return icons


def svg(parts, size, extra=""):
    drawn = ""
    for path, filled, width in parts:
        stroke = f' stroke="currentColor" stroke-width="{num(width)}" stroke-linecap="round" stroke-linejoin="round"' if width else ""
        drawn += f'<path d="{path}" fill="{"currentColor" if filled else "none"}" fill-rule="evenodd"{stroke}/>'
    return f'<svg width="{size}" height="{size}" viewBox="0 0 24 24"{extra}>{drawn}</svg>'


def drawable(parts):
    out = ['<?xml version="1.0" encoding="utf-8"?>', "<!-- Written by bench/screens/icons.py from the app's own icons (ui/theme/Icons.kt). -->",
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"', '    android:width="24dp"', '    android:height="24dp"',
           '    android:viewportWidth="24"', '    android:viewportHeight="24">']
    for path, filled, width in parts:
        out.append("    <path")
        if filled:
            out += ['        android:fillColor="#FFFFFFFF"', '        android:fillType="evenOdd"']
        if width:
            out += ['        android:strokeColor="#FFFFFFFF"', f'        android:strokeWidth="{num(width)}"',
                    '        android:strokeLineCap="round"', '        android:strokeLineJoin="round"']
        out.append(f'        android:pathData="{path}" />')
    return "\n".join(out + ["</vector>", ""])


def sheet(icons):
    def row(names, mark=None):
        cells = ""
        for name in names:
            sizes = "".join(svg(icons[name], s) for s in (16, 18, 20, 24, 28))
            cells += f'<figure><div class="big">{svg(icons[name], 72)}</div><div class="sizes">{sizes}</div><figcaption>{name}</figcaption></figure>'
        return f'<div class="grid">{cells}</div>'

    def tile(name, back, ink, size=22, box_=44, radius=14):
        return f'<span class="tile" style="width:{box_}px;height:{box_}px;border-radius:{radius}px;background:{back};color:{ink}">{svg(icons[name], size)}</span>'

    def uses(dark):
        ink, surface, blue, red = ("#F2F2F4", "#26262B", "#2F80ED", "#FF6B5E") if dark else ("#1B1B1F", "#FFFFFF", "#2F80ED", "#E5484D")
        tiles = "".join(tile(n, b, i) for n, b, i in (
            ("Bolt", "#FFE7B8", "#9A5B00"), ("Pin", "#FFD9D4", "#B3261E"), ("Calendar", "#D6E6FF", "#1B5FBF"), ("Route", "#D3F2DF", "#16703D"),
            ("Lines", "#E8DDFF", "#5B36B5"), ("Bubble", "#D6E6FF", "#1B5FBF"), ("Photo", "#FFE0F0", "#A8246B"), ("Folder", "#FFF0C7", "#8A5A00"),
            ("Camera", surface, ink), ("Screen", surface, ink), ("File", surface, ink), ("Lock", "#E8DDFF", "#5B36B5"), ("Shield", "#D3F2DF", "#16703D"),
            ("Star", "#FFF0C7", "#8A5A00"), ("Key", "#FFE7B8", "#9A5B00"), ("Endless", "#D6E6FF", "#1B5FBF"), ("Block", "#FFD9D4", "#B3261E")))
        buttons = "".join(tile(n, b, i, s, bx, bx // 2) for n, b, i, s, bx in (
            ("Mic", blue, "#fff", 24, 56), ("Wave", blue, "#fff", 22, 48), ("Send", blue, "#fff", 18, 36), ("Stop", red, "#fff", 18, 40),
            ("Play", surface, blue, 17, 34), ("Plus", surface, ink, 20, 40), ("Close", surface, ink, 18, 36), ("Menu", surface, ink, 22, 44),
            ("Gear", surface, ink, 18, 36), ("Trash", surface, red, 18, 36), ("Plane", blue, "#fff", 18, 36), ("Phone", "#23A55A", "#fff", 20, 44),
            ("Undo", surface, ink, 18, 40), ("Check", "#23A55A", "#fff", 16, 28), ("Alert", red, "#fff", 16, 28), ("Question", surface, blue, 20, 40)))
        text = "".join(f'<span class="line">{svg(icons[n], 16)}{w}</span>' for n, w in (
            ("Check", "Done in 41 seconds"), ("Stop", "Stopped after 2 steps"), ("Step", "Opening Settings"), ("Share", "Share task"), ("Search", "3 searches"),
            ("ChevronDown", "Details"), ("Card", "Pay 12.50"), ("Copy", "Show me a task")))
        return f'<div class="uses">{tiles}</div><div class="uses">{buttons}</div><div class="uses">{text}</div>'

    names = [n for n in icons]
    page = "".join(
        f'<section class="{mode}"><h2>{mode.capitalize()}</h2>{uses(mode == "dark")}{row(names)}</section>' for mode in ("light", "dark"))
    return f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8"><title>DoThis bot icons</title>
<!-- Written by bench/screens/icons.py from ui/theme/Icons.kt; open it to judge the icons by eye. -->
<style>
body{{margin:0;font:500 13px/1.3 system-ui,"Segoe UI",sans-serif}}
section{{padding:24px 28px}} .light{{background:#F6F6F8;color:#1B1B1F}} .dark{{background:#131316;color:#F2F2F4}}
h2{{margin:0 0 14px;font-size:18px}} svg{{display:block;flex:none}}
.grid{{display:grid;grid-template-columns:repeat(8,1fr);gap:18px 12px}}
figure{{margin:0;display:flex;flex-direction:column;align-items:center;gap:8px}} figcaption{{opacity:.6;font-size:12px}}
.big{{background:color-mix(in srgb,currentColor 5%,transparent);border-radius:18px;padding:12px}}
.sizes{{display:flex;align-items:center;gap:8px}}
.uses{{display:flex;flex-wrap:wrap;align-items:center;gap:12px;margin-bottom:18px}}
.tile{{display:flex;align-items:center;justify-content:center}} .line{{display:flex;align-items:center;gap:7px;margin-right:10px}}
</style></head><body>{page}</body></html>
"""


def main():
    icons = read()
    everything = {**icons, **WIDGET_ONLY}
    SHEET.write_text(sheet(everything), encoding="utf-8", newline="\n")
    for file, name in DRAWN.items():
        (DRAWABLES / f"{file}.xml").write_text(drawable(everything[name]), encoding="utf-8", newline="\n")
    print(f"{len(icons)} icons in the app, {len(DRAWN)} drawables, {SHEET.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
