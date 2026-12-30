"""fleurs.py <out> <n> <config>...: n FLEURS recordings (CC BY 4.0) per language, e.g. te_in, as <out>/te/000.wav, 16 kHz
mono, with ref.tsv beside them."""
import csv, io, pathlib, subprocess, sys, tarfile, urllib.request
from concurrent.futures import ThreadPoolExecutor

out, n, configs = pathlib.Path(sys.argv[1]), int(sys.argv[2]), sys.argv[3:]
BASE = "https://huggingface.co/datasets/google/fleurs/resolve/main/data"


def fetch(config):
    folder = out / config.split("_")[0]
    folder.mkdir(parents=True, exist_ok=True)
    tsv = urllib.request.urlopen(f"{BASE}/{config}/dev.tsv", timeout=60).read().decode()
    said = {r[1]: r[2] for r in csv.reader(io.StringIO(tsv), delimiter="\t", quoting=csv.QUOTE_NONE) if len(r) > 2}
    refs = []
    # The archive is read as it comes and dropped after n recordings.
    with urllib.request.urlopen(f"{BASE}/{config}/audio/dev.tar.gz", timeout=60) as r, tarfile.open(fileobj=r, mode="r|gz") as tar:
        for f in tar:
            name = pathlib.PurePosixPath(f.name).name
            if name not in said:
                continue
            wav = folder / f"{len(refs):03d}.wav"
            subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", "-", "-ar", "16000", "-ac", "1", "-sample_fmt", "s16", "-map_metadata", "-1", "-fflags", "+bitexact", wav], input=tar.extractfile(f).read(), check=True)
            refs.append(f"{wav.name}\t{said[name]}")
            if len(refs) == n:
                break
    (folder / "ref.tsv").write_text("\n".join(refs) + "\n", encoding="utf-8")
    return f"{config}: {len(refs)}"


with ThreadPoolExecutor(6) as pool:
    print("\n".join(pool.map(fetch, configs)))
