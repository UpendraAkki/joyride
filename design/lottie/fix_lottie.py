"""Normalise Gemini-written Lottie JSON so every player reads it the same way.

Scalar keyframe values ("s": -1.5) become one-item arrays and scalar easing handles become arrays, as bodymovin
writes them. Usage: python fix_lottie.py in.json out.json
"""
import json
import sys


def arr(v):
    return v if isinstance(v, list) else [v]


def fix(node):
    if isinstance(node, dict):
        if node.get("a") == 1 and isinstance(node.get("k"), list):
            for kf in node["k"]:
                if not isinstance(kf, dict):
                    continue
                for key in ("s", "e"):
                    if key in kf and not isinstance(kf[key], (list, dict)):
                        kf[key] = [kf[key]]
                for h in ("i", "o"):
                    if isinstance(kf.get(h), dict):
                        kf[h] = {k: arr(v) for k, v in kf[h].items()}
        for v in node.values():
            fix(v)
    elif isinstance(node, list):
        for v in node:
            fix(v)


src, dst = sys.argv[1], sys.argv[2]
data = json.load(open(src, encoding="utf-8"))
fix(data)
json.dump(data, open(dst, "w", encoding="utf-8"), separators=(",", ":"))
print("ok", dst)
