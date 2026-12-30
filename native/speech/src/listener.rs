//! One dictation: audio in, the text so far and how long it has been quiet out.

use tinyasr::{Event, Models, Options, Session, Vad, VadState, Word};

const VAD_CHUNK: usize = 512;
const SPEECH: f32 = 0.5;
const SILENCE: f32 = 0.35;
/// Audio kept from before the first word (0.8 s), so its first sound is not lost.
const BEFORE: usize = 12_800;

/// The loaded model files. Read-only, so it can serve one dictation after another.
pub struct Engine {
    models: Models,
    vad: Vad,
}

impl Engine {
    pub fn load(asr: &str, vad: &str) -> Result<Engine, String> {
        let bytes = std::fs::read(vad).map_err(|e| format!("vad: {e}"))?;
        let mut models = Models::load_file(asr, vad)?;
        let big = pin_to_big_cores();
        if big > 1 {
            models.set_threads(big.min(4));
        }
        Ok(Engine { models, vad: Vad::from_onnx(&bytes)? })
    }
}

pub struct Listener<'e> {
    engine: &'e Engine,
    session: Session<'e>,
    vad: VadState,
    pending: Vec<f32>,
    /// What came before anyone spoke. Until then only the small voice detector runs: Live listens for hours.
    held: Vec<f32>,
    /// Words that no longer change, and the ones that still may.
    fixed: String,
    open: String,
    pub spoke: bool,
    /// The model heard the end of a sentence, and nothing was said since.
    pub sentence_over: bool,
    quiet: usize,
}

impl<'e> Listener<'e> {
    /// `low_cpu` is for phones: live text is refreshed less often, the final text is just as good.
    pub fn new(engine: &'e Engine, lang: &str, phrases: &[&str], low_cpu: bool) -> Result<Listener<'e>, String> {
        let mut session = Session::new(&engine.models, lang, Options { low_cpu, ..Options::default() })?;
        session.set_context_phrases(phrases, 0.0);
        Ok(Listener {
            engine,
            session,
            vad: VadState::new(),
            pending: Vec::new(),
            held: Vec::new(),
            fixed: String::new(),
            open: String::new(),
            spoke: false,
            sentence_over: false,
            quiet: 0,
        })
    }

    pub fn push(&mut self, pcm: &[i16]) {
        let x: Vec<f32> = pcm.iter().map(|&s| s as f32 / 32768.0).collect();
        self.pending.extend_from_slice(&x);
        let whole = self.pending.len() / VAD_CHUNK * VAD_CHUNK;
        for chunk in self.pending.drain(..whole).collect::<Vec<_>>().chunks_exact(VAD_CHUNK) {
            let p = self.engine.vad.chunk(&mut self.vad, chunk);
            if p >= SPEECH {
                self.spoke = true;
                self.sentence_over = false;
                self.quiet = 0;
            } else if p < SILENCE || self.quiet > 0 {
                self.quiet += VAD_CHUNK;
            }
        }
        self.held.extend_from_slice(&x);
        if !self.spoke {
            let old = self.held.len().saturating_sub(BEFORE);
            self.held.drain(..old);
            return;
        }
        let heard = std::mem::take(&mut self.held);
        let events = self.session.push(&heard);
        self.take(events);
    }

    /// No more audio: the last words are settled.
    pub fn finish(&mut self) {
        let events = self.session.finish();
        self.take(events);
        self.open.clear();
    }

    pub fn quiet_ms(&self) -> usize {
        self.quiet / 16
    }

    pub fn text(&self) -> String {
        let mut text = self.fixed.clone();
        if !text.is_empty() && !self.open.is_empty() {
            text.push(' ');
        }
        text.push_str(&self.open);
        one_mark(&text)
    }

    fn take(&mut self, events: Vec<Event>) {
        for event in events {
            match event {
                Event::Commit(words) => {
                    add(&mut self.fixed, &words);
                    self.open.clear();
                }
                Event::Replace(words) => {
                    self.fixed.clear();
                    add(&mut self.fixed, &words);
                }
                Event::Partial { open, tail } => {
                    self.open.clear();
                    add(&mut self.open, &open);
                    add(&mut self.open, &tail);
                }
                Event::Eou { p, .. } => self.sentence_over = p > 0.5,
            }
        }
    }
}

fn add(text: &mut String, words: &[Word]) {
    for w in words {
        if !text.is_empty() && !w.join {
            text.push(' ');
        }
        text.push_str(w.text.trim());
    }
}

/// The Indian models end sentences with leftovers after the mark ("కాదు.'.", "है।."): the first mark stays.
fn one_mark(text: &str) -> String {
    let word = |w: &str| {
        let stem = w.trim_end_matches(['.', '।', '\'', '’']);
        let marks = &w[stem.len()..];
        match marks.chars().next() {
            // "..." and "it's'" are not leftovers.
            Some(first @ ('.' | '।')) if marks.chars().any(|c| c != '.') => format!("{stem}{first}"),
            _ => w.to_string(),
        }
    };
    text.split(' ').map(word).collect::<Vec<_>>().join(" ")
}

/// Keeps the calling thread, and the helpers it starts, on the fastest cores: a step split over fast and slow cores
/// waits for the slow ones. Returns how many there are, 0 when unknown.
#[cfg(any(target_os = "android", target_os = "linux"))]
fn pin_to_big_cores() -> usize {
    let caps: Vec<u32> = (0..64)
        .map_while(|n| std::fs::read_to_string(format!("/sys/devices/system/cpu/cpu{n}/cpu_capacity")).ok())
        .map(|s| s.trim().parse().unwrap_or(0))
        .collect();
    let max = caps.iter().copied().max().unwrap_or(0);
    if max == 0 {
        return 0;
    }
    // SAFETY: a zeroed cpu_set_t is an empty set, and every index is below CPU_SETSIZE.
    unsafe {
        let mut set: libc::cpu_set_t = std::mem::zeroed();
        let mut big = 0;
        for (n, cap) in caps.iter().enumerate() {
            if cap * 10 >= max * 9 {
                libc::CPU_SET(n, &mut set);
                big += 1;
            }
        }
        if libc::sched_setaffinity(0, std::mem::size_of::<libc::cpu_set_t>(), &set) == 0 { big } else { 0 }
    }
}

#[cfg(not(any(target_os = "android", target_os = "linux")))]
fn pin_to_big_cores() -> usize {
    0
}

#[cfg(test)]
mod tests {
    use super::one_mark;

    #[test]
    fn leftovers_after_a_mark_go() {
        assert_eq!(one_mark("న్యాయం కాదు.'."), "న్యాయం కాదు.");
        assert_eq!(one_mark("ਹੈ।. నేను.' yes"), "ਹੈ। నేను. yes");
        assert_eq!(one_mark("Wait... the boys' room, 3.5 है।"), "Wait... the boys' room, 3.5 है।");
    }
}
