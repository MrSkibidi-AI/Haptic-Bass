# Haptic Bass

Android app that vibrates the phone in time with a song's bass, using the
flagship amplitude-controlled (LRA) haptics path first and an on/off pulse
fallback for basic (ERM) motors.

Local tracks are analyzed once, offline, into a cached 10 ms haptic timeline: a
quiet bass sustain plus short full-strength taps on kick attacks. Playback
submits one `VibrationEffect` waveform per play/seek/loop/volume change and
keeps it in sync from a media foreground service, so the screen can be off.
Songs played in **other apps** (SoundCloud, YouTube, browsers) can be followed
live from the **Live** tab: System audio uses playback capture, and Microphone
hears the speaker for apps like SoundCloud that block capture. No download.

## What's new in 0.3.2

- **Edit auto kicks**: in the Edit tab, press **Edit** next to **Auto kick** to turn
  every detected kick into a normal clip. Auto kick turns off, so you can move,
  trim or delete individual hits; **Reset** restores the automatic map.
- **Haptics survive in-app touches**: system and OEM touch ticks can cancel a
  single-client media waveform. The app now re-sends the waveform about 60 ms
  after each tap, so browsing tabs or changing a setting no longer leaves the
  rest of the song silent.
- **Stop when you leave the app**: Home/Recents back-out cancels the haptics.
  Screen-off playback in the app is unchanged and keeps vibrating.
- **Dynamic auto bass**: the bass lane follows RMS loudness with a slower attack,
  a long release and 120/400 ms edge fades, so quiet passages drop and drops hit
  instead of one constant drone.
- **Sharper kick/bass split**: kicks need a broadband attack: a 90-250 Hz body
  jump, a 1.5-6 kHz click or mid-band hit, and a clear decay. Sustained 808
  slides, swelling bass and lone hi-hats are no longer random kicks.
- 0.3.1 fixes stay: full-scale analysed hits, 20/40/140 ms kick ducking, 25% /
  100% bass/kick defaults, paused live mode, and the direct system-installer
  update flow.

## Status

Working 0.3.2, tested on a Xiaomi 12 (2201123G, Android 15 / HyperOS 3); the
OnePlus 12 (CPH2581, Android 17 / ColorOS 17) was tested for 0.3.1:

- Material 3 UI with Material You dynamic color.
- Local audio import through the system document picker (SAF), no storage permission.
- **Analyse folder**: pick a folder once and every audio file in it and its subfolders is imported and analysed in the background by up to three workers (half the CPU cores, capped). Failures are listed per track with the reason.
- Share-to-app import from Files (single or multiple audio files); shared files are copied into app storage so they keep working after the share grant expires.
- Offline bass analysis with `MediaExtractor` + `MediaCodec`; no FFmpeg, no Rust, no microphone.
- Kick-shaped haptics with two independent channels: a bass sustain and full-strength kick attacks, the same scale as a manual clip. **Kick length** (20–80 ms) and **Kick decay** (0–100%) shape every kick at playback time, so the analysis cache and your clips never have to be rewritten; 20 ms / 60% reproduces the old crisp click. Playback advances the waveform by the measured 2 ms vibrator start and the build time (both scaled by playback speed) and splits the first segment on the exact playhead so the timeline stays on the 10 ms analysis grid.
- Kick attacks are found by spectral flux in the 90-250 Hz kick band plus a 1.5-6 kHz click and a 40 ms sharpness/decay check; a sustained 808 slide or a swelling bass no longer counts. One hit per 120 ms minimum, with a 160 ms double-hit guard (a louder repeat within that window still counts). The bass ducks 20 ms before each kick, holds quiet for 40 ms, then recovers over 140 ms so the tap rises out of a quiet motor instead of sitting under the rumble. Optional **Drum-aware detection** adds a 450-1600 Hz attack check to reject bass-only peaks. The bass lane follows RMS level with a soft gate, a 1.35 contrast curve, a slower attack and a long release, plus fades at both ends of the track, so it follows the song's own loudness instead of droning at one level.
- **Tap-along recorder** on the Player tab: record your own kick times per track, with a live tap-lead adjustment; manual taps replace the auto kick channel until cleared.
- **Loop section in the Edit tab**: a yellow band over the waveform (ghosted 0–8 s until you set one) with draggable edges, a Loop chip, the exact A–B range, and **Set A**/**Set B** buttons at the playhead. The loop seeks to A when enabled, playback repeats A–B (also while you edit), and while tap recording each pass replaces the taps inside the range so passes do not pile up.
- **Export vibration JSON**: saves the exact segment timeline playback would send, plus the manual taps, clips (with ids), gains, kick shaping and sync settings, through the system file picker.
- **Import vibration JSON** next to Export in both Edit and Player: restores the file's taps, clips, BPM override and auto flags, then rebuilds playback. Settings and gains are deliberately ignored so the receiving device keeps its own output calibration.
- **Player queue**: **Play all** from the Library, next/previous in the Player, and automatic advance at the end of a track.
- **Live mode** (Settings > Experimental for now) for other apps with two sources and a per-source kick mode. System audio can enable kicks; microphone defaults to bass only because the mic also hears the motor, and a **sensitivity** slider and 120 ms refractory gap keep machine-gun taps down. **System audio** uses Android playback capture (`MediaProjection` + `AudioPlaybackCapture`, Android 12+) for YouTube, browsers and most players. **Microphone** records the phone speaker (with `RECORD_AUDIO`) for SoundCloud, whose manifest sets `allowAudioPlaybackCapture=false`. Both feed the same streaming analyzer: 10 ms frames, 20 ms haptic chunks and a user-tunable **live sync** delay. Starting live pauses the in-app player. A foreground service keeps it running with the screen off; the level bar and kick counter show what is being heard. Rolling level normalization plus a slowly decaying peak keeps the bass calibration warm across pauses and track changes, so the next song starts at the right strength ("pre-loaded") rather than re-learning from silence. The mic source is the speaker, not a recording: keep media volume up and use the phone speaker, not headphones. DRM audio stays silent.
- **Auto-detected lanes in the editor**: faint kick onset ticks and a thin bass-level line are drawn behind your clips, so you can see what **Auto kick**/**Auto bass** will play and line manual clips up with the analysis. Press **Edit** next to **Auto kick** to turn the detected kicks into normal clips you can move or delete; Auto kick switches off and Reset restores the automatic map.
- **Edit tab timeline** (CapCut-style): full-song **bass-band waveform** (≤120 Hz), a **VIBE strip** that previews the composed kick/bass intensity per frame with the current gains and kick shape, play/stop, zoom buttons and **pinch zoom**, a playhead, and separate kick and bass lanes. Add a kick, a **Spam** bar (16 kicks on 1/16), or a 4 s bass clip at the playhead (the kick uses the tap-lead calibration and snaps to the 1/16 grid while Snap is on), drag the playhead dot at the top to scrub, drag anywhere else to pan the timeline, drag clips to slide (snapped to 1/16 when the pin is lit), drag their edges to trim, and tap one for intensity, kick repeat (one hit, 1/4, 1/8, 1/16 on the track BPM), bass fades, and delete. Bass clips render as a gradient and their fades use a smooth ease-in/ease-out curve. Drag the yellow loop edges to resize the section. **Auto kick** and **Auto bass** mix the analyzed hits with your clips; turn either off to hear only your edits. The **1×** button cycles 0.5× and 0.25× slow preview (haptics slow with it and normal speed returns when you leave Edit). The track BPM is detected automatically; ±1 overrides it and **Auto** restores detection. Rotating to landscape hides the app bars and title so only the editor shows; rotate back to reach the tabs.
- Timeline edits are stored per track and override only the lane they use (kick clips replace auto kicks, bass clips replace auto bass); removing all clips restores the automatic map.
- Separate **Bass strength** and **Kick strength** sliders, **Kick length** and **Kick decay** sliders, plus a **Kicks only** switch that mutes the rumble entirely.
- **Frequency controls** in Settings: bass cutoff 60-160 Hz and kick low cut 60-150 Hz. **Re-analyse library** resends cached tracks after a change; Live uses the new bands on its next start.
- **Auto-recover haptics**: re-sends the waveform after each in-app touch (system touch ticks cancel a single-client motor), on screen-on/user-present or volume changes, and a 20 s watchdog re-sends it if an OEM silently drops it (toggle in Settings). Haptics follow playback only while the app is in front or the screen is off; leaving the app stops them until you return.
- **Experimental** tab: paused live mode, drum-aware detection plus update checks. The update checker reads the repo's latest GitHub release, downloads its APK, and opens the system installer; after installing, tap Open to return to the app with your library and settings intact.
- Media3 `MediaSessionService` + `ExoPlayer` background playback with notification controls.
- Amplitude waveform for LRA devices; on/off pulse pattern for ERM devices.
- Play/pause/seek and volume-key synchronization, screen-off re-submission, gain and sync-offset settings.
- Generated 16-second 120 BPM demo track with four-on-the-floor kicks for testing, plus a bundled **Hotei demo** (the song + its 89-clip/21-tap vibration JSON) that loads from the Library after a fresh install.

Not in this version: offline SoundCloud import, iOS, playlists, equalizer,
clip splitting, undo/redo in the timeline.

## Build

Prerequisites: JDK 17, Android SDK (platform 35+), Gradle 8.11.1.

```bat
set JAVA_HOME=C:\path\to\jdk-17
set ANDROID_HOME=C:\path\to\android-sdk
gradlew.bat assembleDebug
```

The SDK location can also be put in `local.properties`:

```properties
sdk.dir=C\:\\path\\to\\android-sdk
```

## Install

```bat
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.enhancedbass.app/.MainActivity
```

## Releases and auto-update

The in-app checker calls the anonymous GitHub API for the latest release, so
the repository (or a release mirror) must be public. To publish an update:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Build and sign the release APK.
3. Create a GitHub release tagged `v<versionName>` (for example `v0.4.0`) with
   the signed APK attached as an asset.

The app compares the tag with its installed version, offers the newer APK, and
opens the system installer. A private repository returns "No public release
feed yet" rather than failing silently.

## Use

1. Tap **Import audio** and choose a local file, tap **Hotei demo** (song + 89
   kicks) or **Try the demo track**, or share one or more audio files from Files
   to Haptic Bass.
2. Wait for **Haptics ready** (the analysis progress bar runs once per track).
3. Play. Bass yields a low sustain, kicks give crisp taps, and pause/seek/resume
   re-sync automatically. Tune **Bass strength** and **Kick strength** in
   Settings, or enable **Kicks only** to drop the bass bed completely.
4. If the auto kicks are too sparse or too busy, open **Player**, start **Manual
   kick taps** while the song plays, and tap the pad on each kick. **Tap lead**
   compensates for touch delay. Manual taps replace the auto kick channel for
   that track; **Clear manual taps** restores it.
5. For full control, open **Edit**. The bass-band waveform is the top strip,
   with the VIBE preview and **Kick**/**Bass** lanes below. Tap the waveform to
   seek, drag the playhead dot to scrub, or drag elsewhere to pan; pinch (or use
   −/+) to zoom. Press play, then add a clip at the playhead. Drag a clip to slide
   it (the pin toggles 1/16 snapping), drag its left or right edge to trim, and
   tap it to open intensity/repeat/fade options. **Spam** adds one bar of
   1/16 kicks at the playhead; select it to change Repeat or drag it longer.
   **1×** slows the preview to
   0.5×/0.25×. Drag the yellow band's edges (or seek and press **Set A**/**Set
   B**) to pick a loop, then press the **Loop** chip; taps recorded during a loop
   replace that range on each pass. **Auto kick**/**Auto bass** choose whether
   analyzed hits play under your clips; press **Edit** beside Auto kick to turn
   the detected kicks into normal clips (Auto kick turns off). **Reset** removes
   all timeline clips and returns to the analyzed map.
6. **Export vibration JSON** on Player or Edit saves the composed timeline
   (segments, taps, clips, gains, kick shape). **Import JSON** restores a file's
   taps, clips, BPM override and auto flags; settings stay local.
7. For another app: open **Settings > Experimental > Open live mode**, pick **System audio** (YouTube, browsers,
   most players) or **Microphone** (SoundCloud), press **Start**, then play the
   song in the other app. System audio asks for Android capture consent each
   time; Microphone asks once for the microphone and uses the phone speaker, so
   keep media volume up. Raise **Live sync** if the buzz feels early. Stop the
   in-app player first; two haptic sources would fight over the motor. Kick
   length, decay and strengths follow Settings while live.

## Vibrator frequency

Android has no public API to change a vibration motor's frequency. The motor
runs at its mechanical resonance; the app controls amplitude and timing. Crisper
"subwoofer" feel comes from the envelope: short high-amplitude attacks over a
quiet sustain, not from changing frequency.

On the OnePlus 12, `dumpsys vibrator_manager` shows the system playing the
app's MEDIA waveform at the maximum `VERY_HIGH` scale (1.96, clipped to 1.00),
while the Settings preview uses 66-96 ms prebaked TOUCH effects. Kicks are
already at the amplitude ceiling, so no permission, root or Shizuku trick can
make them louder; only a longer or differently shaped pulse feels stronger.

## Known limits

- **Other apps are live-only.** SoundCloud and similar services cannot be
  imported or analyzed ahead of time; the Live tab follows their playback as it
  happens. SoundCloud blocks Android playback capture, so choose **Microphone**
  for it; apps that allow capture (YouTube, most browsers) work with **System
  audio**. Microphone mode hears the speaker, so use it without headphones and
  keep media volume up; room noise can add false kicks. DRM-protected audio
  stays silent. For a cached, editable analysis, use a local/downloaded file.
- **Live System audio needs consent per session** and a foreground notification,
  and adds processing latency; use **Live sync** to trim it. It costs more
  battery than cached playback.
- **Battery saver mutes media haptics** on Android; the UI shows a warning.
- **Power-button screen off** cancels third-party vibrations on AOSP; the app
  detects it and re-submits the remaining waveform after 200 ms.
- **Leaving the app** (Home, Recents, back) stops the haptics even though the
  music keeps playing in the background; returning re-syncs them. Screen-off
  playback inside the app keeps vibrating.
- **Volume keys** trigger a System UI TOUCH tick that cancels the single-client
  MEDIA waveform; the app re-submits it after 250 ms. At max/min there is no
  volume change and no tick, so the waveform keeps running.
- Haptic quality depends on the phone's actuator and the system vibration
  intensity setting. The OnePlus 12 accepted a 127 s waveform with 3,771
  segments; other OEMs may have lower limits.
- Kick detection is a band-flux attack picker, not a trained model. The click,
  sharpness and decay checks reject held 808 slides and lone hi-hats, but dense
  synth stabs in the same bands can still add taps. Use the manual tap recorder,
  or press **Edit** beside Auto kick to delete individual hits on the timeline.
- The Edit timeline zooms with pinch or the +/− buttons, and clips cannot be
  split or duplicated yet. Dragging is one-finger only.
- A loop restart is a player seek, so haptics re-sync about 150 ms after A.
  Set A slightly before the first kick you want to feel.
- JSON import restores editable inputs (taps, clips, BPM override, auto flags),
  not gains or sync settings; the receiving phone keeps its own calibration.
  Open the matching track first; the file is applied to whatever track is loaded.
- The measured 2 ms vibrator start and build time are compensated automatically;
  **Sync offset** in Settings remains a manual trim for personal preference.

See [GRAPH.md](GRAPH.md) for the architecture, data flow, state machine, file
format, and test results. See [ANALYSIS.md](ANALYSIS.md) for the kick-detection
graphs and tuning notes.
