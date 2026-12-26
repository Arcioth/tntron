//! Runs tntron without its window and with the phone link on, for trying out the phone app:
//! `XDG_CONFIG_HOME=/tmp/try cargo run -p tntron-core --example headless -- ~/Music`
//!
//! Every message tntron would show in its window is printed instead, codes for new phones too.

use tntron_core::{run_core_runtime, CoreCommand, CoreUpdate};
use tokio::sync::mpsc;

#[tokio::main]
async fn main() {
    let root = std::env::args().nth(1).map(std::path::PathBuf::from).expect("the folder with the music");
    let (cmd_tx, cmd_rx) = mpsc::channel(64);
    let (ui_tx, mut ui_rx) = mpsc::channel(64);
    tokio::spawn(run_core_runtime(root, cmd_rx, cmd_tx.clone(), ui_tx));

    let (mut asked, mut last) = (false, 0);
    let mut playing = String::new();
    while let Some(update) = ui_rx.recv().await {
        let CoreUpdate::Snapshot(s) = update else { continue };
        if !asked {
            asked = true;
            if !s.extensions.iter().any(|e| e.enabled && e.id == "tntron.android-link") {
                let _ = cmd_tx.send(CoreCommand::ToggleExtension("tntron.android-link".into())).await;
            }
            println!("tntron runs with {} songs", s.all_tracks.len());
        }
        for t in s.toasts.iter().filter(|t| t.id > last) {
            println!("message: {}", t.message);
        }
        last = s.toasts.iter().map(|t| t.id).max().unwrap_or(last).max(last);
        let now = format!("{} {:?}", s.current_track.as_ref().map(|t| t.title.as_str()).unwrap_or("nothing"), s.play_state);
        if now != playing {
            println!("now: {now} at {:.1} s", s.position_sec);
            playing = now;
        }
    }
}
