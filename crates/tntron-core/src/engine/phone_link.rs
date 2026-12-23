//! Linking phones, and what they ask for beyond the usual orders.

use std::collections::HashSet;
use std::path::PathBuf;
use std::time::{Duration, Instant};

use super::{AsyncExtJob, CommandEffects, CoreState};
use crate::ipc::{IpcLibraryTrack, IpcLyricLine, IpcQueryKind, IpcResponse};
use crate::network;
use crate::phone::{random_hex, spaced, CODE_LIFE};
use crate::storage::LinkedPhone;

/// Marks jobs that a phone asked for.
pub(super) const FROM_PHONE: &str = "core.phone";

impl CoreState {
    /// Questions that also change something. Everything else is handed back.
    pub(super) fn answer_phone(&mut self, req: IpcQueryKind, fx: &mut CommandEffects) -> Result<IpcResponse, IpcQueryKind> {
        Ok(match req {
            IpcQueryKind::Pair { id, name } => self.show_code(&own_id(id, &name), &name, fx),
            IpcQueryKind::PairCode { id, code } => self.take_code(&id, &code, fx),
            IpcQueryKind::PhoneKey { id, name } => {
                let name = if name.trim().is_empty() { "A phone".to_string() } else { name.trim().chars().take(40).collect() };
                match random_hex(16) {
                    Ok(key) => {
                        self.push_toast(format!("{name} can now also reach this PC over Wi-Fi"), false);
                        self.link_phone(LinkedPhone { id: own_id(id, &name), name, key: key.clone(), since: now_sec() }, fx);
                        IpcResponse { token: Some(key), ..IpcResponse::fine() }
                    }
                    Err(e) => IpcResponse::refuse(e),
                }
            }
            IpcQueryKind::Unlink { key } => {
                let id = self.persisted.android_link.phones.iter().find(|p| !key.is_empty() && p.key == key).map(|p| p.id.clone());
                if let Some(id) = id {
                    self.forget_phone(&id, fx);
                }
                IpcResponse::fine()
            }
            IpcQueryKind::PlayYoutube { url, title, artist, position } => {
                if !is_youtube(&url) {
                    IpcResponse::refuse("This is not a YouTube page")
                } else if !network::has_ytdlp() {
                    IpcResponse::refuse("The PC needs yt-dlp to play YouTube")
                } else {
                    fx.ext_jobs.push((FROM_PHONE.into(), AsyncExtJob::YtPlay { url, title, artist, at: position.unwrap_or(0.0).max(0.0) }));
                    IpcResponse::fine()
                }
            }
            other => return Err(other),
        })
    }

    fn show_code(&mut self, id: &str, name: &str, fx: &mut CommandEffects) -> IpcResponse {
        let asked = self.android_bridge.pairing().ask(id, name, Instant::now());
        match asked {
            Ok((name, code)) => {
                self.hide_code();
                let text = format!("{name} wants to link. Code: {}", spaced(&code));
                fx.notify.push(("tntron".into(), text.clone(), CODE_LIFE.as_millis() as u32));
                self.pairing_toast = Some(self.push_toast_for(text, false, CODE_LIFE));
                self.dispatch_ext_event("phoneLink", fx);
                IpcResponse::fine()
            }
            Err(e) => IpcResponse::refuse(e),
        }
    }

    fn take_code(&mut self, id: &str, code: &str, fx: &mut CommandEffects) -> IpcResponse {
        let answered = self.android_bridge.pairing().answer(id, code, Instant::now());
        match answered {
            Ok(phone) => {
                let key = phone.key.clone();
                self.hide_code();
                self.push_toast(format!("{} is linked", phone.name), false);
                self.link_phone(phone, fx);
                IpcResponse { token: Some(key), ..IpcResponse::fine() }
            }
            Err(e) => {
                if self.android_bridge.pairing().shown(Instant::now()).is_none() {
                    self.hide_code();
                    self.dispatch_ext_event("phoneLink", fx);
                }
                IpcResponse::refuse(e)
            }
        }
    }

    fn hide_code(&mut self) {
        if let Some(id) = self.pairing_toast.take() {
            self.toasts.retain(|t| t.id != id);
        }
    }

    pub(super) fn stop_pairing(&mut self, fx: &mut CommandEffects) {
        self.android_bridge.pairing().stop();
        self.hide_code();
        self.dispatch_ext_event("phoneLink", fx);
    }

    fn link_phone(&mut self, phone: LinkedPhone, fx: &mut CommandEffects) {
        let phones = &mut self.persisted.android_link.phones;
        phones.retain(|p| p.id != phone.id);
        phones.push(phone);
        self.phones_changed(fx);
    }

    pub(super) fn forget_phone(&mut self, id: &str, fx: &mut CommandEffects) {
        let phones = &mut self.persisted.android_link.phones;
        let Some(at) = phones.iter().position(|p| p.id == id) else {
            return;
        };
        let name = phones.remove(at).name;
        self.push_toast(format!("{name} is not linked any more"), false);
        self.phones_changed(fx);
    }

    fn phones_changed(&mut self, fx: &mut CommandEffects) {
        self.android_bridge.update_config(self.persisted.android_link.clone());
        self.mark_dirty_and_save();
        self.dispatch_ext_event("phoneLink", fx);
    }

    /// The window only reads the tags of folders that are opened in it. Whoever asks from elsewhere
    /// wants titles too: these songs come first, and after the first question all the others.
    /// Returns whether some of these are still on their way; a search can also miss songs until then.
    pub(super) fn read_missing_tags(&mut self, tracks: &[IpcLibraryTrack], search: bool, fx: &mut CommandEffects) -> bool {
        let now = Instant::now();
        let mut pending = false;
        for t in tracks {
            let path = PathBuf::from(&t.path);
            if self.metadata_cache.get_immutable(&path).is_some() {
                continue;
            }
            match self.tags_asked.get(&path) {
                // Some files have no tags to read, so nobody waits for them forever.
                Some(at) => pending |= now.duration_since(*at) < Duration::from_secs(8),
                None => {
                    pending = true;
                    fx.scan_paths.push(path.clone());
                    self.tags_asked.insert(path, now);
                }
            }
        }
        if !std::mem::replace(&mut self.all_tags_asked, true) {
            let first: HashSet<PathBuf> = fx.scan_paths.iter().cloned().collect();
            let rest = self.all_library_tracks.iter().map(|t| &t.path).filter(|p| !first.contains(*p) && self.metadata_cache.get_immutable(p).is_none());
            fx.scan_paths.extend(rest.cloned());
        }
        if !fx.scan_paths.is_empty() {
            self.tags_left = (self.tags_left.0 + fx.scan_paths.len(), now);
        }
        // Files without readable tags never come, so standing still counts as done.
        pending || (search && self.tags_left.0 > 0 && self.tags_left.1.elapsed() < Duration::from_secs(3))
    }

    /// Every line that is known, not only the few around the one being sung.
    pub(super) fn all_lyrics(&self) -> Vec<IpcLyricLine> {
        self.active_lyrics
            .iter()
            .enumerate()
            .map(|(i, l)| IpcLyricLine {
                time: l.time_sec,
                text: l.text.clone(),
                translated: self.active_lyrics_translated.get(i).cloned().unwrap_or_default(),
            })
            .collect()
    }

    /// The page of the stream that plays now.
    pub fn stream_page(&self) -> Option<String> {
        let (path, page) = self.stream_from.as_ref()?;
        self.current_track.as_ref().filter(|t| t.path == *path).map(|_| page.clone())
    }

    /// Makes sure that this PC can be told apart from others.
    pub(super) fn name_this_pc(&mut self) {
        if self.persisted.android_link.pc_id.is_empty() {
            if let Ok(id) = random_hex(8) {
                self.persisted.android_link.pc_id = id;
                self.dirty_persist = true;
            }
        }
    }
}

/// Phones say who they are with a random name of their own; older ones only have the name they show.
fn own_id(id: String, name: &str) -> String {
    let id: String = id.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '-').take(64).collect();
    if id.is_empty() {
        name.trim().to_string()
    } else {
        id
    }
}

fn now_sec() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

/// Only real pages reach `yt-dlp`, never something it could take for an option.
fn is_youtube(url: &str) -> bool {
    let Some(rest) = url.strip_prefix("https://").or_else(|| url.strip_prefix("http://")) else {
        return false;
    };
    let host = rest.split(['/', '?', '#']).next().unwrap_or("").to_ascii_lowercase();
    let known = host == "youtu.be" || host == "youtube.com" || host.ends_with(".youtube.com") || host.ends_with(".youtube-nocookie.com");
    known && url.chars().all(|c| c.is_ascii_graphic())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::audio::protocol::{MpvCommand, MpvEvent};
    use crate::audio::MpvActorEvent;
    use crate::engine::CoreCommand;
    use crate::ipc::TntronStatus;
    use std::path::Path;

    fn library(name: &str) -> (PathBuf, CoreState) {
        let dir = std::env::temp_dir().join(format!("tntron_phone_{name}_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(dir.join("music/Mix")).unwrap();
        for n in ["a", "b", "c", "d"] {
            std::fs::write(dir.join(format!("music/Mix/{n}.mp3")), b"").unwrap();
        }
        let root = dir.join("music").canonicalize().unwrap();
        let s = CoreState::with_persistence(root, dir.join("state.json"));
        (dir, s)
    }

    fn ask(s: &mut CoreState, req: IpcQueryKind) -> IpcResponse {
        let (tx, mut rx) = tokio::sync::oneshot::channel();
        s.handle_command(CoreCommand::IpcQuery { req, reply: std::sync::Arc::new(std::sync::Mutex::new(Some(tx))) });
        rx.try_recv().expect("an answer")
    }

    #[test]
    fn test_a_phone_is_linked_with_the_code_on_the_screen() {
        let (dir, mut s) = library("link");
        assert_eq!(s.persisted.android_link.pc_id.len(), 16);
        assert!(ask(&mut s, IpcQueryKind::Pair { id: "p-1".into(), name: "Galaxy S21 FE".into() }).ok);
        let shown = s.android_bridge.status_snapshot().pairing.expect("a code in the panel");
        assert_eq!(shown.name, "Galaxy S21 FE");
        assert!(s.toasts.iter().any(|t| t.message.contains(&spaced(&shown.code))), "and on the screen");

        let no = ask(&mut s, IpcQueryKind::PairCode { id: "p-1".into(), code: "12".into() });
        assert_eq!((no.ok, no.token), (false, None));
        let yes = ask(&mut s, IpcQueryKind::PairCode { id: "p-1".into(), code: shown.code.clone() });
        let key = yes.token.expect("a key");
        assert!(!s.toasts.iter().any(|t| t.message.contains("Code:")), "the code is gone");
        assert!(s.android_bridge.admits(&key));
        assert!(!s.android_bridge.admits("") && !s.android_bridge.admits("other"));

        // It is still linked after a restart, and an exported file does not carry the key.
        let saved = std::fs::read_to_string(dir.join("state.json")).unwrap();
        assert!(saved.contains(&key));
        let again = CoreState::with_persistence(s.music_root.clone(), dir.join("state.json"));
        assert!(again.android_bridge.admits(&key));
        assert_eq!(again.persisted.android_link.pc_id, s.persisted.android_link.pc_id);
        assert!(!serde_json::to_string(&s.persisted.for_sharing()).unwrap().contains(&key));

        // Linking the same phone again takes the place of the old key.
        ask(&mut s, IpcQueryKind::Pair { id: "p-1".into(), name: "My phone".into() });
        let code = s.android_bridge.status_snapshot().pairing.unwrap().code;
        let new = ask(&mut s, IpcQueryKind::PairCode { id: "p-1".into(), code }).token.unwrap();
        assert!(!s.android_bridge.admits(&key) && s.android_bridge.admits(&new));
        assert_eq!(s.persisted.android_link.phones.len(), 1);

        assert!(ask(&mut s, IpcQueryKind::Unlink { key: new.clone() }).ok);
        assert!(!s.android_bridge.admits(&new));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_a_list_from_the_phone_starts_with_the_chosen_song() {
        let (dir, mut s) = library("list");
        let p = |n: &str| s_path(&dir, n);
        let list = vec![p("a"), p("c"), p("d"), PathBuf::from("/etc/hostname")];
        s.handle_command(CoreCommand::PlayList { paths: list.clone(), start: Some(p("c")), shuffle: false });
        assert_eq!(s.active_playlist.len(), 3, "nothing from outside the music folder");
        assert_eq!(s.current_track.as_ref().unwrap().path, p("c"));

        s.handle_command(CoreCommand::PlayList { paths: list, start: Some(p("d")), shuffle: true });
        assert_eq!(s.current_track.as_ref().unwrap().path, p("d"));
        assert_eq!(s.shuffle_deck.len(), 2);
        assert!(!s.shuffle_deck.contains(&2), "the first song does not come twice");
        let _ = std::fs::remove_dir_all(&dir);
    }

    fn s_path(dir: &Path, n: &str) -> PathBuf {
        dir.join(format!("music/Mix/{n}.mp3")).canonicalize().unwrap()
    }

    #[test]
    fn test_a_song_starts_in_the_middle_and_the_next_one_does_not() {
        let (dir, mut s) = library("middle");
        let fx = s.handle_command(CoreCommand::PlayPathAt { path: s_path(&dir, "b"), at: 63.5 });
        let at = |fx: &CommandEffects, c: MpvCommand| fx.mpv_cmds.iter().position(|x| *x == c);
        let start = at(&fx, MpvCommand::StartAt(Some(63.5))).expect("a start position");
        let load = fx.mpv_cmds.iter().position(|c| matches!(c, MpvCommand::LoadFile { .. })).unwrap();
        assert!(start < load);
        assert!((s.clock.now() - 63.5).abs() < 0.5);
        let fx = s.handle_mpv_event(MpvActorEvent::Event(MpvEvent::FileLoaded));
        assert_eq!(at(&fx, MpvCommand::StartAt(None)), Some(0));
        let fx = s.handle_command(CoreCommand::NextTrack);
        assert_eq!(at(&fx, MpvCommand::StartAt(None)), None);
        assert!(s.clock.now() < 0.5);

        // Skipping on before the song was open takes the position back as well.
        s.handle_command(CoreCommand::PlayPathAt { path: s_path(&dir, "b"), at: 20.0 });
        let fx = s.handle_command(CoreCommand::NextTrack);
        assert_eq!(at(&fx, MpvCommand::StartAt(None)), Some(0));
        // A song that is not there leaves nothing behind.
        s.handle_command(CoreCommand::PlayPathAt { path: "/nowhere.mp3".into(), at: 20.0 });
        let fx = s.handle_command(CoreCommand::NextTrack);
        assert_eq!(at(&fx, MpvCommand::StartAt(Some(20.0))), None);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_the_library_comes_in_parts_and_favourites_by_themselves() {
        let (dir, mut s) = library("parts");
        let get = |offset, limit, favorites| IpcQueryKind::GetLibrary { query: None, folder: None, limit: Some(limit), offset, favorites, here: false };
        let first = ask(&mut s, get(None, 3, false)).library.unwrap();
        assert_eq!((first.tracks.len(), first.more), (3, true));
        let rest = ask(&mut s, get(Some(3), 3, false)).library.unwrap();
        assert_eq!((rest.tracks.len(), rest.more), (1, false));
        assert!(!first.tracks.iter().any(|t| t.path == rest.tracks[0].path));

        s.persisted.favorites = vec![s_path(&dir, "d"), s_path(&dir, "a")];
        let stars = ask(&mut s, get(None, 500, true)).library.unwrap();
        assert_eq!(stars.tracks.iter().map(|t| t.path.clone()).collect::<Vec<_>>(), [s_path(&dir, "d"), s_path(&dir, "a")].map(|p| p.display().to_string()));

        // An album inside a folder is a folder of its own, and some songs have no folder at all.
        let (root, mix) = (s.music_root.clone(), s.music_root.join("Mix"));
        std::fs::create_dir_all(mix.join("Album")).unwrap();
        std::fs::write(mix.join("Album/e.mp3"), b"").unwrap();
        std::fs::write(root.join("f.mp3"), b"").unwrap();
        s.refresh_all_tracks();
        let mut count = |folder: &Path, here| {
            let folder = Some(folder.display().to_string());
            let lib = ask(&mut s, IpcQueryKind::GetLibrary { query: None, folder, limit: None, offset: None, favorites: false, here }).library.unwrap();
            assert_eq!((lib.root.as_str(), lib.loose), (root.to_str().unwrap(), 1));
            lib.tracks.len()
        };
        assert_eq!((count(&mix, false), count(&mix, true), count(&mix.join("Album"), true), count(&root, true)), (5, 4, 1, 1));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_titles_are_read_for_a_phone_without_opening_the_folder() {
        let (dir, mut s) = library("tags");
        let (tx, mut rx) = tokio::sync::oneshot::channel();
        let get = |tx| CoreCommand::IpcQuery {
            req: IpcQueryKind::GetLibrary { query: None, folder: None, limit: Some(1), offset: Some(1), favorites: false, here: false },
            reply: std::sync::Arc::new(std::sync::Mutex::new(Some(tx))),
        };
        let fx = s.handle_command(get(tx));
        assert!(rx.try_recv().unwrap().library.unwrap().pending);
        assert_eq!(fx.scan_paths[0], s_path(&dir, "b"), "the one that was asked for comes first");
        assert_eq!(fx.scan_paths.len(), 4, "and the others after it, each once");

        s.apply_metadata_batch(vec![crate::library::MetadataPatch { path: s_path(&dir, "b"), title: Some("Red Kite".into()), artist: None, album: None, duration_sec: 75.0, track_number: None, sample_rate_hz: None, bitrate_kbps: None, channels: None, bpm: None }]);
        let (tx, mut rx) = tokio::sync::oneshot::channel();
        let fx = s.handle_command(get(tx));
        let lib = rx.try_recv().unwrap().library.unwrap();
        assert_eq!((lib.pending, lib.tracks[0].title.as_str(), lib.tracks[0].duration), (false, "Red Kite", 75.0));
        assert!(fx.scan_paths.is_empty());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_all_lyrics_with_their_translation() {
        let (dir, mut s) = library("words");
        std::fs::write(s_path(&dir, "a").with_extension("lrc"), "[00:01.00]Eins\n[00:02.50]Zwei\n").unwrap();
        s.handle_command(CoreCommand::PlayPath(s_path(&dir, "a")));
        s.active_lyrics_translated = vec!["One".into()];
        let l = ask(&mut s, IpcQueryKind::GetLyrics).lyrics.unwrap();
        assert_eq!(l.iter().map(|l| (l.time, l.text.as_str(), l.translated.as_str())).collect::<Vec<_>>(), [(1.0, "Eins", "One"), (2.5, "Zwei", "")]);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_streams_keep_the_page_they_came_from() {
        let (dir, mut s) = library("stream");
        s.handle_ext_async_result(crate::engine::ExtAsyncResult {
            ext_id: FROM_PHONE.into(),
            event_name: "ytPlaying".into(),
            payload: serde_json::json!({ "ok": true }),
            stream_play: Some(crate::engine::StreamPlay { url: "https://r1.example/audio".into(), title: "Live set".into(), artist: Some("Kestrel Row".into()), page: "https://www.youtube.com/watch?v=abcdefghijk".into(), at: 12.0 }),
            rescan_after: false,
        });
        let st = TntronStatus::from_state(&s);
        assert_eq!((st.title.as_str(), st.artist.as_str()), ("Live set", "Kestrel Row"));
        assert_eq!(st.page.as_deref(), Some("https://www.youtube.com/watch?v=abcdefghijk"));
        assert!((s.clock.now() - 12.0).abs() < 0.5);
        s.handle_command(CoreCommand::PlayPath(s_path(&dir, "a")));
        assert_eq!(TntronStatus::from_state(&s).page, None);

        s.handle_ext_async_result(crate::engine::ExtAsyncResult { ext_id: FROM_PHONE.into(), event_name: "ytPlaying".into(), payload: serde_json::json!({ "ok": false, "error": "no such video" }), stream_play: None, rescan_after: false });
        assert!(TntronStatus::from_state(&s).trouble.unwrap().text.contains("no such video"));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn test_only_youtube_pages_reach_the_downloader() {
        for ok in ["https://www.youtube.com/watch?v=abcdefghijk", "https://youtu.be/abcdefghijk", "https://music.youtube.com/watch?v=abcdefghijk&list=x"] {
            assert!(is_youtube(ok), "{ok}");
        }
        for no in ["--exec=rm", "file:///etc/passwd", "https://evil.example/youtube.com/", "https://notyoutube.com/x", "https://youtube.com/ --exec", ""] {
            assert!(!is_youtube(no), "{no}");
        }
    }
}
