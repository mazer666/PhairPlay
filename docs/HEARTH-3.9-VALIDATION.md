# Hearth 3.9 performance validation

## Scope

Performance-only changes, chosen after reviewing PhairPlay upstream at `558d05f` and
shield-airplay (GPL-3.0) at `9949f34`. Ideas only; no GPL source copied. Discovery, pairing,
encryption keys, the TextureView rotation transform and advertised capabilities are unchanged.

| Change | Default | Fallback |
|---|---|---|
| In-place mirror decrypt and AVCC to Annex-B | On | Same byte output as 3.8 (tested) |
| 2 ms decoder wait while output is pending, 10 ms idle | On | 3.8 always used 10 ms |
| Picture-sized decoder input buffers (2 to 8 MiB) | On | Oversize frames take the existing keyframe-wait path |
| Display priority for mirror loops, urgent-audio priority for playback | On | Ignored if the TV refuses; priority restored after each session |
| Real-time priority on the AAC decoder | On | Reconfigures with the exact 3.8 format if refused |
| Media3 buffer floor 15 s, start thresholds stock, first bitrate 8 Mb/s Ethernet, 5 Mb/s Wi-Fi | On | Adaptive switching corrects the guess |
| Low-latency decoder profile (low-latency, then realtime, then 3.8 keys) | Opt-in only | Ladder ends on the 3.8 configuration |

Not included: Wi-Fi low-latency lock (needs session-lifecycle wiring and a new permission),
tunneled playback, display-mode matching, HEVC and AirPlay 2 buffered audio.

## Automated checks

Local protocol/JVM suite: 600 passed, zero failures (589 in 3.8 plus 11 new). The real
`VideoDecoder.kt` was also compiled against the Android framework jar. Release-note extraction:
4 passed. Release script checks: 42 passed. Workflow checks passed.

The Android SDK and Google Maven were not reachable from the build environment, so lint, the
Media3 change in `ExoUrlVideoBackend.kt`, the settings screen and the APK itself are compiled only
by GitHub CI.

## Device checks

None yet. Before calling 3.9 better than 3.8, check on the Chromecast with Google TV: mirroring
from an iPhone in both landscape directions, a long mirroring session, Spotify audio, YouTube,
Rumble and Safari video start and quality, and the Low-latency decoder profile.

| Metric | 3.8 | 3.9 |
|---|---|---|
| Mirroring latency / frame intervals | N/A | N/A |
| URL first frame / start quality | N/A | N/A |
| CPU / heap / thermal | N/A | N/A |
