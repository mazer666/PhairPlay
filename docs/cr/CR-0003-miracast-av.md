# CR-0003 — Screen mirroring with sound

Owner request for FR-13 through FR-17. Proposed extension to CR-0002.
Keep FR-58 and ADR-004. Native interoperability remains open pending device tests.

## Limits and security

Only use trusted local networks. The receiver advertises a temporary DNS-SD
identifier and accepts unauthenticated clear Source Ready messages up to
4096 bytes on TCP 7250. The callback is restricted to the requesting private
address on a non-privileged port. Android can also identify a source that owns
an existing Wi-Fi Direct group. The UDP worker checks the RTSP peer address,
source port and RTP source identifier. These checks do not authenticate a user.
No new permissions, dependencies or persistent settings. Media stays in memory.
See the [format limits](../spec/CODEC_MATRIX.md#2-miracast-wfd).

Android restricts native display advertising to privileged apps. DNS-SD cannot
guarantee that either sender lists the display. A sink-owned group, PIN,
encrypted infrastructure sessions and HDCP are unsupported. No performance
or compatibility milestone is claimed.

## Verification

Use a separate receiver and source on the same trusted network with Wi-Fi
enabled. Turn Miracast on in PhairPlay, grant Nearby devices and keep Home open.
Run each sender independently with a non-protected video containing a visible
clap and matching sound.

| Step | How to verify | Pass condition |
|---|---|---|
| Discovery | Open Win+K on Windows 10/11 or Quick Settings → Smart View on Galaxy | The display appears without a helper app |
| Playback | Select the display, accept the connection and play the clip for one minute | Motion and both stereo channels play on the receiver, clap drift stays within 40 ms |
| Recovery | Disconnect using the sender and repeat | Home returns and a second session plays |
| Protocol | Run `./gradlew :test-runner:test` | WfdSessionTest passes including malformed input and packet loss |

Record OS versions and the first failed step separately. A synthetic source
cannot establish that Windows or Samsung discovers the device.

## Device evidence, 2026-12-20

Galaxy S25+ (SM-S936B), Fire TV debug build. A local synthetic fixture
sent clear Source Ready, negotiated UDP, then sent a six-second 720p
moving pattern and 48 kHz stereo tone. The source used an ephemeral RTSP
port. The local DNS-SD query `dns-sd -L PhairPlay _display._tcp local`
resolved the phone on TCP 7250.

| End of stream | Surface output buffers | AudioTrack frames written / played |
|---|---:|---:|
| Immediate Stop Projection | 180 | 288000 / 287040 |
| Reconnection, 150 ms drain before RTSP teardown | 180 | 288000 / 288000 |

The immediate stop closed RTSP and discarded the final 20 ms of sound.
These are Android counters. They do not measure audible output, display
refresh, lip sync or latency. Windows and Smart View were not available.
The fixture does not advertise or capture a desktop and is outside this repository.
