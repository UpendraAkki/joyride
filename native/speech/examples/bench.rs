//! bench <model.tzf> <silero_vad.onnx> <lang> <dir of 16 kHz mono 16-bit .wav> [phrase,phrase]
//! Runs the app's own dictation over recordings: "file<TAB>text" on stdout, speed on stderr. Also runs on a phone,
//! from /data/local/tmp.

use speech::listener::{Engine, Listener};
use std::time::Instant;

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let t = Instant::now();
    let engine = Engine::load(&a[1], &a[2]).expect("load");
    eprintln!("load {} ms", t.elapsed().as_millis());
    let phrases: Vec<&str> = a.get(5).map(|s| s.split(',').collect()).unwrap_or_default();
    let mut files: Vec<_> = std::fs::read_dir(&a[4]).expect("dir").map(|f| f.unwrap().path()).filter(|p| p.extension().is_some_and(|e| e == "wav")).collect();
    files.sort();
    let (mut audio, mut busy, mut worst_end) = (0.0, 0.0, 0.0f64);
    for f in files {
        let b = std::fs::read(&f).unwrap();
        let data = b.windows(4).position(|w| w == b"data").expect("data chunk") + 8;
        let mut pcm: Vec<i16> = b[data..].chunks_exact(2).map(|c| i16::from_le_bytes([c[0], c[1]])).collect();
        pcm.extend(std::iter::repeat(0).take(24000));
        let t = Instant::now();
        let mut l = Listener::new(&engine, &a[3], &phrases, true).expect("open");
        // How long after the last word it knows that the sentence is over (what the mic waits for), and its first words.
        let (mut over, mut words) = (None, None);
        for (i, c) in pcm.chunks(1600).enumerate() {
            l.push(c);
            if l.sentence_over && over.is_none() {
                over = Some(l.quiet_ms());
            } else if !l.sentence_over {
                over = None;
            }
            if words.is_none() && !l.text().is_empty() {
                words = Some((i + 1) * 100);
            }
        }
        eprintln!("{}: first words after {:?} ms of audio, sentence over after {:?} ms of quiet", f.file_name().unwrap().to_string_lossy(), words, over);
        let end = Instant::now();
        l.finish();
        worst_end = worst_end.max(end.elapsed().as_secs_f64());
        busy += t.elapsed().as_secs_f64();
        audio += pcm.len() as f64 / 16000.0;
        println!("{}\t{}", f.file_name().unwrap().to_string_lossy(), l.text());
    }
    eprintln!("{audio:.0} s of audio in {busy:.1} s: {:.1}x realtime; slowest last pass {:.0} ms", audio / busy, worst_end * 1000.0);
}
