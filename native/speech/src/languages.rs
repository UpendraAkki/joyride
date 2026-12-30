//! Which language is being spoken, from a few seconds of it.

use tinyasr::lid::{Mode, Model};

pub struct Languages(Model);

impl Languages {
    pub fn load(model: &str, vad: &str) -> Result<Languages, String> {
        let mut m = Model::from_file(model)?;
        m.set_vad(&std::fs::read(vad).map_err(|e| format!("vad: {e}"))?)?;
        m.set_threads(2);
        Ok(Languages(m))
    }

    /// The seconds of speech in `pcm`, then the likeliest languages with their probabilities, only of `among` when
    /// that names any. None under half a second.
    pub fn of(&self, pcm: &[i16], among: &[&str]) -> Option<String> {
        let x: Vec<f32> = pcm.iter().map(|&s| s as f32 / 32768.0).collect();
        let speech = self.0.speech(&x)?;
        if speech.len() < 8_000 {
            return None;
        }
        // A language outside `among` counts for a close one in it: Urdu for Hindi.
        let p = self.0.restrict(&self.0.predict_parallel(&speech, Mode::Fast), among);
        let mut line = format!("{:.1}", speech.len() as f32 / 16_000.0);
        for (code, p) in self.0.top(&p, 10) {
            line.push_str(&format!(" {code}={p:.4}"));
        }
        Some(line)
    }
}
