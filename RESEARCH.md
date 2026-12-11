# Haptic Bass - implementation research

**Goal:** make a phone vibrate in time with the bass of a song, prioritizing flagship
linear-resonant-actuator (LRA) haptics, with a fallback for budget eccentric-rotating-mass
(ERM) motors. The app must keep working in the background and stay light.

---

## TL;DR

Build a **native Android app in Kotlin**:

- **UI:** Jetpack Compose + **Material 3** with Material You dynamic color.
- **Playback:** Media3 `ExoPlayer` inside a `MediaSessionService` (foreground service).
- **Haptics:** analyze the song **once, offline**, cache a 10 ms bass-envelope track, and submit
  a single `VibrationEffect.createWaveform(...)` per play/seek. No real-time DSP, no microphone,
  no audio capture.
- **Flagship LRA:** full amplitude waveform (`0..255`).
- **Budget ERM:** derive an on/off pulse pattern from the same envelope.
- **No Rust, no Flutter, no FFmpeg.** They add size/build cost without improving the hot path.

Material 3 is **Apache 2.0** (Compose Material3 / MDC-Android). There is no license fee.
Just don't use Google trademarks or imply endorsement.

---

## 1. What the haptics should actually be

Do **not** try to reproduce 40–100 Hz literally. A phone LRA normally resonates around
150–200 Hz; low-frequency audio cannot be reproduced efficiently by the actuator. What the
user perceives as “bass” is the **energy envelope and the kick transients**.

So the mapping is:

```
bass energy / kick envelope  ->  haptic amplitude over time
```

The haptic track is a low-rate control signal (10–20 ms frames), not an audio waveform.
This is why the app can be light: the expensive part happens once, and playback is just
audio + one vibration request.

---

## 2. Platform constraints (verified against Android docs/AOSP)

These are the findings that decide the architecture.

| Constraint | What it means |
|---|---|
| **Background vibration** | `USAGE_MEDIA` is only allowed while the app's process is foreground. A media **foreground service** counts as foreground, so `MediaSessionService` while playing is enough. A truly background process is not. |
| **Battery saver** | AOSP's battery-saver allowlist excludes `USAGE_MEDIA`. Media haptics are silently ignored in battery saver. Show a notice; don't try to bypass. |
| **Screen off (power button)** | AOSP cancels third-party vibrations when the screen goes off due to the power button. Automatic screen timeout is exempt. A foreground service does not prevent this. Mitigation: listen for `ACTION_SCREEN_OFF` and re-submit the remaining waveform ~150 ms later. |
| **Screen already off** | A new vibration started while the screen is already off is not subject to that cancel path. Starting a track from the notification while locked works. |
| **Long waveforms** | AOSP has no hard total-duration cap for `createWaveform`; the effect is stepped by the system vibrator thread. OEMs may differ. Merge equal frames aggressively to keep segment counts low (target < 2–4k), then test on target devices. |
| **Process death** | `Vibrator` docs: if the process exits, its vibration stops. The foreground service keeps the process alive. |
| **API levels** | `VibrationEffect` API 26; `VibrationEffect.Composition` API 30; `VibratorManager` API 31; `HapticGenerator` API 31; `VibrationAttributes` API 30 (the `vibrate(effect, attributes)` overload is API 33); Android 16 envelope APIs (`BasicEnvelopeBuilder`, `WaveformEnvelopeBuilder`) API 36. |
| **Android 16 envelope APIs** | `BasicEnvelopeBuilder` adapts intensity/sharpness to device capabilities, but it is designed for short effects (≤16 control points recommended) and must end at zero intensity. Not suitable for a whole song. Use it only for short accents/test pulses. |
| **Audio-coupled haptics** | `HapticGenerator` is an audio post-processor that needs audio-HAL support (`isAvailable()`), an audio session, and `setEnabled(true)`. It is optional/experimental; OEM quality and availability vary. It is not bass-specific. |
| **Material 3 license** | Compose Material3 and MDC-Android are Apache 2.0. Material Symbols icons are Apache 2.0. The design guidance is free to follow. No paid license. |

### Background/vibration source references

- `Vibrator.vibrate(VibrationEffect, VibrationAttributes)` docs: foreground requirement and
  background usage guidance.
- AOSP `VibrationSettings.java`:
  - `shouldIgnoreVibration()` → `IGNORED_BACKGROUND` when not foreground and usage is not in
    the background allowlist. `USAGE_MEDIA` is not in that allowlist.
  - `isUidForeground()` returns true for process state ≤ `PROCESS_STATE_IMPORTANT_FOREGROUND`,
    which includes `PROCESS_STATE_FOREGROUND_SERVICE`.
  - `BATTERY_SAVER_USAGE_ALLOWLIST` excludes `USAGE_MEDIA`.
  - `shouldCancelVibrationOnScreenOff()` cancels third-party vibrations on power-button
    screen-off; `POWER_MANAGER_SLEEP_REASON_ALLOWLIST` exempts timeout/inattentive.
- AOSP `VibrationEffect.java`: no total-duration cap; only feedback-classification constants
  (`MAX_HAPTIC_FEEDBACK_DURATION = 1000` ms, composition size 3).

> Before shipping, test the screen-off and battery-saver behavior on the actual target phones.
> OEMs modify AOSP.

---

## 3. Recommended stack (and why not Rust/Flutter)

### Use Kotlin + Jetpack Compose + Media3

- Rich Android haptics are a **platform API**; Kotlin has direct access to
  `VibratorManager`, `VibrationEffect`, `VibrationAttributes`, and capability queries.
- Media3 gives background playback, media session, notification, audio focus, and media
  buttons for free.
- Compose Material3 gives Material You dynamic color with no license cost.
- No native bridge, no extra runtime, smallest practical APK.

### Why not Rust

Rust is good when you need one fast, portable DSP core shared across platforms. Here:

- The DSP is trivial: a few biquads and an envelope follower at 8 kHz, offline.
- The hard parts are Android-specific: `MediaCodec`, foreground service lifecycle, vibrator
  capabilities, attributes, screen-off behavior.
- Rust would add NDK/cargo-ndk build steps, JNI code, per-ABI native libs, crash surface, and
  APK size for **zero playback benefit** — playback is already just one platform vibration call.
- If the app later needs the same analyzer on iOS/desktop, extract that pure function into Rust
  then. It is a clean boundary, not an MVP need.

### Why not Flutter / React Native

- Rich haptics still require a native Kotlin plugin/channel.
- Background audio adds `audio_service`-style plugins and another engine/runtime.
- Larger APK, more moving parts, no benefit for a haptics-first native app.
- Material 3 is available in Flutter, but the platform integration is the expensive part.

### If iOS is required later

Treat it as a separate native app: Swift + Core Haptics (`CHHapticEngine`, `CHHapticPattern`)
+ `AVAudioEngine`/`AVPlayer`. Material 3 is not an official iOS design system, and background
haptic behavior needs separate validation. Don't force one cross-platform UI for v1.

---

## 4. Architecture

```
┌──────────────────────────────┐
│ Compose Material 3 UI        │
│ Library / Player / Settings  │
└──────────────┬───────────────┘
               │ MediaController
┌──────────────▼───────────────┐
│ PlaybackService              │
│ : MediaSessionService        │
│                              │
│  ExoPlayer ── audio ──► out  │
│      │                       │
│      └─ HapticsEngine ───────┼──► VibratorManager
│             │                │      (LRA or ERM)
│             └─ HapticTrack   │
└──────────────┬───────────────┘
               │
┌──────────────▼───────────────┐
│ Import (SAF)                 │
│  BassAnalyzer                │
│  MediaExtractor + MediaCodec │
│  → 10 ms envelope            │
│  → HapticTrack cache         │
└──────────────────────────────┘
```

- The **service owns playback and haptics**, so they survive the UI closing.
- Analysis runs in `Dispatchers.Default` (or a WorkManager job if you want pre-analysis at
  import time). It is not on the playback thread.
- Cache is tiny: 1 byte per 10 ms frame = **24 KB for a 4-minute song**, plus a small header.

### Recommended module layout

```
app/
  src/main/java/.../
    MainActivity.kt
    ui/
      theme/            # M3 dynamic color, typography, shapes
      library/          # SAF import, track list
      player/           # now playing, seek, haptics toggle/intensity
      settings/         # calibration, bass focus, device info
    playback/
      PlaybackService.kt
    haptics/
      HapticsEngine.kt  # lifecycle, sync, screen-off restart
      HapticDevice.kt   # capability detection
      HapticTrack.kt    # frames + effect building
    analysis/
      BassAnalyzer.kt
      Biquad.kt
      WaveformBuilder.kt
    data/
      HapticCache.kt
      TrackRepository.kt
```

No Hilt/Room for MVP; plain constructor injection and `DataStore` are enough.

---

## 5. Bass analysis pipeline

Input: a local audio URI the app can decode (SAF or app-owned file). Streaming/DRM is out of
scope for v1.

1. **Decode** with `MediaExtractor` + `MediaCodec` to 16-bit PCM. Process in chunks; don't
   load a 40 MB PCM buffer.
2. **Downmix to mono** and, if convenient, resample to 8 kHz. Bass lives below 150 Hz, so
   8 kHz is plenty.
3. **Low-pass** at ~120–150 Hz (two cascaded biquads, ~24 dB/oct). Optionally split:
   - sub: 30–60 Hz (rumble)
   - punch: 60–150 Hz (kick/attack)
   Combine with weights, e.g. `0.55 * sub + 0.45 * punch`.
4. **Envelope follower:** full-wave rectify, then one-pole smoothing with fast attack
   (~5–10 ms) and slower release (~100–150 ms). This is what makes it feel like a thump
   instead of a buzz.
5. **Normalize per track:** use a high percentile (e.g. 99th) rather than the absolute peak,
   then soft-compress (`tanh` or similar). This keeps quiet songs alive and loud songs from
   clipping.
6. **Quantize** to 10 ms frames. Gate the noise floor (e.g. < 0.05 → 0), apply the perceptual
   curve `amp = 255 * pow(env, 0.7)`, and merge adjacent equal/near-equal amplitudes into
   longer segments. Enforce a minimum segment duration (20 ms LRA; 40–60 ms ERM).
7. **Build the effect:**
   - **LRA (amplitude control):**
     `VibrationEffect.createWaveform(timings, amplitudes, -1)`.
   - **ERM (no amplitude control):**
     threshold the envelope, enforce min on/off times, and use
     `VibrationEffect.createWaveform(timings, -1)` (on/off only).
   - **Android 16 envelope APIs:** optional for short “thud” accents or a test pulse; not for
     the whole song.
8. **Cache** the normalized frames + header:
   ```
   version, frameMs, durationMs, amplitudes[0..255]
   ```
   Key by `(uri, size, modifiedTime, algorithmVersion)`. Invalidate on algorithm changes.

### Performance estimate

- Decoding a 4-minute MP3: a few seconds on a modern phone, often less.
- Envelope/quantize: well under a second.
- Playback: one `vibrate()` call per play/seek; no per-frame app work.
- Memory: streaming decode; cache is tens of KB.

This is the “light” path. Avoid `Visualizer` (requires `RECORD_AUDIO`, continuous FFT) for local playback.
`AudioPlaybackCapture` and the microphone are confined to the Live tab, where
MediaProjection consent, app opt-outs and DRM still limit what can be heard.

---

## 6. Playback, sync, and background behavior

### Service

Use `MediaSessionService` with `ExoPlayer`:

```xml
<uses-permission android:name="android.permission.VIBRATE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
```

```xml
<service
    android:name=".playback.PlaybackService"
    android:foregroundServiceType="mediaPlayback"
    android:exported="true">
    <intent-filter>
        <action android:name="androidx.media3.session.MediaSessionService" />
    </intent-filter>
</service>
```

- `MediaSessionService` automatically becomes a foreground service while playing and posts
  the media notification.
- Request `POST_NOTIFICATIONS` on Android 13+.
- No extra wake lock beyond Media3 playback.

### Sync model

- The haptic track is aligned to the media timeline: frame 0 = first audio sample.
- On play: wait `audioOutputLatency + userOffset`, then submit the waveform from the current
  position.
- On pause: `vibrator.cancel()`.
- On seek / track change / buffering: cancel, then re-submit from the new position when
  playback is actually ready.
- On repeat/loop: re-submit.
- If playback speed ≠ 1.0: disable haptics (or resample the envelope later). Don't ship a
  silently out-of-sync mode.

### Latency calibration

- Default from `AudioManager.getProperty(PROPERTY_OUTPUT_LATENCY)` (often 20–100 ms).
- Bluetooth adds 100–300 ms and varies by codec/device; a fixed guess is not enough.
- Provide a **“Haptics timing” slider** (±300 ms) in Settings, with a short test pulse/audio
  loop. Persist per output route if you want polish; start with one global offset.
- Positive offset = delay haptics. Negative offset = skip the first part of the haptic track
  so later haptics align earlier.

### Screen-off recovery

The system cancels third-party vibrations on **power-button** screen-off. Register
`ACTION_SCREEN_OFF` in the service; if playback is active and haptics are enabled, wait
~150 ms and re-submit the remaining waveform from `player.currentPosition + offset`. This is
one wakeup, not a polling loop. Test it on the target OEMs.

### Battery saver

Battery saver blocks `USAGE_MEDIA` vibrations. Listen to
`ACTION_POWER_SAVE_MODE_CHANGED` and show a one-line notice; optionally re-submit when it
turns off. Do not try to bypass the policy.

### Foreground-service timing

Start haptics after playback is actually playing/ready (e.g. `onIsPlayingChanged(true)` or
`STATE_READY`), not immediately at `play()`. This avoids a race where the service is not yet
marked foreground and the system returns `IGNORED_BACKGROUND`.

---

## 7. UI: Material 3

Screens for the MVP:

1. **Library**
   - Imported tracks, duration, “haptics ready” badge.
   - “Add music” FAB using `ACTION_OPEN_DOCUMENT` (`audio/*`, persist URI permission).
2. **Now Playing**
   - Artwork, title, seek bar, play/pause, skip.
   - Haptics on/off switch.
   - Intensity slider (0–100%).
   - “Test pulse” button.
   - Capability chip: “Rich haptics” vs “Basic vibration”.
3. **Settings**
   - Haptics timing calibration (±300 ms).
   - Bass focus: Deep / Balanced / Punch (optional, but a nice M3 chip row).
   - Device info: amplitude control, actuator count, primitives, envelope support.
   - Battery-saver / system-vibration guidance.

Use:

- `MaterialTheme` with `dynamicLightColorScheme()` / `dynamicDarkColorScheme()` on Android 12+,
  fallback schemes otherwise.
- Edge-to-edge, large top app bar, tonal surfaces, filled/tonal buttons, chips, sliders,
  bottom sheet for calibration.
- Material Symbols or Compose Material Icons (Apache 2.0).

No license fee. Don't use “Material You” as the app's product name or use Google logos.

---

## 8. Flagship vs budget behavior

### Flagship LRA (`hasAmplitudeControl() == true`)

- Use full amplitude waveform; smooth bass and kick shape.
- Check `VibratorManager.getVibratorIds()`; use the default vibrator. Multi-actuator
  `CombinedVibration` is a later enhancement, not MVP.
- On API 36, read `getFrequencyProfile()` / `areEnvelopeEffectsSupported()` to show a “Rich
  haptics” badge and optionally add short frequency-shaped accents. Do not make the main
  track depend on it.
- Primitives (`areAllPrimitivesSupported`) are useful for UI clicks and short accents, not
  for a continuous bass bed.

### Budget ERM (`hasAmplitudeControl() == false`)

- Build an on/off pattern from the envelope; 40–60 ms minimum on/off.
- Higher threshold than LRA; only strong bass hits pulse.
- Expect a “buzz on kicks” feel, not a continuous rumble. Label it honestly in the UI.
- On/off timings use `createWaveform(timings, -1)`, no amplitude array.

### Device capability detection

```kotlin
val manager = context.getSystemService(VibratorManager::class.java)
val vibrator = manager.defaultVibrator

val hasAmplitude = vibrator.hasAmplitudeControl()
val hasEnvelope = Build.VERSION.SDK_INT >= 36 && vibrator.areEnvelopeEffectsSupported()
val primitiveSupport = vibrator.arePrimitivesSupported(
    VibrationEffect.Composition.PRIMITIVE_THUD,
    VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
)
```

Use `VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA)` on API 33+.
On API 31–32, use the deprecated `AudioAttributes` overload with `USAGE_MEDIA`.

---

## 9. Risks and unknowns

1. **OEM variability.** Vibration HALs differ in amplitude resolution, latency, segment
   limits, and thermal behavior. Test on Pixel, Samsung flagship, and at least one budget ERM
   phone. Use `adb shell dumpsys vibrator_manager` to inspect active/ignored sessions.
2. **Thermal/duty cycle.** Phone motors are not designed for minutes of continuous
   full-strength vibration. Cap default intensity, add an “Eco” mode (kicks only), and test a
   30-minute session for throttling/heat/battery.
3. **Screen-off recovery.** The `ACTION_SCREEN_OFF` restart is a workaround; verify on target
   devices, including locked-screen playback started from the notification.
4. **Bluetooth latency.** Manual calibration is the reliable answer. Consider disabling
   haptics by default on Bluetooth until calibrated.
5. **Segment limits.** A whole-song waveform is uncapped in AOSP but may be limited by OEMs.
   Merge segments; if a device truncates, fall back to 30–60 s chunks scheduled by the
   foreground service. Only add this if testing requires it.
6. **HapticGenerator.** Optional and inconsistent. Don't make it the only path.
7. **Comfort/accessibility.** Continuous vibration can be unpleasant. Easy off switch,
   intensity slider, and respect system vibration settings.
8. **Streaming/DRM.** Not solvable for Spotify/Apple Music; their audio is not available to
   the app. v1 must play local/app-owned files.

---

## 10. MVP scope

**In scope**

- SAF import of local audio.
- Offline bass analysis + cached haptic track.
- Background playback via `MediaSessionService`.
- LRA amplitude waveform; ERM on/off fallback.
- Haptics toggle + intensity + timing calibration.
- Material 3 UI with dynamic color.
- Capability detection/badges.
- Screen-off restart and battery-saver notice.

**Out of scope (v1)**

- Spotify/Apple Music/DRM streaming.
- Real-time audio capture (`Visualizer`, `AudioPlaybackCapture`).
- iOS.
- Cloud sync/social features.
- Multi-actuator stereo haptics.
- Android 16 frequency-envelope whole-song playback (short accents only, later).
- FFmpeg/FFT libraries.

### Acceptance conditions

- A local track plays with haptics that visibly/feelably follow bass hits.
- Haptics continue with the screen off via timeout and recover from power-button screen-off.
- Pause, seek, track change, and buffering stop/restart haptics at the right place.
- Budget ERM phone pulses instead of attempting amplitude control.
- Battery saver shows a notice and haptics are off.
- Analysis is cached; second play does no decode/analysis.
- 30-minute playback does not overheat or drain abnormally.
- Unit tests cover envelope timing and waveform building.

---

## 11. Suggested build order

1. Skeleton: Compose M3 + `MediaSessionService` + SAF import + notification.
2. Offline analyzer with synthetic-PCM unit tests and cache.
3. `HapticsEngine`: capability detection, waveform building, play/pause/seek sync.
4. Screen-off restart + battery-saver handling.
5. Player/settings UI, intensity, calibration.
6. Device test matrix and tuning (segment merging, threshold, attack/release, gain).

---

## 12. Sources

- Android `VibrationEffect` — https://developer.android.com/reference/android/os/VibrationEffect
- Android `Vibrator` — https://developer.android.com/reference/android/os/Vibrator
- Android `VibrationAttributes` — https://developer.android.com/reference/android/os/VibrationAttributes
- Android `VibratorManager` — https://developer.android.com/reference/android/os/VibratorManager
- Android `HapticGenerator` — https://developer.android.com/reference/android/media/audiofx/HapticGenerator
- Android 16 “Richer haptics” — https://developer.android.com/about/versions/16/features
- `BasicEnvelopeBuilder` — https://developer.android.com/reference/android/os/VibrationEffect.BasicEnvelopeBuilder
- Media3 background playback — https://developer.android.com/media/media3/session/background-playback
- Media3 `ExoPlayer.setAudioSessionId` — https://developer.android.com/reference/androidx/media3/exoplayer/ExoPlayer#setAudioSessionId(int)
- AOSP `VibrationSettings.java` — https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/vibrator/VibrationSettings.java
- AOSP `VibrationEffect.java` — https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/os/VibrationEffect.java
- Compose Material3 / AndroidX license — https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt
- Material Components Android license — https://github.com/material-components/material-components-android/blob/master/LICENSE
