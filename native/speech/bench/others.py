"""others.py <whistle|tiny.en|base.en> <wav dir>: "file<TAB>text" from other small models, for comparison."""
import pathlib, sys, time

name, files = sys.argv[1], sorted(pathlib.Path(sys.argv[2]).glob("*.wav"))
if name == "whistle":
    import cactus
    hear = lambda f: cactus.transcribe(str(f), language="en")["text"]
else:
    from faster_whisper import WhisperModel
    model = WhisperModel(name, device="cpu", compute_type="int8")
    hear = lambda f: " ".join(s.text.strip() for s in model.transcribe(str(f), language="en")[0])
hear(files[0])
t = time.time()
for f in files:
    print(f"{f.name}\t{' '.join(hear(f).split())}")
print(f"{time.time() - t:.1f} s for {len(files)} files", file=sys.stderr)
