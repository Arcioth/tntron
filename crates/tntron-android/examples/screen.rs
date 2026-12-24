//! Prints what the phone gets to show with every extension switched on, as JSON.
//! `cargo run -p tntron-android --example screen > screen.json`

use serde_json::{json, Value};

fn main() {
    let dir = std::env::temp_dir().join(format!("tntron_screen_{}", std::process::id()));
    let mut e = tntron_phone::Engine::open(&dir);
    let names = [("Last Tram Home", "Paper Satellites"), ("Low Orbit", "Kestrel Row"), ("Static Bloom", "Oda Lume")];
    let song = |n: usize| json!({ "title": (names[n].0), "artist": (names[n].1), "folder": "Night drive", "path": format!("/storage/emulated/0/Music/Night drive/{n}.m4a"), "duration_sec": 95.0 + 20.0 * n as f64, "is_favorite": n == 1 });
    let bands: Vec<f64> = (0..16).map(|k| 0.2 + 0.7 * ((k * 37 % 16) as f64 / 16.0)).collect();
    let playback = json!({ "playing": true, "position_sec": 41.0, "duration_sec": 115.0, "volume": 80.0, "speed": 1.0, "loop_mode": "All", "title": "Low Orbit", "artist": "Kestrel Row", "album": "Slow Light", "track_path": "/storage/emulated/0/Music/Night drive/1.m4a", "lyric": "Hold the line until the morning", "bpm": 118.0, "beat_pulse": 0.4, "bands": bands, "codec": "aac", "sample_rate_hz": 44100, "channels": 2, "lifetime_listen_sec": 72000, "lifetime_plays": 311 });
    let library = json!({ "current_dir": "/storage/emulated/0/Music/Night drive", "tracks": [song(0), song(1), song(2)], "library_tracks": [song(0), song(1), song(2)], "folders": [{ "name": "Night drive", "path": "/storage/emulated/0/Music/Night drive", "track_count": 3, "total_duration_sec": 345.0 }, { "name": "Gym", "path": "/storage/emulated/0/Music/Gym", "track_count": 2, "total_duration_sec": 400.0 }], "favorites": ["/storage/emulated/0/Music/Night drive/1.m4a"], "queue": [song(2)] });
    let mut screen = json!({});
    let mut errors = Vec::new();
    for q in [json!({ "do": "start" }), json!({ "do": "enable_all", "on": true, "except": "", "playback": playback, "library": library }), json!({ "do": "tick" }), json!({ "do": "tick" })] {
        let a: Value = serde_json::from_slice(&e.call(q.to_string().as_bytes())).expect("an answer");
        if let Some(x) = a.get("error") {
            errors.push(x.to_string());
        }
        for (part, v) in a["ui"].as_object().into_iter().flatten() {
            screen[part.as_str()] = v.clone();
        }
    }
    println!("{screen}");
    drop(e);
    let _ = std::fs::remove_dir_all(&dir);
    assert!(errors.is_empty(), "{errors:?}");
}
