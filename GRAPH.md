# Haptic Bass - architecture graph

This file is the maintained mental model of the app. Update it when the flow,
storage format, or platform assumptions change.

## 1. System at a glance

```mermaid
flowchart LR
    User([User]) --> UI["Compose Material 3 UI<br/>Library · Player · Live · Edit · Settings"]
    SAF["Android document picker<br/>(SAF audio/*)"] --> UI
    Share["Share / send audio/*<br/>from Files"] --> UI
    UI --> VM["MainViewModel<br/>library + MediaController"]
    VM -->|MediaController| Session["PlaybackService<br/>MediaSessionService"]
    VM --> Repo["LibraryRepository"]
    Repo --> Analyzer["BassAnalyzer + AutoDetect<br/>MediaExtractor + MediaCodec"]
    Analyzer --> Cache["HapticCache<br/>files/haptics/*.hpt"]
    Session --> Player["ExoPlayer<br/>local audio playback"]
    Session --> Haptics["HapticsController"]
    Haptics --> Cache
    Haptics --> Visibility["PlaybackVisibility<br/>activity visible or screen off"]
    MainActivity["MainActivity<br/>touch-up + onStart/onStop"] --> Visibility
    MainActivity --> DeviceTouch["HapticDevice.interactions<br/>touch-up SharedFlow"]
    DeviceTouch --> Haptics
    Haptics --> Taps["ManualTapStore<br/>files/manual_taps.json"]
    Haptics --> Projects["HapticProjectStore<br/>files/projects.json"]
    Taps --> UI
    Projects --> UI
    Haptics --> Composer["TimelineComposer<br/>cache + clips + taps"]
    Composer --> Builder["WaveformBuilder + KickShaper<br/>10 ms envelope -> shaped segments"]
    VM --> Export["VibrationExporter<br/>segments + inputs -> JSON"]
    Export --> Composer
    Export --> Builder
    Cache --> Export
    Taps --> Export
    Projects --> Export
    Export --> Save["Android file picker<br/>application/json"]
    JSON["Vibration JSON file"] --> Import["VibrationImporter<br/>taps + clips + BPM + auto flags"]
    Import --> Taps
    Import --> Projects
    Import --> UI
    UI -->|"Live tab + consent / mic permission"| LiveService["LiveHapticsService<br/>FGS mediaProjection | microphone"]
    LiveService -->|AudioPlaybackCapture or MIC| LiveAnalyzer["LiveAnalyzer<br/>10 ms frames, rolling 5 s reference,<br/>held peak, band flux, gated bass"]
    LiveAnalyzer -->|"bass + kick per frame"| LiveService
    LiveService -->|"20 ms amp chunks"| Vibrator
    LiveService --> LiveState["LiveStateHolder<br/>status + level + kicks"]
    LiveState --> UI
    Settings --> LiveService
    AutoLanes["AutoLanes<br/>cached bass + kick onsets"] --> Editor["EditorScreen ghosts"]
    Cache --> AutoLanes
    Builder --> Vibrator["VibratorManager<br/>USAGE_MEDIA waveform"]
    Settings["SettingsRepository<br/>SharedPreferences + StateFlow"] --> Haptics
    Settings --> UI
    Settings --> Export
    Player --> Audio([Speaker / headphones])
    Vibrator --> Feel([Haptic motor])
```

## 2. Import and offline analysis

```mermaid
sequenceDiagram
    participant U as User
    participant UI as Compose UI
    participant VM as MainViewModel
    participant R as LibraryRepository
    participant A as BassAnalyzer
    participant C as HapticCache
    U->>UI: Import audio (SAF) or share from Files
    UI->>VM: import(uri) / importShared(uris)
    VM->>R: import(uri) / importShared(uris)
    R->>R: takePersistableUriPermission (SAF only)
    R->>R: copy shared file to files/imports/ (share only)
    R->>R: append track to library.json (Pending)
    R->>A: analyze(uri) on Dispatchers.Default
    A->>A: decode -> mono -> 120 Hz low-pass x2 + 90-250 Hz band<br/>+ 1.5-6 kHz click band
    A->>A: 10 ms RMS frames (bass) and peak frames (kick/mid/high)
    A->>A: p99 normalize each band -> band flux (positive diff)
    A->>A: kick onsets: local prominence, sharpness, decay or click confirmation
    A->>A: bass = gated follower (attack 0.10 / release 0.035, curve 1.35) with edge fades
    A->>A: bass ducks 20 ms before / 40 ms hold / 140 ms recover
    A->>A: kick tap = full strength, two flat frames
    A->>C: save id.hpt (format v14)
    R->>UI: status Analyzing(progress) -> Ready
    Note over A: Playback adds no DSP.<br/>Analysis happens once per track.
```

## 3. Playback and sync

```mermaid
sequenceDiagram
    participant U as User
    participant VM as MainViewModel
    participant S as MediaSessionService
    participant P as ExoPlayer
    participant H as HapticsController
    participant V as Vibrator
    U->>VM: tap a Ready track
    VM->>S: setMediaItem(mediaId = track.id) + prepare + play
    S->>P: audio playback starts
    P-->>H: onIsPlayingChanged(true)
    H->>H: cache.load(mediaId)
    H->>H: TimelineComposer.compose(cache, project, manualTaps - tapLead)
    H->>H: blend analysed lanes with autoKick / autoBass
    H->>H: WaveformBuilder.build(from = position + offset + (2 ms + build) * speed, speed, kickLength, kickDecay)
    H->>V: vibrate(effect, USAGE_MEDIA / MEDIA audio attributes)
    Note over V: One waveform covers the rest of the track.<br/>position is the AudioTrack presentation clock.
    P-->>H: seek -> onPositionDiscontinuity
    H->>V: cancel + rebuild remaining waveform
    P-->>H: speed change -> onPlaybackParametersChanged
    H->>V: cancel + rebuild at the new frame duration
    P-->>H: pause -> onIsPlayingChanged(false)
    H->>V: cancel
    P-->>H: resume -> onIsPlayingChanged(true)
    H->>V: rebuild from current position
    VM->>P: loop poll (40 ms while looping): position >= B -> seekTo(A)
    P-->>H: seek -> onPositionDiscontinuity
    H->>V: cancel + rebuild from A after 150 ms
    U->>MainActivity: tap / scroll / swipe (ACTION_UP)
    MainActivity->>H: notifyInteraction()
    H->>V: after 60 ms, cancel + rebuild from the playhead
    U->>MainActivity: Home / Recents / back
    MainActivity->>H: PlaybackVisibility = false
    H->>V: cancel (music keeps playing)
    U->>MainActivity: return to app
    MainActivity->>H: PlaybackVisibility = true
    H->>V: after 150 ms, rebuild from the playhead
    Note over H: ACTION_SCREEN_OFF (200 ms) or VOLUME_CHANGED_ACTION (250 ms)<br/>-> cancel, then resubmit the remaining waveform.
```

The loop lives in `MainViewModel`: one media position poll per 100 ms, tightened
to 40 ms while looping. A wrap is a normal seek, so the haptics path needs no
loop-specific code. While recording, the wrap also removes the taps inside
A-B so the next pass is a fresh take.

## 4. Haptics controller state machine

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Active: isPlaying && enabled && visible && cache hit
    Active --> Active: seek / loop wrap / track change / settings / touch-up
    Active --> Idle: pause / ended / disabled / no cache
    Active --> Hidden: activity leaves the app
    Hidden --> Active: activity returns, still playing
    Active --> Resubmit: ACTION_SCREEN_OFF / VOLUME_CHANGED_ACTION
    Resubmit --> Active: 200 ms (screen) / 250 ms (volume) later, still playing
    Resubmit --> Idle: paused/ended
    Active --> Idle: service destroyed
    Idle --> Idle: isPlaying changed (no cache / disabled)
```

## 5. Waveform pipeline

```text
audio samples
  -> downmix mono
  -> biquad low-pass 120 Hz (two stages) -> 10 ms RMS frames
  -> 90-250 Hz band peak frames (kick body)
  -> 1.5-6 kHz peak frames (click confirmation)
  -> optional 450-1600 Hz peak frames (drum-aware confirmation)
  -> 99th percentile normalize each band independently
  -> kick score = positive difference of the 90-250 Hz band
  -> kick onsets: local max over 5 frames (radius 2),
       flux clears 0.14 and 1.7x the local mean,
       band >= 0.16, 1.2x jump over 40 ms,
       then a 1.5-6 kHz click, a decay to <= 92% within 30-120 ms,
       or the optional mid-band check; 120 ms refractory
  -> bass follower: RMS, curve 1.35, attack 0.10, release 0.035, gate 0.05
  -> duck bass 20 ms before each onset, hold 40 ms, recover over 140 ms
  -> fade the bass in over 120 ms and out over 400 ms
  -> two channels per frame:
       bass  = 1.0 * (follower - gate) / (1 - gate), clamped 0..1
       kick  = 1.0 at an onset, two full frames
  -> byte per channel (0..255, silence < ~4.5%)

at playback
  -> amplitude = max(bass * bassGain, kick * kickGain)
  -> "Kicks only" forces bassGain = 0
  -> timeline clips mix with the analyzed lanes:
       kick clip: one hit, or every grid step (1/4, 1/8, 1/16) from BeatGrid
       Spam button: one bar of 1/16 hits at the playhead
       bass clip: intensity level with smoothstep fade-in/out
       manual clip level wins over the analyzed level for the same frame
     autoKick / autoBass off => that analyzed lane contributes nothing
  -> manual taps, shifted earlier by tapLead, replace the kick channel
     when there are no kick clips
  -> KickShaper shapes the composed kick lane: 20-80 ms tail,
     0-100% decay, skipping tails that would overlap the next hit
     (applied to playback, VIBE preview and export identically)
  -> frame duration = 10 ms / playback speed (slow preview)

byte timeline
  -> LRA: amplitude segments, quantized to multiples of 8
  -> ERM: 50 ms blocks, threshold 40..120 based on gain, 0/255
  -> merge equal neighbours
  -> if > 4000 segments: quantize 8 -> 16 -> 32 -> 64, then pair-merge
  -> VibrationEffect.createWaveform(timings, amplitudes, repeat = -1)
```

At playback the waveform starts `VIBRATOR_START_MS` (median 2 ms on the
OnePlus 12) after the request, so `fromMs` advances by that plus the predicted
build time, both scaled by playback speed because they are real-time delays.
`ExoPlayer.currentPosition` is already the AudioTrack presentation clock; the
21 ms mixer latency reported by `audio_flinger` is not subtracted.
The first segment is split at `fromMs % 10 ms`, keeping the rest of the
waveform on the analysis grid.

Why the shape: a plain bass envelope turned a loud sustained bassline into one
long vibration. Separating "how loud the bass is" (gated sustain) from "when the
kick hits" (band-flux tap) gives the subwoofer feel: a quiet bed that punches on
attacks. The flux detector still catches kicks while the bass is sustaining,
which the old low-band level picker missed; on the Hotei test it found 19 of the
21 manual taps (old detector: 10) with the same attacks. Since v14 a candidate
also needs the shape of a drum: a click in 1.5-6 kHz or a sharp attack that
decays, so held 808 slides and swelling bass stay in the sustain lane.

Why a single long waveform: playback stays simple and the system vibrator
thread drives the timeline. AOSP has no documented total-duration cap; the
OnePlus 12 accepted both a 16 s / 436-segment demo and a 127 s / 3771-segment
real track. OEMs may impose lower limits, hence the 4000-segment guard.

Export reuses the same two stages: `TimelineComposer.compose(...)` then
`WaveformBuilder.buildSegments(from = 0, speed = 1, kickLength, kickDecay)`.
The JSON therefore holds exactly the steps the vibrator would play, not a
second approximation. Import parses the same format and restores only editable
inputs (taps, clips, BPM override, auto flags); gains and device settings stay
local.

## 6. Live capture (other apps)

```mermaid
sequenceDiagram
    participant U as User
    participant UI as Live tab
    participant VM as MainViewModel
    participant S as LiveHapticsService
    participant A as LiveAnalyzer
    participant D as HapticDevice
    participant O as Other app (SoundCloud, YouTube)
    U->>UI: Start live haptics
    alt System audio
        UI->>UI: MediaProjectionManager.createScreenCaptureIntent()
        U->>UI: Allow capture (per session)
        UI->>VM: startLive(resultCode, data)
        VM->>S: startForegroundService (FGS type mediaProjection)
        S->>S: startForeground before getMediaProjection
        S->>O: AudioPlaybackCapture (USAGE_MEDIA/GAME/UNKNOWN)
    else Microphone (SoundCloud)
        U->>UI: Allow RECORD_AUDIO (first time)
        UI->>VM: startLiveMic()
        VM->>S: startForegroundService (FGS type microphone)
        S->>O: AudioRecord MIC (speaker audio)
    end
    O-->>S: PCM 48 kHz stereo
    S->>S: 120 Hz low-pass x2 + 90-250 Hz band, 10 ms peaks
    S->>A: push(lowPeak, bandPeak, kickLength, kickDecay)
    A-->>S: previous frame (bass level, kick tail, onset)
    S->>D: every 20 ms: cancel + createWaveform(amp, 24 ms, -1)
    S->>UI: LiveStateHolder status/level/kicks every 100 ms
```

`LiveAnalyzer` is the streaming form of `AutoDetect`. It keeps a 5 s rolling
99th percentile per band plus a slowly decaying peak, so normalization
survives pauses (the held peak freezes the scale) and a louder next track
cannot blind the onset check: flux compares raw band differences, multiplied by
the current scale, so a scale jump and the attack it came from are evaluated on
the same scale. Only the previous 10 ms frame can be returned; that one-frame
hold is what allows a local-maximum flux check without look-ahead. A kick is
therefore confirmed one frame later than offline, and the bass/follower gains
match the offline detector.

The service applies `enabled`, `bassGain`, `kickGain`, `kicksOnly`, kick
length/decay and `liveDelayMs` on every chunk, so Settings changes take effect
without a restart. Output is one `VibrationEffect` waveform per 20 ms chunk,
re-submitted with `cancel()`; the 24 ms effect hides binder latency. `liveDelayMs`
(0-200 ms) delays the amplitude ring by whole 20 ms blocks. Capture stops on
notification Stop, app Stop, or the system's projection callback. A failure
posts `LiveStatus.Error` with the reason and removes the notification.

## 7. Storage

```text
filesDir/
  library.json                 persisted track list
  manual_taps.json             user-recorded kick times, keyed by track id
  projects.json                timeline clips + BPM + auto flags per track
  demo_bass.wav                generated 16 s demo (copied from res/raw)
  hotei_demo.m4a               bundled Hotei song (copied from res/raw)
  imports/
    <uuid>.<ext>               shared files copied from other apps
  haptics/
    <track-uuid>.hpt           custom binary cache (version 14, two channels + waveform)
```

`library.json` entry:

```json
{"id":"uuid","uri":"content://...","title":"Track name","addedAt":1796915511967}
```

.hpt format (big-endian, version 14):

```text
int magic 0x45424831 ("EBH1")
int version 9
int frameMs (10)
long durationMs
int frameCount
byte[frameCount] bass 0..255
byte[frameCount] kick 0..255
int waveformCount (1500)
byte[waveformCount] bass-band peaks 0..255
```

Version 3 stores bass and kick as independent channels so their strengths can be
adjusted at playback without re-analysis. Version 5 changed kick detection to
the 90-250 Hz band-gated detector for fast rolls. Version 6 adds a 1500-bin
waveform for the Edit timeline. Version 7 makes that waveform bass-band only
and shortens the kick to two flat frames. Version 8 removes the one-frame kick
lead; the measured vibrator start and build time now carry the playback offset.
Version 9 replaces the low-band rise detector with 90-250 Hz spectral flux and
the slow bass follower with a gated, faster-release follower. Version 10 uses
the tunable bass/kick bands, a 100 ms onset gap, the 160 ms double-hit guard,
optional mid-band confirmation and kick bass-ducking. Version 13 raises the
kick and bass caps to full scale. Version 14 decodes a 1.5-6 kHz click band,
requires a sharp attack plus decay or a click (held slides are no longer kicks),
switches the bass lane to RMS with a contrast curve and track-edge fades, and
adds a 120 ms onset gap.
`HapticCache.has()` checks the
header, so older caches are treated as missing and the track is re-analyzed on
next launch. Manual taps and timeline projects live in separate JSON files, so
a version bump and re-analysis never delete them.

Exported vibration JSON (written wherever the user points the file picker):

```json
{
  "format": "enhanced-bass.vibration",
  "version": 1,
  "generatedAt": "2026-12-10T20:46:00Z",
  "track": {"id":"uuid","title":"...","durationMs":105170,"frameMs":10,
            "frameCount":10517,"bpm":118.5,"bpmOverride":null,
            "autoKick":false,"autoBass":false,"manualTapCount":21,"clipCount":40},
  "settings": {"bassGain":0.197,"kickGain":1.0,"kicksOnly":false,
               "tapLeadMs":0,"timingOffsetMs":0,"amplitudeControl":true,
               "kickLengthMs":40,"kickDecayPercent":60},
  "manualTapsMs": [11361, 11867, "..."],
  "clips": [{"id":"uuid","lane":"KICK","startMs":11134,"durationMs":150,
             "intensity":1.0,"division":0,"fadeInMs":0,"fadeOutMs":0}],
  "segments": [{"atMs":0,"durationMs":11130,"amplitude":0},
               {"atMs":11130,"durationMs":20,"amplitude":248}]
}
```

`VibrationImporter` validates `format == enhanced-bass.vibration` and version 1,
then replaces the currently loaded track's `manual_taps.json` and `projects.json`
entries. Exported `settings` and `segments` are read-only outputs: import
deliberately ignores them so the receiving phone keeps its own gains, kick
shape and sync trim.

## 8. Threading and lifecycle

| Concern | Where |
|---|---|
| UI state | Compose + `StateFlow` (`collectAsStateWithLifecycle`) |
| Library mutation | `LibraryRepository`, main scope; progress updates synchronized |
| Shared-file copy | `LibraryRepository.importShared` on `Dispatchers.IO` |
| Audio decode/DSP | `BassAnalyzer` on `Dispatchers.Default` |
| Playback | `ExoPlayer` inside `PlaybackService` |
| Haptics | `HapticsController` on main dispatcher; effect stepped by system |
| Volume keys | `VOLUME_CHANGED_ACTION` -> cancel, 250 ms settle, re-submit |
| In-app touch | `MainActivity.dispatchTouchEvent(ACTION_UP)` -> `HapticDevice.interactions`; 60 ms settle, 250 ms throttle |
| App visibility | `MainActivity.onStart/onStop` -> `PlaybackVisibility`; leaving the app cancels, screen-off keeps haptics |
| Settings | `SharedPreferences` + `StateFlow`; bass/kick gain, kick length/decay, kicks-only, offset, tap lead; debounced 150 ms |
| Manual taps | `ManualTapStore` on main; JSON rewritten on each tap; playback applies `tapLead` at build time |
| Timeline projects | `HapticProjectStore` on main; JSON rewritten on each edit; `HapticsController` rebuilds after a 150 ms debounce |
| Loop | `MainViewModel` polls position (100 ms, 40 ms while looping); wrap is a `seekTo(A)` |
| Loop takes | `ManualTapStore.removeRange(A, currentPosition)` on a wrap while recording |
| Export | `MainViewModel.buildExport` captures the item on main, builds JSON on `Dispatchers.IO`, writes through the SAF URI |
| Import | `MainViewModel.importTimeline` parses on `Dispatchers.IO`; stores are replaced on main, then playback rebuilds |
| Media controls | `MediaSessionService` keeps playback + haptics alive in background |
| Live capture audio thread | `LiveHapticsService` coroutine on `Dispatchers.IO`; blocking `AudioRecord.read`; analyzer + vibrator calls stay on that thread |
| Live UI state | `LiveStateHolder` (`StateFlow`) written from the capture thread every 100 ms; Compose reads it |
| Live projection | Consent per session; FGS with `mediaProjection` type starts before `getMediaProjection`; system callback stops the service |
| Live microphone | `RECORD_AUDIO` runtime permission; FGS with `microphone` type; no MediaProjection consent; records the speaker through `AudioRecord` |

## 9. Device notes (verified)

| Check | Result |
|---|---|
| Device | OnePlus 12 (CPH2581), Android 17 / ColorOS 17, API 37 |
| Xiaomi 12 | 2201123G, Android 15 / HyperOS 3, API 35; `AMPLITUDE_CONTROL` LRA; 1% bass 0-0.008, 100% reaches 0.9725; user confirmed a huge range and punching kicks |
| v0.3.1 kick scale | No Wind cache v13: 19,898 frames, 440 kick frames all 255; bass max 245; kick peak 0.999 on OnePlus, 0.9725 on Xiaomi |
| v0.3.1 phones | Xiaomi 12 and OnePlus 12 both passed: full-scale kicks punch over 99-100% bass, and 1% vs 100% bass still spans a huge range |
| Vibrators | 1 device, `hasAmplitudeControl = true` |
| Capability | `AMPLITUDE_CONTROL`, LRA path selected |
| Demo effect | 16.02 s, 436 segments, accepted and played, `usage: MEDIA` |
| Real track | 127 s / 3771 segments, accepted and played, Opus decoded |
| Pause/resume | Waveform cancelled; resumed from current position |
| Screen-off | Receiver canceled and re-submitted the remaining waveform |
| Volume keys | `VOLUME_CHANGED_ACTION` -> cancel + re-submit after 250 ms; new MEDIA effect `status = running`, `endTime = null` |
| Volume at max/min | No index change, no System UI tick; the original media waveform keeps running |
| Vibrator start | `dumpsys vibrator_manager` create -> start = 1-3 ms (median 2 ms); the earlier 14 ms sample was queued behind a System UI tick |
| Audio clock | `currentPosition` is the AudioTrack presentation timestamp; `audio_flinger` `latency=21 ms` is already included |
| First-play sync | seeded 10 ms build estimate; measured build 12 ms, position 28 ms, from 40 ms -> 2 ms late |
| Frame alignment | resync at 37.016 s produced a 174 ms zero segment ending on the 37.190 s kick |
| Kick curve | Demo cache: 32 taps at exactly 500 ms; CLUTCH: 485 taps, 160 ms median, 60 ms fastest |
| Auto detection v9 | Hotei re-analysis: 90 kick groups (v8: 46), 19 of 21 manual taps matched at the tapped lead (v8: 10); bass lane max 127, mean 46 (v8: 76 / 33) |
| Live detector | `LiveAnalyzerWavTest`: bundled 120 BPM demo decoded through the live filters -> 32 onsets at 10, 500, 1000 ... 15500 ms, one per beat |
| Live capture | 2026-12-11: YouTube via System audio reached `Live` and 17 kicks; SoundCloud via Microphone reached 30 kicks with MEDIA vibration events. SoundCloud's manifest sets `allowAudioPlaybackCapture=false`, so it can never use System audio |
| Live sources | System audio: `MediaProjection` consent + `AudioPlaybackCapture`; Microphone: `RECORD_AUDIO` + FGS microphone, hears the speaker |
| Fast rolls | Synthetic 170 BPM 16ths (88 ms gap): 125/136 kicks, no extras |
| Channel split | v3+ caches hold bass and kick separately; v9 bass max 127, kick max 240 on Hotei |
| Manual taps | Recorder + JSON store + waveform merge implemented; physical tap test confirmed (21 taps on Hotei) |
| Timeline editor | Waveform + VIBE strip + zoom + playhead + kick/bass lanes + draggable loop band; clips added, trimmed and played (log `clips=2`) |
| Spam | Added a 2025 ms (one bar at 118.5 BPM) 1/16 clip at 10935 ms; the running MEDIA effect showed 16 kicks at ~126 ms spacing with the 20/10/10 ms shaped tails |
| Bundled demo | Library button copied `res/raw/hotei_demo.m4a` + parsed `hotei_demo_vibration.json`; the new track had 89 clips, 21 taps, `autoKick=false`, `autoBass=false`, and analysed to a v9 cache |
| Downloaded corpus | 50 files analyzed; tap density 18-301 per minute; Hotei 46 taps / 105 s with v5, 90 with v9 |
| Share import | SEND intent copied a 4.0 MB Opus into `files/imports/` and analyzed it to 234 taps |
| Vibration scale | MEDIA plays at `VERY_HIGH (1.96)` and is clipped to 1.00; TOUCH previews are 66-96 ms prebaked effects at scale 1.00. Amplitude headroom is already zero, so Shizuku/root cannot make it stronger. |
| Loop A-B | 10.1-14.3 s loop wrapped every 4.36-4.38 s; haptics resubmitted each pass at ~10.18 s with `status = running`. In the editor, dragging B set 0:00.0-0:15.9 and then 0:06.5-0:15.9; the Loop chip seeked to 6554 ms and the MEDIA effect ran. |
| Kick shape | 40 ms / 60% in Settings: the running effect was 20 ms at 0.999 + 10 ms at 0.928 + 10 ms at 0.650 (decaying tail); 20 ms default keeps the old click |
| Kick timing | `+ Kick` with Snap off landed on the exact playhead (12207 ms); with Snap on, two adds 20.9 s apart shared the track's 1/16 phase (remainder 98 ms, 165 steps apart) |
| JSON export | Final 49 KB file: 353 segments, 89 clips with ids, 21 taps, `kickLengthMs:40`, `kickDecayPercent:60`, full 11.2-100.6 s coverage; each kick is 20 ms + 10 ms + 10 ms decaying tail |
| JSON import | Player-tab Import restored 89 clips + 21 taps from the 89-clip export (and a 40-clip file before that); format/version are validated and the device's own gains are kept |
| Release build | R8-minified release APK (7.6 MB, v0.2.0) signed with the debug key; the earlier 5.2 MB build was installed over the debug build and kept track, 89 clips and 21 taps through playback and MEDIA vibration |
| 0.3.1 release | versionCode 5, 7,711,490 bytes, debug-key signed; installed over 0.3.0 on the OnePlus and over the debug build on the Xiaomi without losing library or clips |
| 0.3.2 touch resync | A tap at 23:45 resubmitted the MEDIA waveform: `createTime` moved 23:45:09.415 -> 23:45:19.669 with the same playhead. Xiaomi drops app logcat lines, so dumpsys was the proof |
| 0.3.2 leave/return | Home removed the app's current vibration; returning re-submitted it. Screen-off inside the app keeps `appVisible = true`, so haptics continue |
| 0.3.2 auto-kick edit | Kinneret: 234 detected onsets -> 234 editable clips and `autoKick=false` in one write; Reset removed the project entry and the Edit button returned |
| 0.3.2 analysis | v14 caches: Hotei 131 kicks / 105.2 s, $KULLz 302 / 129.5 s, Kinneret 234 / 199.0 s; unit tests cover held bass, clicks, hardstyle beats, hi-hats and bass dynamics |
| Battery saver | Not yet physically tested; Android mutes media haptics by design |

## 10. Known failure modes

| Failure | Behavior |
|---|---|
| Unsupported codec | `AnalysisStatus.Failed`; audio still plays without haptics |
| Cache missing | Playback works, no vibration |
| Battery saver on | Waveform submitted but Android ignores media haptics; UI warns |
| Power-button screen off | Vibration canceled by system; app re-submits after 200 ms |
| Volume key | System UI's TOUCH tick cancels the single-client MEDIA waveform; app re-submits after 250 ms. No tick at max/min. |
| In-app touch | The system/OEM touch tick can cancel the MEDIA waveform; app re-submits after 60 ms (throttled to one per 250 ms) |
| Leaves the app | Haptics cancel while the music keeps playing; returning re-syncs after 150 ms. Screen-off keeps them |
| Loop restart | A wrap is a seek; haptics cancel and re-sync 150 ms after A, so a kick placed at the very start of the range is skipped |
| Export cancelled | File picker returns null; nothing is written and the pending JSON is dropped |
| Import finished | Stores are replaced (not merged) and a toast reports the tap/clip counts |
| Import failed | Unreadable file, wrong format or wrong version returns a toast; existing taps/clips are untouched |
| Process/service killed | Playback and vibration stop; foreground service avoids this during playback |
| Very long/segmented songs | Waveform coarsened to <= 4000 segments |
| Shared file copy fails | Import is skipped and logged; no library entry is added |
| SoundCloud / YouTube | Live tab follows playback in real time (no cached analysis). SoundCloud sets `allowAudioPlaybackCapture=false`, so use Microphone; YouTube/browsers use System audio. DRM audio stays silent either way |
| Live projection denied/expired | Status shows the reason from `LiveStateHolder.message`; notification removed, motor cancelled |
| Live mic denied | Status shows "Microphone permission is required"; grant it and start again |
| Live audio route closed | `AudioRecord` error stops capture with `LiveStatus.Error`; restart needs a new consent |

## 11. File map

```text
app/src/main/java/com/enhancedbass/app/
  MainActivity.kt                     Compose entry; touch-up + visibility signals
  EnhancedBassApp.kt                  Application + DI container
  AppContainer.kt                     singleton wiring
  analysis/
    BassAnalyzer.kt                   MediaCodec decode + envelope
    AutoDetect.kt                     band-flux kick onsets + gated bass lane
    Biquad.kt                         120 Hz low-pass
  data/
    LibraryRepository.kt              track list, import, analysis orchestration
    HapticCache.kt                    .hpt read/write (two channels + waveform)
    ManualTapStore.kt                 user-recorded taps, separate JSON
    HapticClip.kt                     lane, start, duration, intensity, division, fades; TrackProject (bpm + clips)
    haptics/BeatGrid.kt               BPM detection, beat phase, grid hits and 1/16 snap
    HapticProjectStore.kt             timeline clips per track, separate JSON
  export/
    VibrationExporter.kt              composed timeline -> versioned JSON
    VibrationImporter.kt              versioned JSON -> taps + clips + BPM/auto flags
  haptics/
    HapticTrack.kt                    cached envelope + waveform peaks
    AutoLanes.kt                      cached bass lane + kick onsets for editor ghosts
    TimelineSynth.kt                  clips -> per-frame lane overrides
    TimelineComposer.kt               cache + clips + taps -> lane overrides (shared by playback/export)
    KickShaper.kt                     kick length/decay tail shaping at playback time
    WaveformBuilder.kt                timeline + overrides -> shaped VibrationEffect / segments / VIBE envelope
    HapticDevice.kt                   vibrator discovery + USAGE_MEDIA + touch signal
  playback/
    PlaybackService.kt                MediaSessionService + ExoPlayer
    HapticsController.kt              play/seek/pause/screen-off/volume/touch/visibility sync
    PlaybackVisibility.kt             activity foreground state for the controller
  live/
    LiveHapticsService.kt             FGS mediaProjection | microphone -> 20 ms chunks
    LiveAnalyzer.kt                   streaming normalization + band flux + gated bass
    LiveStateHolder.kt                status/level/kick count for the UI
  settings/
    SettingsRepository.kt             enabled, gain, kick length/decay, sync offset, tap lead
  ui/
    MainScreen.kt                     navigation, permission prompts, JSON import/export pickers
    LibraryScreen.kt                  import, status, delete, demo + bundled Hotei
    PlayerScreen.kt                   transport, tap recorder, JSON import/export, haptic toggle
    LiveScreen.kt                     live capture start/stop, level, sync delay
    EditorScreen.kt                   CapCut-style waveform timeline + VIBE strip + auto lanes + loop band + clip options
    SettingsScreen.kt                 strength, kick shape, offset, device info
    MainViewModel.kt                  MediaController + library + timeline + loop + import/export
    theme/Theme.kt                    Material You dynamic color
```
