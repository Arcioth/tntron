# tntron for Android

The music player for your phone and tablet, and the remote for tntron on your PC. Android 8.0 or newer.

## What it does

**Plays your music.** All songs on the phone show up by themselves, and every folder is a playlist. MP3, FLAC, AAC/M4A, OGG Vorbis, Opus and WAV, with covers, a queue, favourites, a sleep timer and A-B loops. Lock screen, headset keys, a home-screen widget and Android Auto work as you'd expect.

**Looks the way you want.** Five designs come with it: Pixel, Disc, Android, Panels and Cover. Each one is a small Lua extension that you can copy and change ([how that works](../docs/EXTENSION_GUIDE.md#11-extensions-and-designs-on-the-phone)). Colours come from tntron's 12 themes, your `.tnt` files, the cover or your wallpaper. On a tablet every design has room for the folders next to the player.

**Sounds right.** Bass, middle and treble with the PC's presets, speed, pitch and 8D. If you want ten bands, switch on the equaliser extension.

**Shows the words.** From `.lrc` files next to your songs, from inside the songs, or from the same online sources as the PC, with a translation below each line if you like.

**Controls your PC.** Tap the device name and choose your PC: the same screens now play, search and mix there, in the colours of the PC's theme. *Hand-off* moves a song from one to the other at the same second. *Play on this phone* streams a song from the PC's library over Wi-Fi without copying it.

**And more:** YouTube (search, play, save), podcasts that keep your place, listening stats, a background that moves with the beat, your Lua extensions, and the phone's screen as a live stream.

## Installing

1. On your phone, open the [releases](https://github.com/Arcioth/tntron/releases) and download `tntron-…-android.apk`.
2. Open the file. Android asks once whether your browser may install apps.

Updates are installed the same way. If Android says that the app can't be installed, the new version is signed with another key: uninstall the old one first. Your music stays; tntron's settings, favourites and statistics start fresh. **The old "tntron Remote" always has to be uninstalled first.**

**In the car:** Android Auto hides apps that don't come from the Play Store until you allow them. Open Android Auto's settings on the phone, tap **Version and permission info** ten times, then choose **Developer settings** in the menu at the top and switch on **Unknown sources**.

## Linking your PC

Open tntron on the PC. In its settings, the extension **Android & Bluetooth Link** has to be on. On the phone, open **Setup -> Linked PC**.

- **Wi-Fi**: the PC shows up by itself. The first time it shows a six-digit code, which you type into the phone. If it doesn't show up, the PC's firewall is probably in the way: tntron needs port **26263**, TCP and UDP. On NixOS:
  ```nix
  networking.firewall = { allowedTCPPorts = [ 26263 ]; allowedUDPPorts = [ 26263 ]; };
  ```
- **Bluetooth**: pair phone and PC in their settings first, then choose the PC on the same page. This controls the PC; playing its songs on the phone and hand-off to the phone need Wi-Fi or USB.
- **USB**: with USB debugging on, run `adb reverse tcp:26263 tcp:26263` on the PC and connect to `127.0.0.1`.

Links can be taken back on both sides.

## Streaming your screen

**Setup -> Stream**. For YouTube, copy the stream key from [YouTube Studio](https://studio.youtube.com/) (**Create -> Go live -> Stream**) and paste it; YouTube can take up to 24 hours to switch live streaming on for a new channel. For anything else choose **Own server** and enter its address, for example `rtmp://live.twitch.tv/app`. SRT and RTSP addresses go into the same field, without a key.

- tntron's own music is mixed into the stream directly, from the phone or from the linked PC (which needs `parec`, part of PulseAudio's tools). Sound from other apps needs Android 10 and an app that allows it.
- The song, lyrics, bars and glow can be switched on and off while you're live. Size, bitrate and orientation count from the next stream.
- The stream keeps running while you use other apps, and lowers its bitrate by itself when the connection is weak.

## Building it

Needs Rust (via `rustup`), Java 17 to 24, and the Android SDK with its NDK in `ANDROID_HOME`:

```bash
android-app/build.sh
```

This builds the Lua engine for all three kinds of processors, then the app, and puts `tntron-VERSION-android.apk` into `dist/`. Without a signing key the APK gets your debug key, which is fine for trying it out.

Every push that touches the app is built and tested on GitHub. The APK is under **Actions -> Android**, and **Android try-out** installs it on virtual phones, walks through it and keeps the pictures.

### The signing key

Phones only accept an update that is signed with the same key as the app they have. Without a permanent key, a test key signs the releases. GitHub keeps that one only for a while, so now and then an update means uninstalling the old version first. To end that, the owner of the repository makes a permanent key, once:

```bash
bash android-app/make-key.sh
```

## How it's put together

| Folder | What is in it |
|---|---|
| `core/` | Everything that doesn't need Android: themes, designs, sound filters, lyrics, feeds, the link to the PC |
| `ui/` | The screens. `Blocks.kt` draws what a design asks for, `Skin.kt` knows how each family looks |
| `player/` | Playback with Media3, the notification, Android Auto, sound effects |
| `pc/`, `remote/` | The PC as a second player: Wi-Fi, Bluetooth, USB, and the screen stream |
| `ext/` | The Lua engine from [`crates/tntron-android`](../crates/tntron-android) and what extensions ask the phone to do |
| `data/` | The phone's songs, covers, YouTube, podcasts, saved settings |
| `try/` | The scripts that walk through the app on virtual phones |

The designs in `extensions/design-*` also exist as `assets/designs.json`, so the first picture doesn't wait for the engine. After changing one:

```bash
cargo run -p tntron-core --example designs -- extensions > android-app/app/src/main/assets/designs.json
```

After adding a font or a library, run `android-app/licences.py`; it writes the texts for **About -> Licences**.
