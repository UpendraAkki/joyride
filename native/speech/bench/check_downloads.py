"""check_downloads.py <VoicePacks.kt>: every file the app downloads has the size and hash the app expects. The same
model packed twice differs: a hash taken from another copy makes the app throw away each download."""
import json, re, sys, urllib.request

kt = open(sys.argv[1], encoding="utf-8").read()
base = re.search(r'BASE = "https://huggingface.co/(.+?)/resolve/([0-9a-f]{40})/models/"', kt)
tree = urllib.request.urlopen(f"https://huggingface.co/api/models/{base[1]}/tree/{base[2]}/models", timeout=60)
there = {f["path"].split("/")[-1]: (f["size"], f["lfs"]["oid"]) for f in json.load(tree) if "lfs" in f}
wants = {f"{n}.tzf.gz": (int(b.replace("_", "")), h) for n, b, h in re.findall(r'VoicePack\("([^"]+)", ([\d_]+), "([0-9a-f]{64})"', kt)}
for name in ("VAD", "LANGUAGES"):
    file = re.search(rf'val {name} = "(.+?)"', kt)[1]
    wants[f"{file}.gz"] = (int(re.search(rf"{name}_BYTES = ([\d_]+)L", kt)[1].replace("_", "")), re.search(rf'{name}_SHA = "([0-9a-f]+)"', kt)[1])
bad = [f"{f}: the app expects {w}, the file is {there.get(f)}" for f, w in wants.items() if there.get(f) != w]
print("\n".join(bad) or f"all {len(wants)} files match")
sys.exit(bool(bad))
