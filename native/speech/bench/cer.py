"""cer.py <ref.tsv> <hyp.tsv>: word and character error rates without punctuation, for any script."""
import sys, unicodedata

read = lambda p: dict(l.rstrip("\n").split("\t", 1) for l in open(p, encoding="utf-8") if "\t" in l)
norm = lambda s: " ".join("".join(c if unicodedata.category(c)[0] in "LMN" else " " for c in unicodedata.normalize("NFC", s).lower()).split())


def errors(a, b):
    d = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        last, d[0] = d[0], i
        for j, y in enumerate(b, 1):
            last, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, last + (x != y))
    return d[-1]


ref, hyp = read(sys.argv[1]), read(sys.argv[2])
we = wn = ce = cn = 0
for i, (f, r) in enumerate(ref.items()):
    r, h = norm(r), norm(hyp.get(f, ""))
    we, wn = we + errors(r.split(), h.split()), wn + len(r.split())
    ce, cn = ce + errors(r.replace(" ", ""), h.replace(" ", "")), cn + len(r.replace(" ", ""))
    if i < 4:
        print(f"  said  {r}\n  heard {h}")
print(f"words wrong {100 * we / wn:.1f}%, characters wrong {100 * ce / cn:.1f}% ({len(ref)} recordings)")
