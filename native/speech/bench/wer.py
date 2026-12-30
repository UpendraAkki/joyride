"""wer.py <ref.tsv> <hyp.tsv>: word error rate after Whisper's English normalizer, and every sentence that differs."""
import sys
from whisper_normalizer.english import EnglishTextNormalizer

norm = EnglishTextNormalizer()
read = lambda p: dict(l.rstrip("\n").split("\t", 1) for l in open(p, encoding="utf-8") if "\t" in l)


def errors(a, b):
    d = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        last, d[0] = d[0], i
        for j, y in enumerate(b, 1):
            last, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, last + (x != y))
    return d[-1]


ref, hyp = read(sys.argv[1]), read(sys.argv[2])
bad = total = exact = 0
for f, r in ref.items():
    r, h = norm(r).split(), norm(hyp.get(f, "")).split()
    e = errors(r, h)
    bad, total, exact = bad + e, total + len(r), exact + (e == 0)
    if e:
        print(f"{f} {e}\n  said  {' '.join(r)}\n  heard {' '.join(h)}")
print(f"WER {100 * bad / total:.1f}% over {total} words; {exact}/{len(ref)} sentences exactly right")
