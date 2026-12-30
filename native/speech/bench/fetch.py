"""Fetches n Common Voice recordings of Indian English (CC0) as 16 kHz mono .wav files, with ref.tsv beside them."""
import json, pathlib, subprocess, sys, time, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor

out, n = pathlib.Path(sys.argv[1]), int(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)
API = "https://datasets-server.huggingface.co/rows?dataset=" + urllib.parse.quote("WillHeld/india_accent_cv", safe="")


def get(url):
    for wait in (1, 3, 8, 15, 0):
        try:
            return urllib.request.urlopen(url, timeout=60).read()
        except Exception:
            if not wait:
                raise
            time.sleep(wait)


# Spread over the set, five neighbours at a time, for many different speakers.
rows = []
for at in range(0, 90000, 90000 // (n // 5)):
    rows += [r["row"] for r in json.loads(get(f"{API}&config=default&split=train&offset={at}&length=5"))["rows"]]


def save(item):
    i, row = item
    raw = out / f"{i:03d}.src"
    raw.write_bytes(get(row["audio"][0]["src"]))
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", raw, "-ar", "16000", "-ac", "1", "-map_metadata", "-1", "-fflags", "+bitexact", out / f"{i:03d}.wav"], check=True)
    raw.unlink()
    return f"{i:03d}.wav\t{row['sentence']}"


with ThreadPoolExecutor(4) as pool:
    (out / "ref.tsv").write_text("\n".join(pool.map(save, enumerate(rows[:n]))) + "\n", encoding="utf-8")
print(len(rows[:n]), "recordings,", len({r["client_id"] for r in rows[:n]}), "speakers")
