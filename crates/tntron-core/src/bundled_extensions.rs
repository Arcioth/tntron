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

/// Extensions as earlier versions brought them: a name and the [`sum`] of its two files on each line.
/// Versions from now on are noted in `.shipped` next to the extensions.
const OLDER: &str = include_str!("older_extensions.txt");

/// Puts the bundled extensions into `extensions_dir`. Missing ones are added, unless they have been there and
/// somebody took them out. Ones that are still the way an earlier version of tntron brought them are renewed, so
/// they fit this version. Whatever somebody has changed or linked to another place stays as it is.
pub fn seed_missing_into(extensions_dir: &Path) {
    let linked = |p: &Path| p.symlink_metadata().is_ok_and(|m| m.is_symlink());
    if linked(extensions_dir) || std::fs::create_dir_all(extensions_dir).is_err() {
        return;
    }
    let note = extensions_dir.join(".shipped");
    let shipped = std::fs::read_to_string(&note).unwrap_or_default();
    let mut now = String::new();
    for b in BUNDLED_EXTENSIONS {
        let folder = extensions_dir.join(b.slug);
        let line = format!("{} {:016x}", b.slug, sum(b.manifest.as_bytes(), b.main_lua.as_bytes()));
        if !folder.exists() {
            if !shipped.lines().any(|l| l.split(' ').next() == Some(b.slug)) {
                write(extensions_dir, b);
            }
        } else if ![folder.clone(), folder.join("manifest.json"), folder.join("main.lua")].iter().any(|p| linked(p)) {
            let read = |name| std::fs::read(folder.join(name)).unwrap_or_default();
            let there = format!("{} {:016x}", b.slug, sum(&read("manifest.json"), &read("main.lua")));
            if there != line && (shipped.lines().chain(OLDER.lines())).any(|known| known == there) {
                write(extensions_dir, b);
            }
        }
        now.push_str(&line);
        now.push('\n');
    }
    if now != shipped {
        let _ = std::fs::write(note, now);
    }
}

/// FNV-1a, which is all it takes to tell an untouched file from a changed one.
fn sum(manifest: &[u8], main_lua: &[u8]) -> u64 {
    (manifest.iter().chain(main_lua)).fold(0xcbf2_9ce4_8422_2325, |h, b| (h ^ u64::from(*b)).wrapping_mul(0x0100_0000_01b3))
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn renews_untouched_extensions_and_keeps_changed_ones() {
        let dir = std::env::temp_dir().join(format!("tntron_seed_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let file = |slug: &str| dir.join(slug).join("main.lua");
        let text = |slug: &str| std::fs::read_to_string(file(slug)).unwrap();
        let bundled = |slug: &str| BUNDLED_EXTENSIONS.iter().find(|b| b.slug == slug).unwrap().main_lua;

        seed_missing_into(&dir);
        assert_eq!(text("lyrics"), bundled("lyrics"));

        // As if the last version had brought other files: what it brought is renewed, the rest is not.
        std::fs::write(file("lyrics"), "-- from the last version").unwrap();
        std::fs::write(file("equalizer"), "-- my own").unwrap();
        let manifest = std::fs::read(dir.join("lyrics/manifest.json")).unwrap();
        std::fs::write(dir.join(".shipped"), format!("lyrics {:016x}\n", sum(&manifest, b"-- from the last version"))).unwrap();
        seed_missing_into(&dir);
        assert_eq!(text("lyrics"), bundled("lyrics"));
        assert_eq!(text("equalizer"), "-- my own");

        // The note now knows this version, and starting again changes nothing.
        seed_missing_into(&dir);
        assert_eq!(text("equalizer"), "-- my own");
        assert!(std::fs::read_to_string(dir.join(".shipped")).unwrap().lines().count() == BUNDLED_EXTENSIONS.len());

        // What somebody takes out stays out.
        std::fs::remove_dir_all(dir.join("neat-facts")).unwrap();
        seed_missing_into(&dir);
        assert!(!dir.join("neat-facts").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[cfg(unix)]
    #[test]
    fn leaves_linked_extensions_alone() {
        use std::os::unix::fs::symlink;
        let dir = std::env::temp_dir().join(format!("tntron_seed_links_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let (mine, exts) = (dir.join("mine"), dir.join("exts"));
        std::fs::create_dir_all(&mine).unwrap();
        std::fs::create_dir_all(exts.join("lyrics")).unwrap();
        let old = "-- from the last version";
        let lyrics = BUNDLED_EXTENSIONS.iter().find(|b| b.slug == "lyrics").unwrap();
        std::fs::write(mine.join("main.lua"), old).unwrap();
        std::fs::write(exts.join("lyrics/manifest.json"), lyrics.manifest).unwrap();
        symlink(mine.join("main.lua"), exts.join("lyrics/main.lua")).unwrap();
        std::fs::write(exts.join(".shipped"), format!("lyrics {:016x}\n", sum(lyrics.manifest.as_bytes(), old.as_bytes()))).unwrap();
        seed_missing_into(&exts);
        assert_eq!(std::fs::read_to_string(mine.join("main.lua")).unwrap(), old);

        // A whole folder that is somewhere else, for example in a copy of the repository, is not touched at all.
        symlink(&mine, dir.join("linked")).unwrap();
        seed_missing_into(&dir.join("linked"));
        assert_eq!(std::fs::read_dir(&mine).unwrap().count(), 1);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn knows_what_earlier_versions_brought() {
        assert!(OLDER.lines().filter(|l| l.starts_with("android-link ")).count() >= 2);
        assert!(OLDER.lines().all(|l| l.split_once(' ').is_some_and(|(_, h)| h.len() == 16)));
    }
}
