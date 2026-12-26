//! The extension engine of the PC for the phone app: Lua files go in, what they show and ask for comes out.
//!
//! The app talks to it in JSON, one question at a time. Everything that happens on the phone itself (playing,
//! the web, messages) is done by the app; storage and the files of extensions are kept here.

use std::collections::{BTreeSet, HashMap};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use tntron_core::bundled_extensions::{seed_phone_into, BUNDLED_EXTENSIONS, PHONE_DESIGNS};
use tntron_core::extensions::ExtensionHost;
use tntron_core::{ExtHostCommand, ExtLibraryCtx, ExtPlaybackCtx, ExtensionManifest};

#[cfg(target_os = "android")]
mod jni;

#[derive(Deserialize)]
struct Ask {
    /// The player as it is now, and the songs whenever they changed.
    playback: Option<ExtPlaybackCtx>,
    library: Option<ExtLibraryCtx>,
    #[serde(flatten)]
    what: What,
}

#[derive(Deserialize)]
#[serde(tag = "do", rename_all = "snake_case")]
enum What {
    Start,
    Tick,
    Event { name: String },
    /// The answer to something an extension asked the web for.
    Answer { ext: String, name: String, payload: Value },
    Action { ext: String, id: String, #[serde(default)] value: Value },
    Enable { id: String, on: bool },
    EnableAll { on: bool, except: String },
    Add { slug: String, manifest: String, lua: String },
    Remove { id: String },
    Save,
}

/// Which extensions are on. `known` are designs that were offered once, so new ones start switched on.
#[derive(Default, Serialize, Deserialize)]
#[serde(default)]
struct Choice {
    on: Vec<String>,
    known: BTreeSet<String>,
}

type Commands = Vec<(String, ExtHostCommand)>;

pub struct Engine {
    host: ExtensionHost,
    dir: PathBuf,
    choice: Choice,
    storage: HashMap<String, HashMap<String, Value>>,
    /// Since when something in `storage` waits to be written.
    unsaved: Option<Instant>,
    playback: ExtPlaybackCtx,
    library: Arc<ExtLibraryCtx>,
    /// What the app was last told about each part of the screen.
    shown: Map<String, Value>,
}

fn read<T: for<'a> Deserialize<'a> + Default>(file: &Path) -> T {
    std::fs::read(file).ok().and_then(|t| serde_json::from_slice(&t).ok()).unwrap_or_default()
}

/// The file is either the old or the new one, never half of it.
fn write<T: Serialize>(file: &Path, what: &T) {
    let new = file.with_extension("new");
    if serde_json::to_vec(what).is_ok_and(|t| std::fs::write(&new, t).is_ok()) {
        let _ = std::fs::rename(&new, file);
    }
}

/// Without any other permission an extension can only bring looks and colours.
fn only_looks(permissions: &[String]) -> bool {
    permissions.iter().all(|p| p == "designs:register" || p == "themes:register")
}

fn is_bundled(slug: &str) -> bool {
    PHONE_DESIGNS.iter().chain(BUNDLED_EXTENSIONS).any(|b| b.slug == slug)
}

impl Engine {
    /// `dir` belongs to the engine; everything it keeps is in there.
    pub fn open(dir: &Path) -> Self {
        let _ = std::fs::create_dir_all(dir);
        // Extensions that read and write .tnt files find them where the PC has them, below this folder.
        std::env::set_var("XDG_CONFIG_HOME", dir);
        Self {
            host: ExtensionHost::on_platform("android"),
            choice: read(&dir.join("enabled.json")),
            storage: read(&dir.join("storage.json")),
            dir: dir.to_path_buf(),
            unsaved: None,
            playback: ExtPlaybackCtx::default(),
            library: Arc::default(),
            shown: Map::new(),
        }
    }

    fn extensions(&self) -> PathBuf {
        self.dir.join("extensions")
    }

    /// Answers a question in JSON. `ui` only holds what is different on the screen now.
    pub fn call(&mut self, question: &[u8]) -> Vec<u8> {
        let ask: Ask = match serde_json::from_slice(question) {
            Ok(a) => a,
            Err(e) => return json!({ "error": format!("bad question: {e}") }).to_string().into_bytes(),
        };
        if let Some(p) = ask.playback {
            self.playback = p;
        }
        // Those that start now get the songs along the way.
        let tell = ask.library.is_some() && !matches!(ask.what, What::Start);
        if let Some(l) = ask.library {
            self.library = Arc::new(l);
        }
        let mut error = None;
        let mut commands = match self.run(ask.what) {
            Ok(c) => c,
            Err(e) => {
                error = Some(e);
                Vec::new()
            }
        };
        if tell {
            commands.extend(self.host.dispatch_event("libraryChange", &self.playback, &self.library, &self.storage));
        }
        let mut out = json!({ "commands": self.keep(commands) });
        if let Some(e) = error {
            out["error"] = e.into();
        }
        let mut new = Map::new();
        for (part, v) in self.ui() {
            if self.shown.get(&part) != Some(&v) {
                self.shown.insert(part.clone(), v.clone());
                new.insert(part, v);
            }
        }
        if !new.is_empty() {
            out["ui"] = new.into();
        }
        self.save(false);
        out.to_string().into_bytes()
    }

    fn run(&mut self, what: What) -> Result<Commands, String> {
        let (host, pb, lib, st) = (&mut self.host, &self.playback, &self.library, &self.storage);
        Ok(match what {
            What::Start => self.start(None),
            What::Tick => host.dispatch_tick(pb, lib, st),
            What::Event { name } => host.dispatch_event(&name, pb, lib, st),
            What::Answer { ext, name, payload } => host.dispatch_event_to_ext(&ext, &name, payload, pb, lib, st),
            What::Action { ext, id, value } => host.dispatch_action(&ext, &id, value, pb, lib, st),
            What::Enable { id, on } => self.enable(&id, on),
            What::EnableAll { on, except } => {
                let all: Vec<String> = self.host.cards().into_iter().filter(|c| Self::here(&c.platforms) && c.id != except && !c.permissions.iter().any(|p| p == "designs:register")).map(|c| c.id).collect();
                all.iter().flat_map(|id| self.enable(id, on)).collect()
            }
            What::Add { slug, manifest, lua } => return self.add(&slug, &manifest, &lua),
            What::Remove { id } => self.remove(&id)?,
            What::Save => {
                self.save(true);
                Vec::new()
            }
        })
    }

    fn here(platforms: &[String]) -> bool {
        platforms.is_empty() || platforms.iter().any(|p| p == "android")
    }

    /// Reads every extension and starts those that are on, `new` as well.
    fn start(&mut self, new: Option<&str>) -> Commands {
        seed_phone_into(&self.extensions());
        self.host.discover(&self.extensions());
        for d in self.host.cards().iter().filter(|c| c.permissions.iter().any(|p| p == "designs:register")) {
            if self.choice.known.insert(d.id.clone()) {
                self.choice.on.push(d.id.clone());
            }
        }
        self.choice.on.extend(new.map(str::to_string));
        let commands = self.host.enable_saved(&self.choice.on, &self.playback, &self.library, &self.storage);
        self.remember(new);
        commands
    }

    fn enable(&mut self, id: &str, on: bool) -> Commands {
        let commands = if on {
            self.host.enable(id, &self.playback, &self.library, &self.storage)
        } else {
            let off = self.host.disable(id, &self.playback, &self.library, &self.storage);
            // A sound that an extension made goes with it.
            off.into_iter().map(|id| (id, ExtHostCommand::ClearAudioFilter)).collect()
        };
        self.remember(on.then_some(id));
        commands
    }

    /// Notes what is on. One that could not start stays on the list, with its error in sight.
    fn remember(&mut self, wanted: Option<&str>) {
        let running = self.host.enabled_ids();
        let failed: Vec<String> = self.host.cards().into_iter().filter(|c| c.error.is_some() && (self.choice.on.contains(&c.id) || wanted == Some(&c.id))).map(|c| c.id).collect();
        self.choice.on = running;
        for id in failed {
            if !self.choice.on.contains(&id) {
                self.choice.on.push(id);
            }
        }
        write(&self.dir.join("enabled.json"), &self.choice);
    }

    /// Takes in an extension from a file. Looks and colours are switched on at once; what can do more waits
    /// until somebody has seen it.
    fn add(&mut self, slug: &str, manifest: &str, lua: &str) -> Result<Commands, String> {
        let m: ExtensionManifest = serde_json::from_str(manifest).map_err(|e| format!("Its manifest.json cannot be read: {e}"))?;
        ExtensionHost::validate_manifest(&m)?;
        let safe = !slug.is_empty() && slug.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_') && !slug.starts_with('_');
        if !safe || Path::new(&m.main).components().count() != 1 {
            return Err("Its files have names that cannot be used".into());
        }
        // The app brings its own extensions up to date; a copy from a file would only fall behind.
        if is_bundled(slug) || self.host.cards().iter().any(|c| c.id == m.id && self.folder_of(&c.id).is_some_and(|f| is_bundled(&f))) {
            return Err("already here".into());
        }
        if let Some(old) = self.folder_of(&m.id) {
            let _ = std::fs::remove_dir_all(self.extensions().join(old));
        }
        let dir = self.extensions().join(slug);
        std::fs::create_dir_all(&dir).and_then(|()| std::fs::write(dir.join("manifest.json"), manifest)).and_then(|()| std::fs::write(dir.join(&m.main), lua)).map_err(|e| format!("There is no room for it: {e}"))?;
        Ok(self.start(only_looks(&m.permissions).then_some(m.id.as_str())))
    }

    /// The folder an extension lives in.
    fn folder_of(&self, id: &str) -> Option<String> {
        let all = std::fs::read_dir(self.extensions()).ok()?;
        all.filter_map(Result::ok).find(|e| std::fs::read(e.path().join("manifest.json")).ok().and_then(|t| serde_json::from_slice::<ExtensionManifest>(&t).ok()).is_some_and(|m| m.id == id)).map(|e| e.file_name().to_string_lossy().into_owned())
    }

    fn remove(&mut self, id: &str) -> Result<Commands, String> {
        let folder = self.folder_of(id).filter(|f| !is_bundled(f)).ok_or("This one belongs to tntron")?;
        let mut commands = self.enable(id, false);
        std::fs::remove_dir_all(self.extensions().join(folder)).map_err(|e| e.to_string())?;
        self.choice.on.retain(|x| x != id);
        self.choice.known.remove(id);
        if self.storage.remove(id).is_some() {
            self.unsaved = Some(Instant::now());
        }
        commands.extend(self.start(None));
        Ok(commands)
    }

    /// Takes out what is kept here and turns the rest into what the app has to do.
    fn keep(&mut self, commands: Commands) -> Vec<Value> {
        let mut out = Vec::new();
        for (ext, c) in commands {
            if let ExtHostCommand::StorageSet { key, value } = c {
                self.storage.entry(ext).or_default().insert(key, value);
                self.unsaved.get_or_insert_with(Instant::now);
                continue;
            }
            if let Ok(mut v) = serde_json::to_value(&c) {
                v["ext"] = ext.into();
                out.push(v);
            }
        }
        out
    }

    fn save(&mut self, now: bool) {
        if self.unsaved.is_some_and(|t| now || t.elapsed() > Duration::from_secs(2)) {
            write(&self.dir.join("storage.json"), &self.storage);
            self.unsaved = None;
        }
    }

    fn ui(&self) -> Map<String, Value> {
        let h = &self.host;
        let cards: Vec<Value> = h.cards().into_iter().map(|c| {
            json!({
                "id": c.id, "name": c.name, "about": c.description, "version": c.version, "author": c.author,
                "on": c.enabled || self.choice.on.contains(&c.id), "needs": c.requires, "error": c.error, "here": Self::here(&c.platforms),
                "own": !BUNDLED_IDS.with(|b| b.contains(&c.id)), "looks": only_looks(&c.permissions), "can": c.permissions,
            })
        }).collect();
        let badges: Vec<_> = h.topbar_slots.iter().chain(&h.player_widgets).collect();
        [("cards", json!(cards)), ("tabs", json!(h.sidebar_tabs)), ("panels", json!(h.settings_panels)), ("badges", json!(badges)), ("themes", json!(h.themes)), ("designs", json!(h.designs))]
            .into_iter().map(|(k, v)| (k.to_string(), v)).collect()
    }
}

thread_local! {
    /// What comes with the app.
    static BUNDLED_IDS: BTreeSet<String> = PHONE_DESIGNS.iter().chain(BUNDLED_EXTENSIONS)
        .filter_map(|b| serde_json::from_str::<ExtensionManifest>(b.manifest).ok()).map(|m| m.id).collect();
}

impl Drop for Engine {
    fn drop(&mut self) {
        self.save(true);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    struct Phone {
        dir: PathBuf,
        engine: Engine,
        ui: Value,
    }

    impl Phone {
        fn new(name: &str) -> Self {
            let dir = std::env::temp_dir().join(format!("tntron_engine_{name}_{}", std::process::id()));
            let _ = std::fs::remove_dir_all(&dir);
            let mut p = Self { engine: Engine::open(&dir), dir, ui: json!({}) };
            p.ask(json!({ "do": "start" }));
            p
        }

        /// What comes back, with the last known screen content in `ui`.
        fn ask(&mut self, q: Value) -> Vec<Value> {
            let mut a: Value = serde_json::from_slice(&self.engine.call(q.to_string().as_bytes())).unwrap();
            assert!(a.get("error").is_none(), "{q}: {a}");
            if let Some(Value::Object(new)) = a.get_mut("ui").map(Value::take) {
                for (part, v) in new {
                    self.ui[part.as_str()] = v;
                }
            }
            a["commands"].as_array().unwrap().clone()
        }

        fn fails(&mut self, q: Value) -> String {
            let a: Value = serde_json::from_slice(&self.engine.call(q.to_string().as_bytes())).unwrap();
            a["error"].as_str().expect("an error").to_string()
        }

        fn again(self) -> Self {
            let dir = self.dir.clone();
            drop(self);
            let mut p = Self { engine: Engine::open(&dir), dir, ui: json!({}) };
            p.ask(json!({ "do": "start" }));
            p
        }

        fn card(&self, id: &str) -> &Value {
            self.ui["cards"].as_array().unwrap().iter().find(|c| c["id"] == id).unwrap()
        }

        fn list(&self, what: &str, key: &str) -> Vec<String> {
            self.ui[what].as_array().unwrap().iter().map(|x| x[key].as_str().unwrap().to_string()).collect()
        }
    }

    /// The id of the extension in this folder.
    fn id(slug: &str) -> String {
        let b = PHONE_DESIGNS.iter().chain(BUNDLED_EXTENSIONS).find(|b| b.slug == slug).unwrap();
        serde_json::from_str::<ExtensionManifest>(b.manifest).unwrap().id
    }

    fn song() -> Value {
        json!({ "playing": true, "position_sec": 41.0, "duration_sec": 200.0, "volume": 80.0, "speed": 1.0, "loop_mode": "Off", "title": "Low Orbit", "artist": "Kestrel Row", "track_path": "/storage/emulated/0/Music/Low Orbit.m4a", "bands": vec![0.5; 16], "beat_pulse": 0.4 })
    }

    fn songs() -> Value {
        json!({ "library_tracks": [{ "title": "Low Orbit", "artist": "Kestrel Row", "path": "/storage/emulated/0/Music/Low Orbit.m4a", "duration_sec": 200.0, "is_favorite": true }], "folders": [{ "name": "Music", "path": "/storage/emulated/0/Music", "track_count": 1 }], "favorites": ["/storage/emulated/0/Music/Low Orbit.m4a"] })
    }

    #[test]
    fn starts_with_the_designs_and_what_was_on() {
        let mut p = Phone::new("start");
        assert_eq!(p.list("designs", "slug"), ["android", "cover", "disc", "panels", "pixel"]);
        assert_eq!(p.card(&id("sleep-timer"))["on"], false);
        assert_eq!(p.card("tntron.android-link")["here"], false);
        // Nothing new, nothing sent.
        let quiet: Value = serde_json::from_slice(&p.engine.call(br#"{"do":"tick"}"#)).unwrap();
        assert!(quiet.get("ui").is_none());

        p.ask(json!({ "do": "enable", "id": id("sleep-timer"), "on": true }));
        p.ask(json!({ "do": "enable", "id": "tntron.design-cover", "on": false }));
        // What only runs on the PC cannot be switched on here.
        p.ask(json!({ "do": "enable", "id": "tntron.android-link", "on": true }));
        assert_eq!(p.card("tntron.android-link")["on"], false);
        // Only the part of the screen that is different comes back.
        let a: Value = serde_json::from_slice(&p.engine.call(json!({ "do": "action", "ext": id("sleep-timer"), "id": "add:5", "playback": song() }).to_string().as_bytes())).unwrap();
        assert!(a["ui"].get("panels").is_some() && a["ui"].get("designs").is_none() && a["ui"].get("themes").is_none(), "{a}");
        let p = p.again();
        assert_eq!(p.card(&id("sleep-timer"))["on"], true);
        assert_eq!(p.list("designs", "slug"), ["android", "disc", "panels", "pixel"], "a design that was switched off stays off");
        let _ = std::fs::remove_dir_all(&p.dir);
    }

    #[test]
    fn every_extension_for_the_phone_runs() {
        let mut p = Phone::new("all");
        let here: Vec<String> = p.ui["cards"].as_array().unwrap().iter().filter(|c| c["here"] == true).map(|c| c["id"].as_str().unwrap().to_string()).collect();
        assert!(here.len() > 30, "{}", here.len());
        p.ask(json!({ "do": "enable_all", "on": true, "except": "", "playback": song(), "library": songs() }));
        for _ in 0..3 {
            p.ask(json!({ "do": "tick", "playback": song() }));
        }
        p.ask(json!({ "do": "event", "name": "trackChange" }));
        p.ask(json!({ "do": "event", "name": "playbackStateChange" }));
        for c in p.ui["cards"].as_array().unwrap() {
            assert!(c["error"].is_null(), "{c}");
            assert_eq!(c["on"], c["here"], "{c}");
        }
        assert!(p.ui["tabs"].as_array().unwrap().len() > 15);
        assert!(p.ui["themes"].as_array().unwrap().len() > 5);

        // Every button, switch and slider they show can be used.
        let mut press = Vec::new();
        fn find(w: &Value, ext: &str, out: &mut Vec<(String, String, Value)>) {
            let v = match w["type"].as_str() { Some("toggle") => json!(!w["value"].as_bool().unwrap()), Some("slider") => w["max"].clone(), Some("input") => json!("text"), _ => Value::Null };
            if let Some(id) = w["id"].as_str() { out.push((ext.to_string(), id.to_string(), v)); }
            for c in w["children"].as_array().into_iter().flatten() { find(c, ext, out); }
        }
        for t in p.ui["tabs"].as_array().unwrap().iter().chain(p.ui["panels"].as_array().unwrap()) {
            for w in t["widgets"].as_array().unwrap() { find(w, t["ext_id"].as_str().unwrap(), &mut press); }
        }
        assert!(press.len() > 80, "{}", press.len());
        for (ext, id, value) in &press {
            p.ask(json!({ "do": "action", "ext": ext, "id": id, "value": value }));
            assert!(p.card(ext)["error"].is_null(), "{ext} {id}: {}", p.card(ext));
        }

        let off = p.ask(json!({ "do": "enable_all", "on": false, "except": id("equalizer") }));
        assert!(off.iter().any(|c| c["action"] == "clear_audio_filter" && c["ext"] == id("better-speed").as_str()));
        assert_eq!(p.card(&id("equalizer"))["on"], true);
        assert_eq!(p.list("designs", "slug").len(), 5, "looks are not part of all");
        let _ = std::fs::remove_dir_all(&p.dir);
    }

    /// Flips the switches one at a time, like a person does.
    #[test]
    fn each_extension_can_be_switched_on_alone() {
        let p = Phone::new("alone");
        let here: Vec<String> = p.ui["cards"].as_array().unwrap().iter().filter(|c| c["here"] == true && c["on"] == false).map(|c| c["id"].as_str().unwrap().to_string()).collect();
        let _ = std::fs::remove_dir_all(&p.dir);
        assert!(here.len() > 25, "{}", here.len());
        for i in &here {
            let mut p = Phone::new("alone");
            // Nothing plays yet and no song is known, like in the first minute.
            p.ask(json!({ "do": "enable", "id": i, "on": true, "playback": { "stopped": true, "loop_mode": "Off" }, "library": {} }));
            assert_eq!((&p.card(i)["on"], &p.card(i)["error"]), (&json!(true), &Value::Null), "{i}");
            for n in p.card(i)["needs"].as_array().unwrap().clone() {
                assert_eq!(p.card(n.as_str().unwrap())["on"], true, "{i} needs {n}");
            }
            p.ask(json!({ "do": "enable", "id": i, "on": false }));
            assert_eq!(p.card(i)["on"], false, "{i}");
            let _ = std::fs::remove_dir_all(&p.dir);
        }
    }

    /// A folder that an extension made is on its page without anything else having to happen.
    #[test]
    fn a_new_folder_shows_up_by_itself() {
        let mut p = Phone::new("folder");
        p.ask(json!({ "do": "enable", "id": id("playlists"), "on": true, "playback": song(), "library": songs() }));
        let made = p.ask(json!({ "do": "action", "ext": id("playlists"), "id": "create_pl", "value": "Road trip" }));
        assert_eq!((&made[0]["action"], &made[0]["name"]), (&json!("fs_create_folder"), &json!("Road trip")));
        let mut more = songs();
        more["folders"].as_array_mut().unwrap().push(json!({ "name": "Road trip", "path": "/storage/emulated/0/Music/Road trip", "track_count": 0 }));
        p.ask(json!({ "do": "tick", "library": more }));
        assert!(p.ui["tabs"].to_string().contains("Road trip (0)"), "{}", p.ui["tabs"]);
        let _ = std::fs::remove_dir_all(&p.dir);
    }

    #[test]
    fn answers_buttons_and_remembers() {
        let mut p = Phone::new("buttons");
        p.ask(json!({ "do": "enable", "id": id("equalizer"), "on": true, "playback": song() }));
        let panel = p.ui["tabs"].as_array().unwrap().iter().find(|t| t["ext_id"] == id("equalizer").as_str()).unwrap().to_string();
        assert!(panel.contains("slider") || panel.contains("button"), "{panel}");
        p.engine.storage.insert(id("equalizer"), HashMap::from([("kept".to_string(), json!(7))]));
        p.engine.unsaved = Some(Instant::now());
        let p = p.again();
        assert_eq!(p.engine.storage[&id("equalizer")]["kept"], 7);
        let _ = std::fs::remove_dir_all(&p.dir);
    }

    #[test]
    fn takes_extensions_from_files_and_lets_them_go() {
        let mut p = Phone::new("files");
        let looks = r##"{"id":"me.dusk","name":"Dusk","version":"1.0","main":"main.lua","permissions":["themes:register"]}"##;
        let lua = r##"function on_load() tntron.themes.register{ slug="dusk", label="Dusk", base="#101018", sidebar="#141420", main="#181826", card="#202032", card_hover="#2a2a40", text="#ffffff", text_sub="#a0a0b0", accent="#ff7a50" } end"##;
        p.ask(json!({ "do": "add", "slug": "dusk", "manifest": looks, "lua": lua }));
        assert_eq!((&p.card("me.dusk")["on"], &p.card("me.dusk")["own"]), (&json!(true), &json!(true)));
        assert!(p.list("themes", "slug").contains(&"dusk".to_string()));

        // One that can do more is only listed.
        let more = r#"{"id":"me.skipper","name":"Skipper","version":"1.0","main":"main.lua","permissions":["playback:control","ui:settings"]}"#;
        p.ask(json!({ "do": "add", "slug": "skipper", "manifest": more, "lua": "function on_action() tntron.playback.next() end" }));
        assert_eq!(p.card("me.skipper")["on"], false);
        p.ask(json!({ "do": "enable", "id": "me.skipper", "on": true }));
        let c = p.ask(json!({ "do": "action", "ext": "me.skipper", "id": "x" }));
        assert_eq!(c, [json!({ "action": "playback_next", "ext": "me.skipper" })]);

        // A newer version replaces the old one, whatever its folder is called.
        p.ask(json!({ "do": "add", "slug": "skipper-2", "manifest": more.replace("1.0", "2.0"), "lua": "x = 1" }));
        assert_eq!(p.card("me.skipper")["version"], "2.0");
        let mut p = p.again();
        assert_eq!(p.card("me.skipper")["on"], true);
        p.ask(json!({ "do": "remove", "id": "me.skipper" }));
        assert!(!p.list("cards", "id").contains(&"me.skipper".to_string()));

        let copy = json!({ "id": id("equalizer"), "name": "E", "version": "9.0", "main": "main.lua" }).to_string();
        for (slug, manifest, why) in [
            ("../up", looks, "names"), ("", looks, "names"), ("design-pixel", looks, "already here"),
            ("copy", copy.as_str(), "already here"),
            ("bad", r#"{"id":"me.bad","name":"Bad","version":"1.0","main":"../../x.lua"}"#, "escapes"), ("bad", r#"{"id":"me.bad","name":"Bad","version":"1.0","main":"deep/x.lua"}"#, "names"), ("bad", "{", "manifest"),
        ] {
            let e = p.fails(json!({ "do": "add", "slug": slug, "manifest": manifest, "lua": "x = 1" }));
            assert!(e.contains(why), "{slug}: {e}");
        }
        assert!(p.fails(json!({ "do": "remove", "id": id("equalizer") })).contains("belongs"));
        assert!(p.fails(json!({ "do": "nonsense" })).contains("bad question"));

        // A broken one says so and does not stop the others.
        let broken = r#"{"id":"me.broken","name":"Broken","version":"1.0","main":"main.lua","permissions":[]}"#;
        p.ask(json!({ "do": "add", "slug": "broken", "manifest": broken, "lua": "function on_load( oops" }));
        assert!(p.card("me.broken")["error"].as_str().unwrap().contains("syntax"));
        assert!(p.list("themes", "slug").contains(&"dusk".to_string()));
        let _ = std::fs::remove_dir_all(&p.dir);
    }
}
