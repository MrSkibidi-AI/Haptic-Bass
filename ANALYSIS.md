# Kick analysis notes

Reference analysis used to tune the haptic curve before changing the Android
analyzer. The Python prototype mirrors `BassAnalyzer`: mono downmix, two 120 Hz
biquads, 10 ms RMS frames for the bass band (peak frames for the kick/mid/high
bands), p99 normalize, then `AutoDetect` (band-flux kick onsets + gated bass
follower).

## Band-flux retune (v9)

The v8 detector picked local maxima of the low-band level and required a
90-250 Hz gate above half the low p99. That misses kicks that land on a
sustained bass: the low band never dips, so there is no local maximum to pick.
On the Hotei manual map (21 taps in 11.3-24.6 s) it found only 10.

v9 scores the **positive difference of the 90-250 Hz band**, normalized on its
own 99th percentile. A kick attacks through that band even when the 120 Hz bed
is steady, so the score spikes anyway. Picking local maxima over ±2 frames with
a 0.20 floor and a 60 ms refractory produced 20 hits in the tapped window and
matched 19 of the 21 taps after the ~40-60 ms human tap lead. Across the whole
track it found 90 kick groups (v8: 46).

The bass lane also changed: a gated follower (attack 0.20, release 0.05, gate
0.06). On Hotei the v9 lane ranged 0-127 with mean 46; the old lane capped at
76 with mean 33 and changed too slowly to follow the bassline. v13 raised the
cap to full scale (1.0), matching a 100% manual clip, and set the default
**Bass strength** to 0.25; the 0.50 cap and 0.35 default above are the v9
baseline.

Density on the four test tracks (v8 -> v9): Hotei 26 -> 48 taps/min,
Skamieniali 275 -> 141, Scream & Shout 163 -> 111, Lonely Together 84 -> 81.
The old detector double-counted dense sections; the new one lands near one tap
per audible kick.

## Attack/decay retune (v14)

v13 still turned held 808 slides, palm-muted guitar swells and dense synth
stabs into taps: the 90-250 Hz band rises for all of them. v14 requires the
shape of a drum instead of only a band rise:

- candidates must clear both the 0.14 flux floor and 1.7x the mean flux just
  outside the ±2-frame peak window, so dense mixes raise the bar;
- the 90-250 Hz level must be at least 0.16 and jump 1.2x over the previous
  40 ms (a slide or swell is slower);
- one of three confirmations is required: a 1.5-6 kHz click attack (floor
  0.06), a sharp attack that falls to <= 92% of the peak within 30-120 ms, or
  the optional 450-1600 Hz drum-aware check. A held note has no decay and no
  click, so it stays in the bass lane only. Lone hi-hats never reach the kick
  band level.

The bass lane now uses RMS instead of peak, a 1.35 contrast curve, attack 0.10
/ release 0.035 (the old attack 0.20 / release 0.05 was faster and flatter),
and 120 ms fade-in / 400 ms fade-out. A quiet section now visibly drops instead
of holding the previous level.

Measured with v14 caches on the Xiaomi library (10 ms frames): Hotei 131 kicks
/ 105.2 s (1.25/s), $KULLz 302 / 129.5 s (2.33/s), Kinneret 234 / 199.0 s
(1.18/s). `AutoDetectTest` covers held-bass rejection, click confirmation,
hardstyle beats every 400 ms, hi-hat-only rejection and loud/quiet bass
sections.

## Live (other-app) analysis

`LiveAnalyzer` mirrors the v9 detector but cannot see the future. It returns the
previous frame, so the flux local-maximum check (±1 instead of ±2) confirms an
onset 10 ms later. It also has to survive pauses and track changes:

- a 5 s rolling 99th percentile per band provides the scale;
- a peak follower decaying by 0.1% per frame is held as a floor, so silence or
  a quiet next track cannot pull the scale down to the noise floor;
- flux compares **raw** band differences times the current scale, so when a
  louder track lifts the scale, the attack that lifted it is still scored
  against the pre-jump values.

The bass follower uses the same attack 0.20 / release 0.05 / gate 0.06 / 1.0
cap as offline. Live output is quantized to 1/32 amplitude and re-submitted as
20 ms waveforms; this is a playback concern, not a change to the analysis
curve. `LiveAnalyzerTest` covers fake onsets over a sustained bed, the
first-frame baseline, steady-band rejection, bass attack/release and the kick
tail shape. `LiveAnalyzerWavTest` decodes the bundled 120 BPM demo into 10 ms
band peaks through the same filters the service uses and finds every beat:
32 onsets at 10, 500, 1000 ... 15500 ms.

## Din1c - CLUTCH (v5 dataset)

This section and its plots were recorded with the v5 detector; the numbers are
kept as a historical baseline, not as the current output.

Source: `Din1c - CLUTCH.opus`, 129.554 s, 48 kHz stereo, Opus. The 120 Hz band is
loud and sustained through most of the drop, which is why the old single-envelope
curve felt like one long vibration.

| Metric | Result |
|---|---|
| Detected kick taps | 485 |
| Median tap interval | 0.160 s |
| Fastest tap gap | 60 ms |
| Predicted waveform segments | ~4k, coarsened by the builder if needed |
| Sustain cap | 30% |
| Tap attack | 0.55 + 0.45 x low-band peak |
| Tap shape | analysed as two 10 ms frames; playback applies the 20-80 ms / 0-100% KickShaper (default 20 ms / 60%, which leaves the click unchanged) |
| Tap timing | on the low-pass peak frame in v5; v9 uses the kick-band flux frame |
| Channels | separate bass and kick byte timelines in cache v8 (split added in v3) |

![CLUTCH low-band envelope and kicks](analysis/clutch-lowband-kicks.png)

![CLUTCH 8-18 s zoom](analysis/clutch-zoom.png)

The zoom shows the intended split: a low sustain that follows the 808 level, and
short taps on each detected attack. The 90-250 Hz band gate separates kick
sweeps from plain 808 notes, and the 60 ms refractory allows 16th-note rolls.
Sparse genres produce few taps; blast phonk sections produce rapid ones.

A synthetic 170 BPM 16th-note test (88 ms between kicks) matched 125 of 136
kicks with no extra onsets.

## Demo track

Regenerated at 120 BPM with four-on-the-floor kicks and a ducked 808 bassline.
The same detector finds exactly 32 taps over 16 s, one per beat.

![Demo haptic curve](analysis/demo-taps.png)

## Downloaded corpus (50 tracks)

Everything under `Download/` (45 YTDLnis audio files plus 5 MP3s) was analyzed
with the shipped v5 detector. Full table and one density plot per track:
[analysis/downloads/REPORT.md](analysis/downloads/REPORT.md).

- Tap density ranged from 18/min (`MC ORSEN - PARADIGMA`) to 301/min
  (`TACOMANE666 - Google Giggles`).
- `IGARASHI KANTA - Hotei`: 46 taps over 105 s with v5 (median gap 950 ms).
  v9 finds 90 groups and 19/21 manual taps, so the automatic map now covers the
  sparse 808 re-attacks instead of leaving long empty gaps.
- Dense pop/rock tracks (`TV Girl - Taking What's Not Yours` at 247/min,
  `Kings Of Leon - Sex on Fire` at 241/min) may include extra taps from
  sustained bass. Judge them on the phone with **Kick strength** or replace the
  map with manual taps.

## Playback sync (OnePlus 12)

Measured on 2026-12-10 with the Hotei manual map:

| Metric | Result |
|---|---|
| Audio clock | `ExoPlayer.currentPosition` comes from the `AudioTrack` timestamp. `audio_flinger` reports `latency=21 ms`, but that is the presentation clock already; do not subtract it. |
| Vibrator start | `dumpsys vibrator_manager` create -> start = 1-3 ms (median 2 ms). The 14 ms sample in earlier notes was queued behind a System UI TOUCH effect. |
| Build time | 6-16 ms. Playback predicts it from the previous build, seeds 10 ms on the first play, and scales the real-time lead by playback speed (slow preview). |
| First play | position 28 ms, from 40 ms, build 12 ms -> 2 ms late. |
| Frame alignment | The first segment is split at `fromMs % 10 ms`. A resync at 37.016 s produced a 174 ms zero segment ending on the 37.190 s kick; floor alignment would have used 180 ms. |
| Volume | `VOLUME_CHANGED_ACTION` cancels the single-client MEDIA waveform (System UI TOUCH tick); the app re-submits after 250 ms. At max/min the volume does not change and the original waveform keeps running. |
| Vibration scale | The system plays the app's MEDIA waveform at `VERY_HIGH (1.96)` and clips the output to 1.00. The Settings preview is a 66-96 ms prebaked TOUCH effect at scale 1.00. Amplitude is already at the ceiling, so Shizuku/root cannot add loudness. |
| Loop wrap | A 10.1-14.3 s loop restarted every 4.36-4.38 s; each pass logged a fresh resubmit at ~10.18 s with the effect `running`. The 150 ms seek settle is silent/skipped at A. |

Why the Settings preview feels stronger: it drives the actuator for 66-96 ms with
a tuned envelope, while the default kick is 20 ms flat at the same maximum
amplitude. An LRA needs a few cycles to reach full displacement, so a 20 ms
burst reads as a crisp click, not a thump. Raising **Kick length** to 40-80 ms
and **Kick decay** adds that tail without touching the cache or permissions;
the verified 40 ms / 60% effect played 20 ms at 0.999, then 10 ms at 0.928 and
10 ms at 0.650.

## Retuning

Playback already exposes **Bass strength**, **Kick strength**, and **Kicks only**
in Settings; try those before touching analysis constants.

If a genre feels busy or weak, adjust these in `AutoDetect`:

- `BASS_LEVEL = 1.0` - maximum bass lane value (full scale, same as a manual clip).
- `BASS_GATE = 0.05` - quiet-passage gate.
- `BASS_ATTACK = 0.10`, `BASS_RELEASE = 0.035`, `BASS_CURVE = 1.35` - follower
  speed and contrast.
- `BASS_FADE_IN_MS = 120`, `BASS_FADE_OUT_MS = 400` - track-edge fades.
- `ONSET_FLOOR = 0.14` - minimum kick-band flux.
- `ONSET_GAP_FRAMES = 12` - 120 ms minimum between taps.
- `ONSET_RADIUS = 2` - local-maximum window (±20 ms).
- `PROMINENCE = 1.7`, `LOCAL_RADIUS = 8` - the local flux floor.
- `ATTACK_RATIO = 1.20`, `ATTACK_LOOKBACK = 4`, `MIN_BAND_LEVEL = 0.16` -
  sharpness and level gates.
- `HIGH_ONSET_FLOOR = 0.06` - 1.5-6 kHz click confirmation.
- `TAP_HOLD_FRAMES = 1` - two 10 ms frames at full 1.0 in `BassAnalyzer`.
- `DUCK_LEAD_MS = 20`, `DUCK_HOLD_MS = 40`, `DUCK_MS = 140`, `DUCK_LEVEL = 0.15` - duck the bass before each kick, hold it quiet through the attack, then recover.

Playback-only shaping lives in `KickShaper`: `MAX_LENGTH_MS = 80`, tail steps
every 10 ms, decay 0-100%, and overlapping tails are skipped. The VIBE strip
and JSON export use the same shaper, so what you see and export matches what
the motor gets.

If you tune analysis, bump `HapticCache.VERSION` so existing caches re-analyze.
Mirror any change in this document and in `GRAPH.md`.
