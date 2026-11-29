# tntron Remote — Android Companion App

Native Android companion app for **tntron** (Android 8.0+ / API 26+).

## Features

- **Player**: Live album cover art, 16-band audio spectrum visualizer, seek bar, full transport controls (`Prev`, `Play/Pause`, `Next`, `Stop`, `Shuffle`, `Loop`, `Favorite`), PC volume & mute, and live synced lyrics.
- **DSP & EQ**: Playback speed (`0.25x`–`3.00x`), pitch shifting & vinyl pitch link, 6 DSP presets (`Flat`, `Bass+`, `Vocal`, `Warm`, `Rock`, `8D Spatial`), 3-band EQ (`Bass`, `Mid`, `Treble`), 8D Spatial orbit Hz, A-B loop controls, and Sleep Timer.
- **Library & Queue**: Live search across your PC music library, folder/playlist browser, play/queue actions, favorites, and active queue management.
- **Audio & Bluetooth (Issue #2)**:
  - 1-tap switch between **PC (`tntron`)** and **Android (Reverse Bluetooth A2DP)** audio sources.
  - Switch PC audio output sinks (speakers, headphones, Bluetooth earbuds) via PipeWire.
  - Connect/disconnect PC Bluetooth devices, trigger **Stream Phone -> PC (A2DP)**, control reverse-BT stream volume, and control Android AVRCP playback.
- **Screen Stream** (built on [RootEncoder](https://github.com/pedroSG94/RootEncoder)):
  - **YouTube Live built in**: pick **YouTube**, paste your stream key, go live. The app publishes to YouTube's secure RTMPS ingest with the settings YouTube expects (H.264, AAC stereo, 2-second keyframes, constant frame rate) and shows YouTube's suggested bitrate for the chosen resolution.
  - Or stream to any other **RTMP / RTMPS / RTSP / SRT** endpoint (Twitch, MediaMTX, OBS ingest, ...) with **Custom server**.
  - Runs from a foreground service, so it keeps going while you switch to a game or another app, and lowers the video bitrate by itself when the connection cannot keep up.
  - **Same music in the stream**: what `tntron` is playing on the PC is relayed to the phone and mixed into the stream's audio track, alone or together with the phone's internal audio and/or microphone.
  - **On-stream overlay, composited in the app** (no OBS needed): now-playing card with cover art and progress, live synced lyrics (with translation and the upcoming line), spectrum visualizer following the host's EQ style (`bars`, `mirrored`, `wave`, `minimal`), and bass-reactive glow / hue loop in your active theme colours. Each layer can be toggled live while streaming; a preview of the overlay is shown in the **Stream** tab.
- **Connect, Themes & Extensions**:
  - **Bluetooth Link (RFCOMM Ch 22)**: Connect directly to your paired PC over Bluetooth — no Wi-Fi, IP address, or firewall port opening needed.
  - **Live Host UI Sync**: Automatically mirrors your PC's active **tntron** theme palette (built-in & extension themes) and `ButtonPackConfig` (per-corner rounding, cyberpunk corner cuts, gradients, outlines, and glow).
  - Optional Wi-Fi LAN / USB (`adb reverse`) TCP fallback, theme switcher, Hide-UI toggle, and Lua extension manager.

## Connecting to tntron on PC

### Option A: Bluetooth Link (Recommended — Zero Config)
1. Pair your Android/HarmonyOS device with your PC via Bluetooth.
2. Open **tntron** on your PC (listens automatically on Bluetooth RFCOMM channel `22`).
3. Open **tntron Remote** on Android, grant **Nearby Devices / Bluetooth** permission when prompted, pick your PC in the **Connect** tab, and tap **Connect Bluetooth** (auto-connects on subsequent launches).

### Option B: Wi-Fi LAN or USB (`adb reverse`)
1. Open **tntron** on your PC and open **Extensions -> Android & Bluetooth Link** to see your PC's LAN IP and port (`26263`), and optionally set a Pairing PIN.
2. In **tntron Remote** -> **Connect**, enter your PC IP, port (`26263`), and PIN (if set), and tap **Connect TCP**.
   - **USB alternative**: connect via USB and run `adb reverse tcp:26263 tcp:26263` on your PC, then tap **USB (127.0.0.1)** in the app.

## Streaming Your Screen

1. Open the **Stream** tab and choose where to stream:
   - **YouTube**: in [YouTube Studio](https://studio.youtube.com/) choose **Create → Go live → Stream**, copy the **Stream key** and paste it into the app. Nothing else is needed; the ingest address (`rtmps://a.rtmps.youtube.com/live2`) is filled in for you. With YouTube's **Auto-start** on (the default) the broadcast goes live a few seconds after the app starts sending; otherwise press **Go live** in Studio. A channel must have live streaming enabled, which YouTube can take up to 24 hours to activate the first time.
   - **Custom server**: enter your ingest **Server URL** (for example `rtmp://live.twitch.tv/app`) and **Stream key**. For SRT or RTSP put the full address in the URL field and leave the key empty.
2. Pick what goes into the picture (**Now Playing**, **Lyrics**, **Visualizer**, **Reactive FX**, top or bottom) and into the sound (**PC music**, **Device audio**: internal, mic, or both).
3. Tap **Start Screen Stream** and accept Android's screen-capture prompt. Stop from the app or from the notification.

Notes:

- **PC music** is pulled from the host over the Wi-Fi/USB TCP link (port `26263`), even when the remote itself is linked over Bluetooth, so phone and PC must be on the same network (or connected through `adb reverse`). It carries everything the PC's default output is playing, captured with `parec` (PulseAudio / `pipewire-pulse`, the same package that provides `pactl`). The PC must run a `tntron` build that includes the `audio_stream` command.
- **Internal audio** needs Android 10+ and only captures apps that allow playback capture. Internal audio and microphone both require the audio-recording permission.
- A portrait stream is shown by YouTube as a vertical live; pick **Landscape** for the regular 16:9 player.
- Android grants screen capture one stream at a time: every start shows the system prompt again.
- Video settings (orientation, 480p/720p/1080p, bitrate, 30/60 fps) apply to the next stream; overlay layers and the PC music level apply immediately.

## Building from Source

```bash
cd android-app
./gradlew assembleRelease
```

Output APK: `android-app/app/build/outputs/apk/release/app-release.apk`

RootEncoder is resolved from [JitPack](https://jitpack.io) (`com.github.pedroSG94.RootEncoder:library`), so the build needs access to `jitpack.io` in addition to Google's and Maven Central's repositories. Every push that touches `android-app/` is also built by the **Android APK** GitHub Actions workflow, which uploads the APK as a workflow artifact.
