//! JNI bridge between the Android app and tinyasr (vendored in third_party/tinyasr).
//!
//! `Host` owns one recognition session; the JNI wrappers box/unbox it as jlong.
//! Text goes back to Kotlin as "<committedDelta>\u{1}<partial>": one string, nothing to parse.

use std::time::Instant;

use jni::JNIEnv;
use jni::objects::{JFloatArray, JObject, JString};
use jni::sys::{jboolean, jint, jlong, jstring};
use tinyasr::{Event, Models, Options, Session};

pub const SEP: char = '\u{1}';

/// Text accumulated from tinyasr events: final words as a pending delta and the not-yet-final rest.
#[derive(Default)]
pub struct TextState {
    partial: String,
    delta: String,
    has_words: bool,
}

impl TextState {
    pub fn apply(&mut self, events: Vec<Event>) {
        for ev in events {
            match ev {
                Event::Commit(words) => {
                    for w in words {
                        if self.has_words && !w.join {
                            self.delta.push(' ');
                        }
                        self.delta.push_str(&w.text);
                        self.has_words = true;
                    }
                }
                Event::Partial { open, tail } => {
                    self.partial.clear();
                    let mut first = true;
                    for w in open.into_iter().chain(tail) {
                        if !first && !w.join {
                            self.partial.push(' ');
                        }
                        self.partial.push_str(&w.text);
                        first = false;
                    }
                }
                // Replace only comes with tinypar, which the app does not load; Eou is diagnostics.
                Event::Replace(_) | Event::Eou { .. } => {}
            }
        }
    }

    /// "delta<SEP>partial"; clears the delta.
    pub fn take(&mut self) -> String {
        format!("{}{}{}", std::mem::take(&mut self.delta), SEP, self.partial)
    }
}

pub struct Host {
    session: Session<'static>,
    text: TextState,
}

impl Host {
    pub fn new(models: &'static Models, lang: &str, low_cpu: bool, beam: usize) -> Result<Host, String> {
        let t0 = Instant::now();
        let opt = Options {
            clock: Some(Box::new(move || t0.elapsed().as_secs_f64())),
            low_cpu,
            beam,
            ..Default::default()
        };
        let session = Session::new(models, lang, opt)?;
        Ok(Host { session, text: TextState::default() })
    }

    /// Feed 16 kHz mono float samples; returns "delta<SEP>partial".
    pub fn push(&mut self, pcm: &[f32]) -> String {
        let events = self.session.push(pcm);
        self.text.apply(events);
        self.text.take()
    }

    /// End of audio: everything final.
    pub fn finish(&mut self) -> String {
        let events = self.session.finish();
        self.text.apply(events);
        self.text.take()
    }
}

fn fail(env: &mut JNIEnv, msg: &str) -> jlong {
    let _ = env.throw_new("java/lang/IllegalStateException", msg);
    0
}

fn get_string(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(String::from).unwrap_or_default()
}

fn ret(env: &mut JNIEnv, s: String) -> jstring {
    match env.new_string(s) {
        Ok(j) => j.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativeLoad(
    mut env: JNIEnv,
    _this: JObject,
    asr: JString,
    vad: JString,
) -> jlong {
    let asr = get_string(&mut env, &asr);
    let vad = get_string(&mut env, &vad);
    match Models::load_file(&asr, &vad) {
        Ok(m) => Box::into_raw(Box::new(m)) as jlong,
        Err(e) => fail(&mut env, e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativeSetThreads(
    _env: JNIEnv,
    _this: JObject,
    models: jlong,
    n: jint,
) {
    if models != 0 && n > 0 {
        let m = unsafe { &mut *(models as *mut Models) };
        m.set_threads(n as usize);
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativeNewSession(
    mut env: JNIEnv,
    _this: JObject,
    models: jlong,
    lang: JString,
    low_cpu: jboolean,
    beam: jint,
) -> jlong {
    if models == 0 {
        return fail(&mut env, "model not loaded");
    }
    let m: &'static Models = unsafe { &*(models as *const Models) };
    let lang = get_string(&mut env, &lang);
    match Host::new(m, &lang, low_cpu != 0, beam.max(1) as usize) {
        Ok(h) => Box::into_raw(Box::new(h)) as jlong,
        Err(e) => fail(&mut env, &e),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativePush(
    mut env: JNIEnv,
    _this: JObject,
    session: jlong,
    pcm: JFloatArray,
) -> jstring {
    if session == 0 {
        return std::ptr::null_mut();
    }
    let h = unsafe { &mut *(session as *mut Host) };
    let n = env.get_array_length(&pcm).unwrap_or(0) as usize;
    let mut buf = vec![0.0f32; n];
    if n > 0 && env.get_float_array_region(&pcm, 0, &mut buf).is_err() {
        return std::ptr::null_mut();
    }
    let out = h.push(&buf);
    ret(&mut env, out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativeFinish(
    mut env: JNIEnv,
    _this: JObject,
    session: jlong,
) -> jstring {
    if session == 0 {
        return std::ptr::null_mut();
    }
    let h = unsafe { &mut *(session as *mut Host) };
    let out = h.finish();
    ret(&mut env, out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativeFreeSession(
    _env: JNIEnv,
    _this: JObject,
    session: jlong,
) {
    if session != 0 {
        drop(unsafe { Box::from_raw(session as *mut Host) });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativeFreeModels(
    _env: JNIEnv,
    _this: JObject,
    models: jlong,
) {
    if models != 0 {
        drop(unsafe { Box::from_raw(models as *mut Models) });
    }
}

/// Pins the calling thread to the big cores (tinyasr.h's Android recipe) and returns how many there are (>= 1).
#[unsafe(no_mangle)]
pub extern "system" fn Java_dev_mimic_koebako_Engine_nativePinBigCores(
    _env: JNIEnv,
    _this: JObject,
) -> jint {
    pin_big_cores()
}

#[cfg(target_os = "android")]
fn pin_big_cores() -> i32 {
    let mut caps = Vec::new();
    for n in 0..64 {
        match std::fs::read_to_string(format!("/sys/devices/system/cpu/cpu{n}/cpu_capacity"))
            .ok()
            .and_then(|s| s.trim().parse::<i32>().ok())
        {
            Some(c) => caps.push(c),
            None => break,
        }
    }
    let max = caps.iter().copied().max().unwrap_or(0);
    if max <= 0 {
        return 1;
    }
    let mut set: libc::cpu_set_t = unsafe { std::mem::zeroed() };
    let bits = &mut set as *mut libc::cpu_set_t as *mut u64;
    let mut big = 0usize;
    for (i, c) in caps.iter().enumerate() {
        if *c * 10 >= max * 9 {
            unsafe { *bits.add(i / 64) |= 1u64 << (i % 64) };
            big += 1;
        }
    }
    if big == 0 {
        return 1;
    }
    unsafe { libc::sched_setaffinity(0, std::mem::size_of::<libc::cpu_set_t>(), &set) };
    big as i32
}

#[cfg(not(target_os = "android"))]
fn pin_big_cores() -> i32 {
    1
}

#[cfg(test)]
mod tests {
    use super::*;
    use tinyasr::Word;

    fn w(text: &str, join: bool) -> Word {
        Word { text: text.into(), start: 0.0, end: 1.0, join }
    }

    #[test]
    fn commit_words_get_spaces_and_joins_do_not() {
        let mut t = TextState::default();
        t.apply(vec![Event::Commit(vec![w("Привет", false)])]);
        t.apply(vec![Event::Commit(vec![w(",", true), w("мир", false)])]);
        assert_eq!(t.take(), "Привет, мир\u{1}");
    }

    #[test]
    fn take_clears_delta_but_keeps_words_state() {
        let mut t = TextState::default();
        t.apply(vec![Event::Commit(vec![w("раз", false)])]);
        assert_eq!(t.take(), "раз\u{1}");
        t.apply(vec![Event::Commit(vec![w("два", false)])]);
        assert_eq!(t.take(), " два\u{1}");
    }

    #[test]
    fn partial_replaces_previous_and_chains_open_tail() {
        let mut t = TextState::default();
        t.apply(vec![Event::Partial { open: vec![w("покажи", false)], tail: vec![w("мне", false)] }]);
        assert_eq!(t.take(), "\u{1}покажи мне");
        t.apply(vec![Event::Partial { open: vec![w("покажи", false), w("мне", false)], tail: vec![w("все", false)] }]);
        assert_eq!(t.take(), "\u{1}покажи мне все");
    }

    #[test]
    fn partial_after_commit_is_separate() {
        let mut t = TextState::default();
        t.apply(vec![Event::Commit(vec![w("Готово", false)])]);
        t.apply(vec![Event::Partial { open: vec![w("дальше", false)], tail: vec![] }]);
        assert_eq!(t.take(), "Готово\u{1}дальше");
    }

    #[test]
    fn eou_and_replace_are_ignored() {
        let mut t = TextState::default();
        t.apply(vec![Event::Eou { at: 1.0, p: 0.9 }, Event::Replace(vec![w("x", false)])]);
        assert_eq!(t.take(), "\u{1}");
    }
}
