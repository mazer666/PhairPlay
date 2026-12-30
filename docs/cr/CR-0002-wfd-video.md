# CR-0002 — Local WFD video test profile

Owner request, 2026-12-20. Product and Project scope review for FR-15,
FR-58 and FR-60. ADR-004 protocol isolation and public APIs remain required.

## Decision

Extend the existing RTSP listener with a limited clear H.264 video path.
Limit playback to the [receiver profile](../spec/CODEC_MATRIX.md#2-miracast-wfd).
No milestone promotion, audio, HDCP, HEVC or native sender compatibility claim.

## Risk and verification

The existing local port accepts untrusted media. Bound packet and access
unit sizes, reject malformed framing, restrict peers to the LAN and use
hardware decoding. No new app permission or persisted media. Use a trusted
network because the video is unencrypted.

| How to verify | Pass condition |
|---|---|
| JVM suite | Valid video reaches the frame callback. Truncated or oversized inputs fail closed |
| Play a moving test pattern in the supported format on a phone | Two phone screenshots show different expected frames and teardown restores Home |
