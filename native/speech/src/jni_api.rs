//! com.phoneuse.voice.SpeechEngine. Handles are pointers; Kotlin makes every call for one from the same thread, closes
//! a dictation before its engine, and uses neither afterwards. Whatever goes wrong comes back as 0, -1 or null.

use crate::languages::Languages;
use crate::listener::{Engine, Listener};
use jni::objects::{JClass, JObjectArray, JShortArray, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};

fn guard<T>(fallback: T, body: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(body)).ok().flatten().unwrap_or(fallback)
}

#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_load(mut env: JNIEnv, _: JClass, asr: JString, vad: JString) -> jlong {
    guard(0, || {
        let asr: String = env.get_string(&asr).ok()?.into();
        let vad: String = env.get_string(&vad).ok()?.into();
        Some(Box::into_raw(Box::new(Engine::load(&asr, &vad).ok()?)) as jlong)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_unload(_: JNIEnv, _: JClass, engine: jlong) {
    if engine != 0 {
        // SAFETY: made by load, and given back once.
        guard((), || Some(drop(unsafe { Box::from_raw(engine as *mut Engine) })))
    }
}

#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_open(mut env: JNIEnv, _: JClass, engine: jlong, lang: JString, phrases: JObjectArray) -> jlong {
    guard(0, || {
        // SAFETY: a live engine; it outlives the dictation (see the top of this file).
        let engine: &'static Engine = unsafe { (engine as *const Engine).as_ref()? };
        let lang: String = env.get_string(&lang).ok()?.into();
        let mut words = Vec::new();
        for i in 0..env.get_array_length(&phrases).ok()? {
            let word = JString::from(env.get_object_array_element(&phrases, i).ok()?);
            words.push(String::from(env.get_string(&word).ok()?));
            env.delete_local_ref(word).ok()?;
        }
        let words: Vec<&str> = words.iter().map(String::as_str).collect();
        Some(Box::into_raw(Box::new(Listener::new(engine, &lang, &words, true).ok()?)) as jlong)
    })
}

/// Hears `n` more samples. Returns the quiet since the last speech in ms, times 4, plus 1 once anything was said, plus
/// 2 when the sentence sounded finished; -1 when it failed.
#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_push(env: JNIEnv, _: JClass, listener: jlong, pcm: JShortArray, n: jint) -> jint {
    guard(-1, || {
        // SAFETY: a live dictation, used by one thread.
        let l = unsafe { (listener as *mut Listener<'static>).as_mut()? };
        let mut x = vec![0i16; n.max(0) as usize];
        env.get_short_array_region(&pcm, 0, &mut x).ok()?;
        l.push(&x);
        Some(((l.quiet_ms() as jint) << 2) | l.spoke as jint | (l.sentence_over as jint) << 1)
    })
}

/// The text so far; with `finish` nonzero, the final one: the dictation is over and takes no more audio.
#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_text(env: JNIEnv, _: JClass, listener: jlong, finish: jint) -> jstring {
    guard(std::ptr::null_mut(), || {
        // SAFETY: as in push.
        let l = unsafe { (listener as *mut Listener<'static>).as_mut()? };
        if finish != 0 {
            l.finish();
        }
        Some(env.new_string(l.text()).ok()?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_close(_: JNIEnv, _: JClass, listener: jlong) {
    if listener != 0 {
        // SAFETY: made by open, and given back once.
        guard((), || Some(drop(unsafe { Box::from_raw(listener as *mut Listener<'static>) })))
    }
}

/// The model that tells languages apart.
#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_loadLanguages(mut env: JNIEnv, _: JClass, model: JString, vad: JString) -> jlong {
    guard(0, || {
        let model: String = env.get_string(&model).ok()?.into();
        let vad: String = env.get_string(&vad).ok()?.into();
        Some(Box::into_raw(Box::new(Languages::load(&model, &vad).ok()?)) as jlong)
    })
}

/// "2.4 te=0.93 kn=0.04 …": the seconds of speech in the first `n` samples, and the likeliest languages; null when it
/// failed or nobody speaks.
#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_languages(mut env: JNIEnv, _: JClass, languages: jlong, pcm: JShortArray, n: jint, among: JString) -> jstring {
    guard(std::ptr::null_mut(), || {
        // SAFETY: made by loadLanguages, and used before unloadLanguages.
        let l = unsafe { (languages as *const Languages).as_ref()? };
        let mut x = vec![0i16; n.max(0) as usize];
        env.get_short_array_region(&pcm, 0, &mut x).ok()?;
        let among: String = env.get_string(&among).ok()?.into();
        let among: Vec<&str> = among.split(',').filter(|c| !c.is_empty()).collect();
        Some(env.new_string(l.of(&x, &among)?).ok()?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_phoneuse_voice_SpeechEngine_unloadLanguages(_: JNIEnv, _: JClass, languages: jlong) {
    if languages != 0 {
        // SAFETY: made by loadLanguages, and given back once.
        guard((), || Some(drop(unsafe { Box::from_raw(languages as *mut Languages) })))
    }
}
