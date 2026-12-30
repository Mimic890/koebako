//! Host-side smoke check: load the model and run a 16 kHz mono s16 WAV through a live session,
//! feeding it in real time (the streaming pass budgets its re-decodes by wall clock).
//!
//! cargo run --release --example host_check -- <asr.tzf> <silero_vad.onnx> <lang> <audio.wav>

use std::time::{Duration, Instant};

use koebako::Host;
use tinyasr::Models;

fn split(s: &str) -> (&str, &str) {
    s.split_once('\u{1}').unwrap_or((s, ""))
}

fn read_wav(path: &str) -> Vec<f32> {
    let b = std::fs::read(path).expect("read wav");
    assert_eq!(&b[0..4], b"RIFF");
    let mut i = 12;
    while i + 8 <= b.len() {
        let id = &b[i..i + 4];
        let len = u32::from_le_bytes(b[i + 4..i + 8].try_into().unwrap()) as usize;
        if id == b"data" {
            return b[i + 8..i + 8 + len]
                .chunks_exact(2)
                .map(|c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0)
                .collect();
        }
        i += 8 + len + (len & 1);
    }
    panic!("no data chunk");
}

fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect();
    if a.len() < 4 {
        eprintln!("usage: host_check <asr.tzf> <silero_vad.onnx> <lang> <audio.wav>");
        std::process::exit(2);
    }
    let t = Instant::now();
    let models: &'static mut Models =
        Box::leak(Box::new(Models::load_file(&a[0], &a[1]).expect("load models")));
    models.set_threads(std::thread::available_parallelism().map(|n| n.get().min(4)).unwrap_or(1));
    eprintln!("loaded in {:?}; languages: {:?}", t.elapsed(), models.langs());

    let pcm = read_wav(&a[3]);
    let secs = pcm.len() as f32 / 16000.0;
    eprintln!("audio: {secs:.2}s, lang {}", a[2]);

    let low_cpu = a.get(4).is_some_and(|s| s == "low");
    let beam: usize = a.get(5).and_then(|s| s.parse().ok()).unwrap_or(4);
    eprintln!("low_cpu={low_cpu} beam={beam}");
    let mut host = Host::new(models, &a[2], low_cpu, beam).expect("session");
    let mut text = String::new();
    let mut slowest = Duration::ZERO;
    let mut total = Duration::ZERO;
    let mut slow = 0usize;
    for chunk in pcm.chunks(1600) {
        let t = Instant::now();
        let r = host.push(chunk);
        let d = t.elapsed();
        total += d;
        if d > Duration::from_millis(150) {
            slow += 1;
        }
        slowest = slowest.max(d);
        let (delta, partial) = split(&r);
        text.push_str(delta);
        print!("\r\x1b[Kpartial: {}", text.trim());
        if !partial.is_empty() {
            print!(" {partial}");
        }
        std::thread::sleep(Duration::from_millis(100));
    }
    let r = host.finish();
    text.push_str(split(&r).0);
    println!("\nTEXT: {}", text.trim());
    eprintln!("pushes: total {total:?}, slowest {slowest:?}, >150ms: {slow}, chunks: {}", pcm.len() / 1600);
}
