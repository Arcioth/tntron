use std::path::Path;

pub struct BundledExtension {
    pub slug: &'static str,
    pub manifest: &'static str,
    pub main_lua: &'static str,
}

macro_rules! ext {
    ($slug:expr) => {
        BundledExtension {
            slug: $slug,
            manifest: include_str!(concat!("../../../extensions/", $slug, "/manifest.json")),
            main_lua: include_str!(concat!("../../../extensions/", $slug, "/main.lua")),
        }
    };
}

pub const BUNDLED_EXTENSIONS: &[BundledExtension] = &[
    ext!("android-link"),
    ext!("better-extensions"),
    ext!("better-folders"),
    ext!("better-home"),
    ext!("better-layouts"),
    ext!("better-library"),
    ext!("better-lyrics"),
    ext!("better-notifications"),
    ext!("better-player"),
    ext!("better-speed"),
    ext!("better-themes"),
    ext!("better-topbar"),
    ext!("better-ui"),
    ext!("better-visualizer"),
    ext!("button-packs"),
    ext!("compact-menu"),
    ext!("daetron-daeboard"),
    ext!("discord-rpc"),
    ext!("equalizer"),
    ext!("icon-packs"),
    ext!("listening-stats"),
    ext!("lyrics"),
    ext!("minecraft-link"),
    ext!("neat-facts"),
    ext!("neon-theme-pack"),
    ext!("now-playing-notify"),
    ext!("playlists"),
    ext!("popup-player"),
    ext!("queue-manager"),
    ext!("reactive-ui"),
    ext!("rss-feeds"),
    ext!("section-loop"),
    ext!("sleep-timer"),
    ext!("song-details"),
    ext!("spatial-audio"),
    ext!("theme-festival"),
    ext!("track-announcer"),
    ext!("transparency"),
    ext!("visualizer"),
    ext!("yt-dlp"),
];

/// The phone app's looks. The PC has no use for them, so it does not get them.
pub const PHONE_DESIGNS: &[BundledExtension] = &[
    ext!("design-pixel"),
    ext!("design-disc"),
    ext!("design-android"),
    ext!("design-panels"),
    ext!("design-cover"),
];

/// Seeds missing bundled extension folders into `extensions_dir` without overwriting user edits.
pub fn seed_missing_into(extensions_dir: &Path) {
    if std::fs::create_dir_all(extensions_dir).is_err() {
        return;
    }
    for b in BUNDLED_EXTENSIONS {
        if !extensions_dir.join(b.slug).exists() {
            write(extensions_dir, b);
        }
    }
}

/// Puts the current version of everything bundled into the phone app's own folder. Nobody edits
/// these there, so an update of the app is an update of them.
pub fn seed_phone_into(extensions_dir: &Path) {
    for b in PHONE_DESIGNS.iter().chain(BUNDLED_EXTENSIONS) {
        write(extensions_dir, b);
    }
}

fn write(extensions_dir: &Path, b: &BundledExtension) {
    let folder = extensions_dir.join(b.slug);
    if std::fs::create_dir_all(&folder).is_err() {
        return;
    }
    let _ = std::fs::write(folder.join("manifest.json"), b.manifest);
    let _ = std::fs::write(folder.join("main.lua"), b.main_lua);
}
