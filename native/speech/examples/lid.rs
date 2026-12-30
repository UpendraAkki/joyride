//! lid <tinylid.bin> <silero_vad.onnx> <dir of 16 kHz mono 16-bit .wav> : which language each recording is in, after
//! the first moments of its speech (0.5 to 5 s) and after all of it. "file<TAB>seconds<TAB>ms<TAB>code=p ..." (the ten
//! likeliest of all languages) on stdout. Also runs on a phone, from /data/local/tmp.

use std::time::Instant;
use tinyasr::lid::{Mode, Model};

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let t = Instant::now();
    let mut lid = Model::from_file(&a[1]).expect("model");
    lid.set_vad(&std::fs::read(&a[2]).expect("vad")).expect("vad");
    lid.set_threads(2);
    eprintln!("load {} ms; {}", t.elapsed().as_millis(), lid.languages().join(" "));
    let mut files: Vec<_> = std::fs::read_dir(&a[3]).expect("dir").map(|f| f.unwrap().path()).filter(|p| p.extension().is_some_and(|e| e == "wav")).collect();
    files.sort();
    for f in files {
        let b = std::fs::read(&f).unwrap();
        let data = b.windows(4).position(|w| w == b"data").expect("data chunk") + 8;
        let x: Vec<f32> = b[data..].chunks_exact(2).map(|c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0).collect();
        let speech = lid.speech(&x).expect("vad");
        for seconds in [0.5, 0.75, 1.0, 1.25, 1.5, 2.0, 2.5, 3.0, 5.0, 30.0] {
            let n = ((seconds * 16000.0) as usize).min(speech.len());
            if n < 8000 || (seconds < 30.0 && n < (seconds * 16000.0) as usize) {
                continue;
            }
            let t = Instant::now();
            let p = lid.predict_parallel(&speech[..n], Mode::Fast);
            let ms = t.elapsed().as_millis();
            let top: Vec<String> = lid.top(&p, 10).iter().map(|(l, p)| format!("{l}={p:.4}")).collect();
            println!("{}\t{seconds}\t{ms}\t{}", f.file_name().unwrap().to_string_lossy(), top.join(" "));
        }
    }
}
