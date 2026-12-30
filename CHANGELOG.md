# Changelog

All notable changes to PhairPlay will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---


---

## [Unreleased]

---

## [v1.0.0-alpha.11] — 2026-12-31

> **What this release is.** The release that carries the experimental Miracast
> playback and the colours of the mirrored picture on Fire OS.
>
> Miracast no longer fails at the start on Android 12 and earlier: the app explains
> and asks for the location permission that Wi-Fi Direct needs there, while Android 13
> and later use the permission for nearby devices
> ([pull request #35](https://github.com/mazer666/PhairPlay/pull/35)). On top of that
> the release carries an experimental WFD media path — video and stereo audio over UDP
> — behind the scope of CR-0002 and CR-0003, which say plainly that the session is
> unauthenticated and unencrypted.
>
> The colours of the picture: on Fire OS the mirrored picture arrived with red as blue
> and blue as orange, while green stayed correct
> ([issue #36](https://github.com/mazer666/PhairPlay/issues/36), reported on a Fire TV 4K
> with Fire OS 7.7.1.3). The decoder wrote the frames into the SurfaceTexture of a
> TextureView, and Fire OS converts that path wrongly — the classic picture of swapped
> chroma planes. The picture now goes into the SurfaceView of the display itself, so no
> conversion step sits between the hardware decoder and the panel.
>
> The release carries the requirement baseline v4.4 (FR-79) and the device procedure
> DT-23, which proves the colours on a television. **No device test has been
> executed** — the release is an alpha, and the 23 device procedures are still open.

### Fixed
- **The Miracast startup error on Android 12 and earlier.** Turning on Miracast failed
  with a startup error, because Wi-Fi Direct needs the location permission up to API 32.
  The app now explains the permission, asks for it and only then starts the scan.
- **The colours of the mirrored picture on Fire OS.** The decoder wrote the frames into
  the SurfaceTexture of a TextureView, whose buffer is an RGB buffer — the frames were
  converted from YUV to RGB on their way to the screen, and Fire OS mixes up the chroma
  planes there: red appeared as blue, blue as orange, green stayed correct. The picture
  now goes into the SurfaceView of the display itself. The buffer of that surface carries
  the size of the picture, so the decoder never stretches it, and the view shows the
  buffer in the rectangle that fits the picture into the screen.
  ([issue #36](https://github.com/mazer666/PhairPlay/issues/36))

### Added
- **Experimental Miracast playback with stereo sound over UDP.** The receiver now
  discovers WFD sources, answers their RTSP requests and decodes the H.264 stream with
  the hardware decoder — video and stereo audio. Windows and Samsung discovery still
  depend on the receiving device. The session is unauthenticated and unencrypted; the
  scope is written down in CR-0003, and the
  [supported formats and limits](docs/spec/CODEC_MATRIX.md#2-miracast-wfd) name the
  resolutions the receiver accepts.

---

## [v1.0.0-alpha.10] — 2026-12-02

> **What this release is.** The release that carries the rotation of the mirrored
> picture. The receiver advertises the AirPlay feature bit "Screen Rotate", so the sender
> turns the picture when the phone is rotated — and the receiver kept the picture size of
> the first configuration for the whole session
> ([issue #30](https://github.com/mazer666/PhairPlay/issues/30), reported on an iPhone).
> The receiver now recognises the new picture size in the SPS of the next keyframe,
> rebuilds its decoder for it and shows the picture in the new orientation. A sender that
> restarts the data connection — which it may do when it changes the picture size — no
> longer ends the mirror.
>
> The release carries the requirement baseline v4.3 (FR-78) and the device procedure
> DT-22, which proves the behaviour on a television. **No device test has been
> executed** — the release is an alpha, and the 22 device procedures are still open.

### Fixed
- **The mirrored picture did not follow the rotation of the sender.** The receiver
  advertises the AirPlay feature bit "Screen Rotate", but it kept the picture size of the
  first configuration for the whole session: a sender that turned the phone announced the
  new size in the SPS of the next keyframe, and the decoder ignored it — the picture
  stayed stretched. The receiver now recognises the new SPS, rebuilds its decoder for the
  new size and shows the picture in the new orientation. A broken SPS or a missing PPS
  keeps the running decoder alive, because a decoder without a PPS shows nothing at all.
  A sender that restarts the data connection — which it may do when it changes the picture
  size — no longer ends the mirror: the receiver waits for the new connection and
  resynchronises at the next keyframe.
  ([issue #30](https://github.com/mazer666/PhairPlay/issues/30))

### Added
- **Diagnostics for the rotation.** The debug overlay shows how many frames carried an SPS
  in band, how often the picture size changed and how often the sender opened the data
  connection again; the log names the old and the new size. The device procedure DT-22
  proves the behaviour on a television.

---

## [v1.0.0-alpha.9] — 2026-11-30

> **What this release is.** The release that carries the fix of the Back button.
> On a television, Back is the ordinary way out of an app — and pressing it
> switched the whole receiver off: the activity was finished, the task was
> removed, and `onTaskRemoved` then stopped every receiver, so the television
> disappeared from every AirPlay and DLNA picker until someone opened the app
> again ([pull request #29](https://github.com/mazer666/PhairPlay/pull/29),
> reported on a Xiaomi TV Box S 2nd gen). Back now sends the app to the
> background, as the Home button does, and the receiver keeps advertising. If a
> session is on screen, Back still ends it, and the receiver advertises again.
>
> The release also carries the requirement baseline v4.2 (FR-77) and the device
> procedure DT-21, which proves the behaviour on a television. **No device test
> has been executed** — the release is an alpha, and the 21 device procedures are
> still open.

### Fixed
- **Pressing Back on the app's last screen switched the receiver off.** Back
  finished the activity, which removed the task, and `onTaskRemoved` then stopped
  every receiver. The TV disappeared from AirPlay and DLNA pickers until the app
  was opened again. Back now sends the app to the background, as Home does, and
  the receiver keeps advertising. If a session is on screen, Back still ends it,
  then re-advertises. Swiping the app away from Recents still stops the service.

### Added
- **The requirement baseline v4.2** — FR-77 states that the Back button of the
  app never stops the receiver, and DT-21 is the device procedure that proves it
  on a television. The decision behind the button moved out of the Activity into
  the pure function `BackActionResolver`, which the JVM suite checks with
  fourteen cases — among them one that fails if an action ever stops the
  receiver again.

---

## [v1.0.0-alpha.8] — 2026-11-26

> **What this release is.** The release of the *security, compliance and
> production readiness* cycle **and of the three open issues of the television
> reports**: the receiver was invisible in the AirPlay picker on Android 14
> (issue #23), it was found twice and sometimes not at all (issue #24), and the
> screen mirroring of an iPhone had no sound while switching the sound on
> stopped the picture (issue #25). Nothing of the user interface changed; what
> changed is what the app refuses, what the build proves, what the
> documentation claims, and what the receiver announces. **No device test has
> been executed** — the release is an alpha, and the 16 cases of the device
> test plan are still open.

### Added
- **The requirement baseline v4.0** — every requirement with eight attributes,
  a codec matrix, the acceptance criteria with a contradiction register, and a
  **traceability matrix that is generated** instead of written. The generator
  (`scripts/build-traceability.sh`) fails when a requirement loses its proof.
- **Three new gates** — the native libraries (16 KB page size, the ELF and the
  ZIP alignment of the artefacts that were built), the secret scan of the
  repository, and the dependency decisions (the SBOM in the CycloneDX format
  plus the allowlist of the assessed dependencies and the version ceilings of
  the known advisories). Each gate has a self-test that proves it turns red.
- **The third-party notices and the SBOM of the release** — the artefacts of a
  release now say what is inside them.

### Fixed
- **The DLNA renderer could be advertised without being able to serve its
  description** (issue #23, second report, on a Google TV with Android 14). The SSDP
  answer named a `description.xml` on a port that nothing was listening on — a control
  point found the renderer and then waited for a description that never arrived. The
  renderer now checks that its description server really serves before it announces
  anything, rebuilds the server when it stopped, and stops advertising — and shows the
  error in the app — when it cannot serve.

- **The screen mirroring had no sound on an iPhone, and switching the sound on stopped
  the picture** (issue #25, reported with an iPhone as the sender).
  - **The audio socket only listened on the IPv6 wildcard.** The sender delivers the
    audio to the address it used for the RTSP control connection — IPv4 from an
    iPhone, the IPv6 link-local address from a Mac. On the Android TV network stacks
    that do not dual-stack an IPv6 socket onto the LAN's IPv4 interface, the audio
    packet never arrived: the picture came, the television stayed silent. Every other
    socket of the project binds the IPv4 wildcard explicitly for exactly that reason
    (PR #15). The audio socket now binds **both** families on the **same** port — the
    one port the SETUP answer names.
  - **A stream that cannot start no longer fails the whole SETUP.** When the sender
    added the audio stream to a running mirror and the audio server could not be
    started, the whole SETUP was answered with "400 Bad Request" — and the sender tore
    the session down, so the picture stopped as well. A stream that cannot be started
    is now left out of the answer, and the mirror keeps running without it.

- **The receiver was found only some of the time, and sometimes twice** (seen on a
  Xiaomi TV Box S 2nd gen running LineageOS 24 / Android 17, iPhone as the sender).
  Two causes, both measured on the device with `dumpsys servicediscovery`:
  - **Two receiver stacks started at once.** Opening the app sends `ACTION_START`
    from the boot receiver *and* from the app screen; both ran concurrently, so two
    RTSP servers fought over port 7000 and a second `_airplay._tcp` advertisement was
    renamed to `<Name> (AirPlay) (2)` — pointing at a server that was not listening.
    `PhairPlayService` now runs start / stop / restart under one lock and ignores a
    start while the receivers are already running.
  - **Overlapping mDNS restarts leaked registrations.** Every end of a streaming
    session restarted the advertisement, and iOS ends a session over several
    connections, so three restarts ran within 50 ms. A restart also registered again
    before the platform had released the old registration. The result was a stale,
    duplicated `_raop._tcp` entry. `MdnsService.restart` now merges requests that
    arrive within 500 ms and waits (up to 3 s) for the unregistration callbacks before
    it registers again; after a streaming session the advertisement is only renewed
    when it is actually incomplete (`ensureAdvertising`).

- **The receiver was invisible in the AirPlay picker on Android 14** (issue #23,
  reported on an XGIMI MoGo 3 Pro with an iPhone 15 Pro as the sender). Since
  Android 14 the platform registers its own remote-control service
  (`_androidtvremote2._tcp`) under the **device name** of the television, and the
  mDNS daemon checks the instance name for uniqueness **across all service
  types**. A receiver that advertised `_airplay._tcp` under the bare device name
  was therefore rejected with a `NameConflictException` and never answered a
  query — while the app itself looked healthy and the `_raop._tcp` service
  registered without complaint.
  - The `_airplay._tcp` service is now advertised as **`<Device name> (AirPlay)`**,
    which is unique on the device. The name the owner chose stays readable in the
    picker of the sender.
  - A registration that fails anyway is retried under a name with its own
    number, so that a name that is already taken on the network cannot keep the
    receiver invisible.
  - The `_raop._tcp` name is now built by the same rule and stays inside the
    DNS-SD limit of 63 characters — the MAC prefix eats 13 of them, so a long
    device name used to produce a label the daemon rejects.
- **The advertised device id was the same on every television.** The placeholder
  `aa:bb:cc:dd:ee:ff` was used whenever the platform did not hand out the real
  MAC address — which is the case on every Android 10+ device. Two receivers in
  one network claimed the same identity and overwrote each other in the pairing
  cache of the sender. The app now advertises a **random, locally administered
  address** that it generates once per installation and keeps across restarts.
  The hardware address of the television is no longer broadcast (finding
  SEC-12).

- **A stretched picture that the decoder scaled down** — a decoder that scales
  the picture down reports the scaled size as its crop rectangle; a uniform
  scaling does not change the aspect, so the aspect comparison could not see
  it. A crop that shrinks the picture by more than a tenth in one dimension is
  now treated as a scaling, and the size of the stream wins.
- **A plist body could exhaust the stack** — the decoder of the binary
  property lists refused a body above 1 MB and turns every failure of the
  parse, including a `StackOverflowError`, into a refusal instead of letting
  it kill the request thread.
- **Two different rules for the media URL** — the AirPlay stack and the DLNA
  stack had two scheme lists, and the DLNA one was the wider. There is now one
  rule, in one place, and it returns the reason of the refusal.

### Changed
- **The diagnostics report carries no free text** — the name of the sender, the
  title, the artist and the album are replaced by a truncated hash that keeps
  two log lines correlatable and is useless to a reader.
- **The cloud backup excludes the settings** — no state of the app leaves the
  device through the backup of the system.

### Documentation
- **The documentation was consolidated and brought onto the state of the code
  (2026-11-13).** Every number in the documents was measured again:
  634 tests in 72 test classes, 129 translation keys, 16 device test cases,
  225 Kotlin files, 292 classes with a KDoc header, 135 production files.
- **The superseded documents are in one archive** — `docs/archive/` — with the
  banner of the archive rule and the date of the archiving change. The
  security audit of 2026-10-24, the acceptance records of the milestone rounds
  M6 … M12, the review of the pull requests of 2026-10-24, the plan of the
  AirPlay handshake and the previous versions of the project plan, the
  requirements and the acceptance criteria now live there. The index
  `docs/archive/README.md` names the document that replaced each of them.
- **The architecture decision records are in one place** — `docs/adr/` — and
  the documentation policy names the new location.
- **The index lists every live document.** Twelve documents were missing from
  `docs/README.md` (the compliance matrix, the data safety draft, the threat
  model, the traceability matrix, the remediation backlog, the release
  artefacts guide …); they are listed now.
- **The CI state is documented honestly.** The jobs of the `CI` workflow need a
  `self-hosted` runner and the repository has **no runner** — every run since
  2026-11-02 was cancelled. Only the lint is checked on a push; the other
  gates are local measurements. The state and the two ways out are in
  `docs/quality/CI-PIPELINE.md`.

- The compliance matrix of the Google Play Store with the source, the verbatim
  wording and the evidence of every requirement; the data safety draft; the
  checklist of the console; the threat model, the findings and the permission
  list; the risk register and the release readiness.

### Known limitations — unchanged
- **0 of 16 device test cases executed.** The performance numbers (RAM, CPU,
  frame rate, latency) are **not measured**.
- The Google Cast application ID is not registered; the app reports this
  honestly instead of pretending.
- The Miracast media path does not exist (ADR-004).

---

## [v1.0.0-alpha.7] — 2026-11-02

> **What this release is.** The release for the **Google Play Store**: the privacy
> policy is now reachable from inside the app — which Google Play asks for —
> and a new gate makes sure it stays in step with the app. The work for the
> store publication found a wrong certificate fingerprint in the documentation
> that would have broken the Google Cast registration.

### Added
- **Privacy policy in the app** — the settings carry a row *Privacy policy*
  (English, German, French) that opens the policy. On a television without a
  browser the address is shown in a dialog instead, so the row never does
  nothing. Google Play asks for the policy inside the app as well as in the
  store listing.
- **`scripts/check-privacy-policy.sh`** — a new gate: the privacy policy must
  name **every** permission the app declares, must state that it is reachable
  from inside the app and must not be older than the manifest. It runs in CI
  and in the release pipeline.
- **`scripts/test-check-privacy-policy.sh`** — the self-test of that gate with
  six cases, all of them negative: a gate that cannot turn red proves nothing.
  One case covers a permission that is declared over several lines — a
  single-line parser skips it and passes everything.

### Fixed
- **The SHA-1 fingerprint of the signing certificate in the documentation was
  wrong** in four places. The value now in the guides was measured from the
  release keystore and from the published `.aab`:
  `F4:BF:7B:F0:E1:40:1D:0C:33:EE:85:C2:51:FF:24:12:1B:D5:7C:E4`. A Google Cast
  registration with the wrong fingerprint does not start.
  `scripts/cast-registration-info.sh` compares the guide with the keystore now
  and says so when they differ.
- **The release guide named the wrong menu path** for the Android TV opt-in.
  It is *Setup → Advanced settings → Form factors → Add release type →
  Android TV*.

### Documented
- **The measured state of the Play requirements**: Android TV apps need target
  API 34 (the general API 36 rule does not apply to a television app), the
  bundle carries 64-bit libraries, and the native libraries are aligned to
  16 KB page sizes. The order of the steps in the Play Console is documented in
  [`docs/spec/PROJECT_PLAN.md`](docs/spec/PROJECT_PLAN.md#publication-in-the-google-play-store).

---

## [v1.0.0-alpha.6] — 2026-11-02

> **What this release is.** A bug fix for a hardware decoder that scales the
> picture to the panel. The AirPlay mirror was stretched horizontally on the
> Allwinner H726 (Magcubic/Gojodoq HY300, Android 14) — the decoder scaled the
> decoded picture from 498x1080 to 484x712 and reported that scaled size in the
> crop rectangle instead of a real crop. Reported as GitHub issue #21, with a
> detailed root-cause analysis by the reporter.

### Fixed
- **Stretched AirPlay picture on hardware decoders that scale the frame** — some
  decoders scale the decoded picture to the panel and report that scaled size in
  the crop rectangle instead of a real crop. PhairPlay trusted that rectangle and
  stretched the picture horizontally (498x1080 was displayed as 484x712, aspect
  0.68 instead of 0.46). The crop is now only used when its aspect ratio agrees
  with the coded picture parsed from the stream's SPS; otherwise the coded aspect
  wins, which undoes the decoder's distortion. A decoder that rotates the picture
  is handled by comparing the SPS in both orientations. *Implementation:
  `com.phairplay.airplay.OutputSizeResolver`, `VideoDecoder.publishOutputSize`.
  Proof: `OutputSizeResolverTest` (12 tests). The device test case **DT-16**
  describes how to check it on a television.*

---

## [v1.0.0-alpha.5] — 2026-10-25

> **What this release is.** Google Play Store preparation and macOS release
> hardening. The release pipeline now builds and verifies the signed Google Play
> Store Android App Bundle (`PhairPlay-1.0.0-alpha.5-GoogleTV.aab`) alongside
> both release APKs, ships with the store graphics and submission guide, and is
> signed with the owner's primary release keystore.

### Added
- **Google Play Store bundle (`.aab`) in the release pipeline** — `scripts/release.sh`
  now builds `:app:bundleGoogletvRelease`, verifies the bundle signature with
  `jarsigner`, and uploads `PhairPlay-<version>-GoogleTV.aab` to the GitHub
  release alongside the Google TV and Fire TV APKs.
- **`docs/guides/GOOGLE_PLAY_STORE.md` and `docs/playstore/assets/`** — step-by-step
  Play Console submission guide (Android TV form factor opt-in, Data Safety and
  Foreground Service declarations, store listing copy) and pixel-accurate store
  graphics (`512x512` icon, `1024x500` feature graphic, `1280x720` TV banner,
  and two `1920x1080` 16:9 TV screenshots).

### Fixed
- **`scripts/cast-registration-info.sh` on macOS** — locates a working JDK 17
  `keytool` before falling back to the macOS `/usr/bin/keytool` stub, forces
  English `keytool` output (`-J-Duser.language=en`) so certificate owner parsing
  succeeds on non-English locales, and supports single-quoted values in
  `release.env`.
- **`scripts/check-kdoc-headers.sh` and `scripts/check-i18n-completeness.sh` on
  macOS Bash 3.2** — reads embedded AWK programs via `read -r -d ''` instead of
  `$(cat <<'AWK')` so Bash 3.2 does not fail on literal `)` inside heredocs.

---

## [v1.0.0-alpha.4] — 2026-10-25

> **What this release is.** The app now measures its own resource usage against
> the budgets of the project, so two of the four performance criteria stop being
> "not measured" — the owner reads them off the screen while the 30-minute test
> runs.
>
> **This release was cut with the project's own tool.** `./scripts/release.sh
> v1.0.0-alpha.4` ran the quality gate, the test suite, the version bump, both
> builds, the signature check, the tag and the upload. It refused to publish
> twice before it succeeded: once because `apksigner` could not be found (an
> unsigned APK must not be published) and once because the push had no
> credentials. Both failures were real and both stopped the release.
>
> **Platforms:** Google TV (Android 10+) and Fire TV (Android 7.1+), signed with
> the same key as alpha.1 to alpha.3 — the installation updates in place.

### Added
- **The diagnostics screen measures the app's own resource usage** against the
  budgets of the project: the resident memory of the process (NFR-03, 150 MB) and
  its CPU load (NFR-04, 30 %). The CPU load is computed from the process counters
  in `/proc/self/stat`, not from a platform-wide average.
- The measurement has **three** states: **OK**, **over budget** and **not
  measured**. A value that cannot be measured is never shown as a green tick.
- The budgets live in exactly one place (`PerformanceBudgets`), and a test
  proves that they still carry the values of the requirement.

### Fixed
- The release script finds `aapt2` and `apksigner` without a pipeline, so the
  artifact check also works in shells where a glob does not survive a pipe.

---

## [v1.0.0-alpha.3] — 2026-10-25

> **What this release is.** Three things that make the project easier to ship and
> easier to debug: the owner can cut a release himself with one command, the
> owner can check from a laptop whether the television sees the phone, and the
> diagnostics screen shows the session that is streaming right now.
>
> **It is an alpha.** No television has ever run this build: 0 of the 15 device
> test cases of `docs/guides/DEVICE_TEST_PLAN.md` have been executed.
>
> **Platforms:** Google TV (Android 10+) and Fire TV (Android 7.1+), signed with
> the same key as alpha.1 and alpha.2 — the installation updates in place.

### Added
- **`scripts/release.sh` cuts a release in one command** and refuses to publish
  anything it has not checked itself: the quality gate has to be green, the
  version inside the APK has to match the tag, the APK has to be signed. It
  publishes through the GitHub REST API, so the GitHub CLI is no longer needed.
- **`docs/guides/RELEASING.md`** — the guide for the owner: the three commands,
  where the key and the token live (and where they must not), what to do when
  the gate is red, and a table of the errors that can happen.
- **`scripts/device-check.sh`** — a network check the owner runs from a laptop in
  the same WLAN: it searches for the renderer over SSDP, fetches the device
  description, compares the address in the description URL with the laptop's
  own address, and tests the AirPlay port. It ends with a verdict and a sentence
  naming the next action.
- **`docs/guides/NETWORK_CHECK.md`** — the guide for that check, with realistic
  example output.
- **`scripts/test-device-check.sh`** — the self-test of the check: 28 assertions
  over 7 cases, positive and negative, running in seconds without a television.

### Changed
- The diagnostics report names the sender that is streaming right now, the
  protocol and the duration of the session — formatted for the language of the
  reader.
- The CI gate applies the file size rule to the shell scripts as well; until now
  it only checked Kotlin files.

---

## [v1.0.0-alpha.2] — 2026-10-25

> **What this release is.** Three milestones on top of `v1.0.0-alpha.1`: the receiver
> becomes visible again after a network loss, the app explains (and checks) its own
> state, and the language handling is completed.
>
> **It is an alpha.** No television has ever run this build: 0 of the 15 device test
> cases of `docs/guides/DEVICE_TEST_PLAN.md` have been executed. The new diagnostics
> screen exists to make those cases faster to diagnose — use it when you report a
> problem.
>
> **Platforms:** Google TV (Android 10+) and Fire TV (Android 7.1+), both signed with
> the same key as alpha.1 — an alpha.1 installation updates in place.

### Added
- **A diagnostics screen** (Settings → Diagnostics): the local address a television
  must reach, the listening ports, the state of every protocol and of the service.
- **A self-test that runs on the device**: is there a usable IPv4 address, does the
  device answer its own SSDP search, does the description server answer with HTTP 200,
  does something listen on the AirPlay port, how much memory does the app process
  use. Every check reports a measured value; a check that cannot measure says
  "not measured" instead of guessing.
- **Copy to the clipboard** for the whole report, so it can be pasted into an issue.
- The app now **offers its languages** (EN, DE, FR) to the system — on Android 13+
  the language can be chosen per app.
- `LocaleFormatting` — locale-aware formatting of numbers, byte sizes, durations and
  timestamps. The Arabic case is proven by the test suite: the output uses
  Arabic-Indic digits, not ASCII ones.

### Fixed
- **The receiver disappears after a network loss.** The AirPlay announcement recovered
  before, the UPnP/DLNA renderer did not: its SSDP announcements were sent once at
  startup, and the description URL still pointed at the IP address the device had
  before the outage. Both receivers now re-advertise, and the DLNA renderer rebuilds
  its description server when the address changed.

### Changed
- The diagnostic counts are expressed as plural resources (`1 byte` / `1842 bytes`),
  which is what the Android lint asks for — and what is correct.
- The FR-61 deviation in `docs/spec/REQUIREMENTS.md` is closed, and with it the
  corresponding rows of `docs/archive/M08-ACCEPTANCE_2026-11-13.md`.

---

## [v1.0.0-alpha.1] — 2026-10-25

> **What this release is.** The first build that carries the M6–M12 cycle with the
> three security findings closed, the quality gate green and the documentation
> brought onto the state of the code. It ships **both platforms** — a Google TV APK
> (Android 10+) and a Fire TV APK (Android 7.1+).
>
> **It is an alpha.** No television has ever run this build: 0 of the 15 device test
> cases of `docs/guides/DEVICE_TEST_PLAN.md` have been executed, because no hardware
> was available where it was built. The release notes of the tag list every case
> that is still open.
>
> **The release plan is binding.** When alpha, beta and stable releases are built,
> which conditions trigger them and which platform each of them ships is documented
> in [`docs/spec/PROJECT_PLAN.md`](docs/spec/PROJECT_PLAN.md#release-schedule).

### Security
- The DLNA media URI is checked against an address policy: loopback, link-local
  (including the cloud metadata address), multicast, broadcast, reserved ranges and
  obfuscated IPv4 notations are refused.
- A media URL that the receiver would have to fetch itself is limited to `http`
  and `https`; everything else is answered with `400 Bad Request`.
- Image decoding is bounded: an edge length of 4096 px and a pixel budget keep a
  malicious photo from exhausting the memory of the television.
- A fragmented RTP unit is capped at 8 MB; the check happens before the unit is
  appended, and an incomplete unit is discarded instead of being carried over.

### Added
- A binding release schedule with the triggers for alpha, beta and stable releases
  and the platform each of them ships.
- `docs/archive/M06-ACCEPTANCE_2026-11-13.md` … `docs/archive/M12-ACCEPTANCE_2026-11-13.md` — the
  acceptance records of the milestones M6 … M12.
- `docs/guides/DEVICE_TEST_PLAN.md` — 15 copy-pasteable device test cases.

### Changed
- The documentation now describes the state the code is actually in: the README no
  longer calls the DLNA renderer "planned", the architecture overview lists the real
  classes, and every number in a document is a measurement with its command next
  to it.
- The CI quality gate checks the file size, the KDoc headers, the documentation
  links and the language completeness; the Android lint runs for both flavours.

### Known limitations
- Miracast is a control plane only — a real media path needs a system-level WFD
  stack that a sideloaded app cannot register for (`docs/adr/ADR-004-miracast-media-path.md`).
- Google Cast is not included: the Cast SDK needs a registered application ID.
- The release APKs are signed with a new key. An installation from the Play Store
  has to be removed first.

---

## [Unreleased]

### Fixed

- On Android 12 and earlier, turning on Miracast now explains and requests
  the location permission Wi-Fi Direct needs, avoiding a startup error.

> **Scope of this entry.** This entry describes the cycle that produced the
> milestone status audit M0 … M12, the acceptance records, the risk register and
> the quality gate, plus the three points the team leader closed afterwards: the
> **CI quality gate**, the **Android lint** and the **address policy of the
> DLNA media URI**. Everything listed here is **in the tree**; nothing is
> announced as working on a device, because no device test has been executed
> (0 of 15 cases of `docs/guides/DEVICE_TEST_PLAN.md`).

### Added
- `SECURITY.md` — the security policy: threat model, the hardening guarantees the code enforces, the supported versions, and how to report a vulnerability privately.
- `PRIVACY.md` — the data protection statement: what leaves the television, what is stored on it, the permissions and their justification, and the explicit zero-telemetry commitment.
- `docs/security/FINDINGS.md` — the security and privacy review of 1.0.0-beta.3 with 14 findings, each with its attack path, a concrete fix and a negative test.
- `docs/project/RISKS.md` — the maintained risk register: 17 entries with likelihood, impact, countermeasure, owner and status.
- `docs/project/RELEASE_READINESS.md` — the release readiness checklist for a stable v1.0.0: what is proven, what is open, in which order it has to be closed, and what genuinely needs real hardware.
- `docs/archive/M06-ACCEPTANCE_2026-11-13.md` … `docs/archive/M12-ACCEPTANCE_2026-11-13.md` — the acceptance records of the milestones M6 … M12. Each one states, for every criterion, whether it is proven by a test, proven only on the code, or still open — and why.
- `docs/guides/DEVICE_TEST_PLAN.md` — the device test plan with 15 copy-pasteable cases (DT-01 … DT-15), the hardware and software prerequisites, the time limits per case and a result sheet.
- `docs/archive/QA-QUALITY-GATE-ACCEPTANCE_2026-11-13.md`, `docs/archive/QA-I18N-ACCEPTANCE_2026-11-13.md`, `docs/archive/QA-DEVICE-TEST-ACCEPTANCE_2026-11-13.md` — the acceptance records of the quality gate, of the language coverage and of the device test plan.
- `docs/quality/CI-PIPELINE.md` — the raw protocol of the negative test of the four check scripts (22 cases, green → red → green).

### Changed
- **The DLNA renderer is now a documented, delivered part of the product** — the milestone M12 was "planned" in the project plan; the package `com.phairplay.dlna` exists with 29 production files and 157 of the 457 green JVM tests of the measured run (169 test methods in the tree today). `docs/spec/PROJECT_PLAN.md` now says so, and the per-sub-phase boxes reflect the code.
- **The specification documents were realigned with the code.** `docs/spec/REQUIREMENTS.md` v3.0 adds FR-44 … FR-70 and NFR-26 … NFR-31, states the implementation status of every amended requirement and removes the "DLNA / UPnP — Out of scope — Not planned" line that contradicted ADR-004 and the code. `docs/spec/ACCEPTANCE_CRITERIA.md` v2.0 introduces the `AC-M<n>.<m>` identifiers for M6 … M12 and the mapping table between the acceptance rounds and the milestones. `docs/spec/TECHNICAL_SPEC.md` v1.3 describes the fourth receiver and the DLNA hardening guarantees.
- **The five largest source files were split.** `RtspHandler.kt` went from 1024 to 267 lines (twelve new files, the original class stays as the facade), `PhairPlayService.kt` from 650 to 289, `AirPlayReceiver.kt` from 658 to 374, `MdnsService.kt` from 527 to 338, `AudioStreamServer.kt` from 503 to 259. The public API of each class is unchanged; the moved symbols keep their signature and their visibility.
- **The CI got a quality gate.** `.github/workflows/ci.yml` has a new job `quality-gate` that runs four repository structure checks — file size, KDoc headers, documentation links and language completeness — and fails the build on a violation. `lint.yml` additionally fails when a lint run produced no report, and the APK upload fails when no APK was built.
- **The language coverage was completed.** `values-de/strings.xml` and `values-fr/strings.xml` now carry all 80 keys of the base file; the base file's header comment no longer allows omitting a key.

### Security
- **The AirPlay URL mode no longer fetches an arbitrary address.** In the URL mode the sender names the address and the television fetches it, so a single `POST /play` from any device in the network could aim the receiver at a router admin page, a NAS, a printer or a camera and play the answer on the screen; a `file://` URL additionally turned the receiver into a file reader for everything the app's own UID may read. `POST /play` now applies `FetchableUrlPolicy`: only `http` and `https` may be fetched, the URL must be free of control characters and at most 4096 characters long, and the host must pass the shared address policy `HostAddressPolicy` — the loopback of the receiver, the link-local range (and with it the cloud metadata service of the router `169.254.169.254`), the multicast and broadcast ranges and the obfuscated notations of an address are refused. A refused URL is answered with `400 Bad Request` and the player is never asked to fetch it. A public address stays allowed on purpose: the sender decides which medium the owner wants to see, and PhairPlay itself sends nothing.
- **The DLNA media URI has an address policy.** A control point names the media URL in `SetAVTransportURI`, and the television fetches it itself — a hostile device on the network could therefore aim the TV at the cloud metadata service of the router (`169.254.169.254`) and read the answer, which contains credentials, as if the TV had asked for it. The new `HostAddressPolicy` refuses the loopback (`127.0.0.0/8`, `::1`, `::ffff:127.0.0.1`), the reserved range `0.0.0.0/8`, the link-local range, the multicast range, the broadcast address, the reserved range `240.0.0.0/4`, the further metadata addresses (`100.100.100.200`, `192.0.0.192`, `fd00:ec2::254`), the known metadata host names, the non-standard notations of an IPv4 address (decimal `2130706433`, octal `0177.0.0.1`, hexadecimal `0x7f000001`) and every URI that hides the real host behind a user info part. It is covered by `HostAddressPolicyTest` (11 test methods) and a new case in `DlnaMediaUriTest`.
- **Central log reduction.** Every message that goes through `com.phairplay.util.Logger` is now reduced before it reaches the log: the host part of an IP address, the device-specific half of a MAC address, complete UUIDs, and the credentials and query string of a URL are replaced by placeholders. A logged exception is copied and sanitised as well, because exception messages repeat the value that caused them. The reduction is on by default in every build — a debug build and a release build log the same, reduced data — and can be switched off for a local debugging session with `Logger.setRedactionMode(LogRedactionMode.OFF)`.
- **The location permissions are bounded.** `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` are now capped at API 32, and `NEARBY_WIFI_DEVICES` carries `android:usesPermissionFlags="neverForLocation"`. A television running Android 13 or newer therefore no longer declares a location permission at all. The runtime behaviour is unchanged — the permissions were never granted, because the app never requests them.
- **The GENA event now actually reaches the control point.** `HttpURLConnection` refuses the HTTP method `NOTIFY`, so the `LastChange` event was never delivered. It now goes out over a raw socket.
- **A picture can no longer blow up the receiver.** A photo that is small on the wire but enormous once decoded — 20 000 × 20 000 px is well under the 25 MB payload limit and would have cost 1.6 GB of pixels — was decoded with `BitmapFactory.decodeByteArray` without bounds and without sampling, and killed the app with an `OutOfMemoryError`. The new `com.phairplay.util.SafeBitmapDecoder` reads the dimensions first, refuses what does not fit into the pixel budget and downsamples the rest with an `inSampleSize`, so the pixels are never allocated at full size. `PhotoScreen` and the album artwork of `NowPlayingScreen` use it. The downsampling arithmetic is the same one the DLNA photo path already used.

### Fixed
- **The CI quality gate is green.** The KDoc check reported 16 class declarations without a KDoc header; all 16 now have one (`OK: KDoc header check passed — 227 class declaration(s) checked, all of them have a KDoc header.`). The three files above the soft limit of 400 lines were split as well: `MainActivity.kt` 447 → 348 lines (the navigation and the service binding moved to `ui/FragmentNavigator.kt` and `ui/ServiceConnectionBinder.kt`), `miracast/MiracastReceiver.kt` 439 → 260 lines (the WFD RTSP server moved to `miracast/WfdRtspServer.kt`), `airplay/RtspHandlerTest.kt` 413 → `RtspHandlerHandshakeTest.kt` and `RtspHandlerSessionTest.kt` with the shared helper `TestableRtspHandler.kt`. The size check is now warning-free: `184 file(s) checked, none above the hard limit of 550 lines, 0 warning(s) above the soft limit of 400 lines.`
- **The Android lint is green for both flavours.** The only finding was `Attribute usesPermissionFlags is only used in API level 31 and higher (current min is 29)` — the attribute belongs to the promise that PhairPlay never derives a location from a Wi-Fi result, so it stays and is now marked with `tools:targetApi="31"`. Both variants are analysed: `:app:lintGoogletvDebug` and `:app:lintFiretvDebug` report `No issues found.` The Fire TV flavour was analysed for the first time in this round.
- The manifest claimed that `ACCESS_WIFI_STATE` is used to read the IP and MAC address. It is not: both are read with `java.net.NetworkInterface`, which needs no permission. The comment and the unused `WifiManager` import are gone.
- The mirroring frame queue is bounded by **32 MB**, not 64 MB. The 1.0.0-beta.3 entry said 64 MB; the code (`MirrorFrameQueue.DEFAULT_MAX_BYTES`) says 32 MB, and the unit test asserts 32 MB.
- **The reassembled FU-A unit is bounded.** The cap of 2 MB applied to a single RTP packet, not to the NAL unit that is assembled from many of them. A peer that opened a fragmented unit and never sent the end bit grew the accumulator until the process died with an `OutOfMemoryError`. `RtpInterleaved.MAX_FUA_BYTES` (8 MB) now caps the unit, the check runs **before** the append, and a fragment that would cross the cap is discarded together with the incomplete unit — so the next start fragment begins a clean unit again.

### Known limitations of this build
- **No device test has been executed.** The 15 cases of the device test plan have never been run; the acceptance records mark every criterion that needs hardware as open.
- **The DLNA media URI is still not restricted to `http`/`https`.** `DlnaMediaUri` accepts `file`, `smb`, `ftp` and other schemes. That is a deliberate decision for the compatibility with real control points, but it means the scheme reduction of the change request CR-01 is still open. The *address* of the URI is now checked (see **Security**); what stays open is the scheme list, the accepted **public addresses** and the **host names**, which are not resolved — a name that points at a link-local address remains a residual risk.
- **The cleartext `http://` media fetch is probably blocked on API 35.** The app declares no `network_security_config.xml`; the platform default refuses cleartext. Whether the DLNA media path works at all on a current device is therefore unproven.
- **The picture decoder is only covered by its rule, not by its decoding.** `BitmapFactory` is part of the Android framework and does not exist in the pure JVM test module. `SafeBitmapDecoderTest` therefore proves the dimension and pixel budget in front of the decoder; the decoding path itself needs an instrumented test on a real device.
- **The README understates the DLNA status** ("planned") and the version. The README belongs to the docs track; the correction is proposed in the project handover and not applied here.

---

## [1.0.0-beta.3] - 2026-10-24

### Added

**UPnP / DLNA MediaRenderer — discovery and control plane (ADR-004 phases D1 + D2)**
- The TV appears as a DLNA MediaRenderer in Windows "Cast to Device", VLC and mobile UPnP controllers.
- SSDP discovery (`SsdpAdvertiser`): advertises `urn:schemas-upnp-org:device:MediaRenderer:1` and answers `M-SEARCH` queries.
- Device description server (`DlnaDescriptionServer`): serves the UPnP device descriptor and the SCPD over a bounded, non-blocking HTTP server (2 s socket timeout, 16 KB header budget, 64 KB body budget, 8 KB per-line limit).
- SOAP dispatcher (`DlnaSoapDispatcher`): `ConnectionManager:1`, `AVTransport:1` and `RenderingControl:1` actions, parsed with a hardened XML reader (`FEATURE_SECURE_PROCESSING`, doctype declarations and external entities disabled).
- GENA eventing (`GenaEventManager`): `LastChange` notifications; callback URLs are restricted to private IPv4 addresses inside the local subnet (SSRF hardening).
- `MediaCapabilities`: detects what the device can decode and logs it at service start. The protocol list that the renderer advertises comes from `DlnaProtocolInfo`, a fixed list that describes what the renderer can pull.
- Settings toggle "UPnP / DLNA Receiver" and a status card on the Home screen (en / de / fr).
- Protocol isolation per ADR-004: all DLNA logic lives in `com.phairplay.dlna`; the AirPlay 2 stack is untouched. DLNA is an additional, independently switchable protocol — it does not replace Miracast or Google Cast.
- Media playback (phase D3) is **not** part of this release as a published feature: the wiring exists in the code (`DlnaReceiver` hands the URI to the video player), but it has never been run on a device, and the platform blocks the cleartext `http://` fetch on API 35 until a network security configuration exists. See the known limitations of the release.

**Bring the app forward when a mirroring session starts (PR #19)**
- A mirroring session that begins while the app is in the background now opens the streaming screen instead of showing a black surface until the app is opened by hand. Requires the optional "Display over other apps" permission; without it the behaviour is unchanged.
- Audio-only sessions are deliberately **not** brought to the front — a podcast or Apple Music stream no longer interrupts whatever is on screen.

**Mirroring recovery across resolution changes (PR #17)**
- The H.264 SPS parser accepts raw and Annex-B input through one shared implementation; the SPS prefix is no longer misread as profile fields.
- A missed codec input no longer discards the only IDR available after a reconfiguration — the decoder retries once on a codec rebuilt with the cached SPS/PPS.
- The display uses a fixed-size `TextureView` with matrix-based aspect fitting, so a resolution change no longer freezes the picture.
- A diagnostics overlay reports received / submitted / output / render-callback / texture-update counters, the display refresh rate and the recovery attempts.

### Fixed
- **AirPlay did not appear in the sender's device list (issue #18)**: four separate defects made the receiver invisible — protocol switches and the device name in Settings were only persisted and never applied to the running service; a failed mDNS registration was never retried; `FAILURE_ALREADY_ACTIVE` was treated as a success; and the Home screen reported "Disabled — Enable in Settings" for a receiver that was enabled and advertising.
- **mDNS registration could not recover**: the two mDNS services are now registered independently with a bounded retry (1 s / 3 s / 6 s), a failed service no longer tears down its sibling, and a permanently failing advertisement ends in an explicit error state instead of silently disappearing from every AirPlay picker.
- **mDNS churn on network transitions**: re-advertisement now happens only after the last network was actually lost. Previously the first `NetworkCallback.onAvailable` raced the initial registration and unregistered it again, which is what produced the platform's "Exceeded max outstanding requests" refusal.
- **Misleading status text**: a protocol card that is disabled because the service is stopped now says "Start the service to advertise" instead of pointing at a setting that was already correct.
- **Advertised device names**: the name is sanitised before registration (control characters removed, capped at the DNS-SD limit of 63 characters). A name the platform's mDNS daemon rejects used to take the whole AirPlay receiver down.

### Security
- The H.264 SPS parser computes Exp-Golomb codes in 64-bit arithmetic and rejects values above the plausible range, so a crafted SPS can no longer overflow into a bogus picture size.
- The mirroring frame queue is now bounded by bytes (32 MB) as well as by item count (90). Previously 90 frames of the permitted 8 MB each could keep ~720 MB alive and OOM the receiver.
- The DLNA description server bounds the length of a single request and header line and drains a rejected request before closing, so a client cannot make it buffer an unbounded line.

---
## [1.0.0-beta.2] - 2026-10-09

### Fixed
- **Screen awake during playback**: Prevent TV screensaver / sleep from activating during active AirPlay mirroring or audio streaming (`FLAG_KEEP_SCREEN_ON`). Fixes session teardown after ~19 minutes on Fire TV and Google TV (PR #13).
- **mDNS recovery after standby / network drop**: Automatically re-advertise AirPlay via mDNS when network connectivity returns after device standby or Wi-Fi reconnect (PR #13).
- **Wi-Fi multicast packet loss**: Acquire `WifiManager.MulticastLock` while advertising to ensure sender discovery packets are received reliably in power-saving mode (PR #13).
- **iOS 17+ AirPlay 2 mirroring SETUP limit**: Raised RTSP message size cap (`MAX_MESSAGE_BYTES`) from 64 KB to 1 MB, resolving `Request body too large` errors during binary plist negotiation on newer iOS senders (PR #11).
- **IPv4 wildcard socket binding**: Explicitly bind RTSP, event, audio, and mirror sockets to `0.0.0.0` to ensure compatibility with Android TV network stacks (e.g. Philips/Sony) where dual-stack IPv6 sockets dropped IPv4 SYNs (PR #15).

---

## [1.0.0-beta.1] - 2026-06-14

### Added

**AirPlay 2 receiver — full stack**
- Screen mirroring (H.264) from macOS 12+ and iOS/iPadOS 16+ via RTSP on port 7000
- FairPlay session decryption: fp-setup v2 (RAOP audio) and v3 (mirroring/Safari) via native libplayfair (JNI); legacy rsaaeskey RSA-OAEP recovery for AirPort Express compatibility
- HomeKit-style pairing: Ed25519 identity, X25519 ECDH key agreement, controller key persistence (`PairingStore`), failed-attempt lockout
- Legacy SRP-6a PIN pairing with on-screen PIN entry screen (`LegacyPairSetupPin`, `PinScreen`)
- `MirrorStreamServer` + `MirrorCrypto` — interleaved RTP reassembly, AES-128-CTR stream decryption (keystream always advanced to prevent reuse)
- `AudioStreamServer` — mirror realtime audio (type 96): UDP RTP, AES-128-CBC, AAC-ELD/AAC-LC decode via MediaCodec, RAOP retransmit, AudioTrack with volume
- `AlacDecoder` + native libalac — RAOP/SDP audio path: AES-128-CBC (per-packet IV) + Apple's ALAC decoder; decode-health mute guard (wrong key → silence, not static)
- `BufferedAudioServer` — AirPlay 2 buffered audio (type 103) accepted and instrumented
- `AirPlayVideoPlayer` — AirPlay video URL mode (`/play`) + transport controls (play/pause/scrub/stop)
- `NowPlayingInfo` (DMAP parser) + album artwork → `NowPlayingScreen` overlay
- `DacpClient` — `_dacp._tcp` discovery + reverse transport control from TV remote to sender (play/pause/skip/volume)
- `AirPlayNtpClient` — Apple NTP for A/V synchronisation
- `InfoResponder` — `GET /info` capability advertisement (plist)
- `PlistCodec` — Apple binary plist encode/decode
- `RaopRsa` — legacy rsaaeskey recovery (RSA-OAEP, AirPort Express key)
- `StreamStats` — per-session RTP statistics (packet count, duplicates, queue drops)
- `Base64Util` — pure-JVM Base64 so SDP parsing is testable without Android framework
- `SdpParser` — extended: codec/encryption/channel/rate parsing for all AirPlay audio types
- Aspect-fit (letterbox/pillarbox) video rendering with black background in `StreamingScreen`
- Real PNG bitmap launcher icon and TV banner (replaces placeholder XML)
- Mirror Audio toggle and PIN-auth toggle in Settings
- Receiver survives app restart/relaunch; mirroring and audio stop cleanly on app exit

**Native layer**
- CMake build for all ABIs (armeabi-v7a, arm64-v8a, x86, x86_64)
- `fairplay_jni.c` — JNI bridge for `playfair_decrypt` with full null/length/OOM validation
- Apple ALAC decoder (C++, vendored) + JNI bridge (`alac_jni.cpp`)
- Reverse-engineered FairPlay (C, `playfair/`) compiled for all ABIs
- Strict-aliasing fix in `modified_md5.c` (union type-punning) and `sap_hash.c` (memcpy + union)

**Test suite**
- 247 unit tests, 0 failures: FairPlay, RaopRsa, Base64Util, ALAC cookie, DMAP, legacy PIN SRP, audio stream server, RTSP handler, service controller
- Robolectric added for framework-dependent tests (Android Base64, Intent, etc.)

**Release infrastructure**
- `scripts/release.sh` — local release script: builds signed GoogleTV + FireTV APKs, creates git tag, publishes GitHub Release via `gh` CLI (no CI minutes consumed)
- First signed GitHub Release: [v1.0.0-beta.1](https://github.com/mazer666/PhairPlay/releases/tag/v1.0.0-beta.1)

### Changed
- `VideoDecoder`: SPS/PPS-driven reinit on resolution change, self-heal on decoder error, keyframe resync after drops, decoupled network reader (bounded queue, drop-under-load), re-attach to Surface after backgrounding
- `AudioPlayer`: extended to support ALAC and new audio stream types from `AudioStreamServer`
- `RtspHandler`: extended to 700+ lines — handles all AirPlay 2 verbs (ANNOUNCE, SETUP plist+SDP, RECORD, TEARDOWN stream-scoped, GET/SET_PARAMETER, FLUSH, PAUSE, photo PUT/DELETE, `/play`, `/rate`, `/scrub`, `/stop`, `/feedback`, buffered-audio control)
- `AirPlayReceiver`: event channel socket now closed via `use {}` block (fixes file-descriptor leak)
- `SettingsFragment`: mirror audio and PIN-auth toggles added

### Fixed
- `DatagramPacket` length reset before each `receive()` call in `AudioStreamServer` — prevented packet truncation when a smaller packet arrived first
- JNI bridge (`fairplay_jni.c`) now validates input arrays for null, length, and OOM before native access — prevents out-of-bounds reads and native crashes
- Strict-aliasing UB in `modified_md5.c` and `sap_hash.c` — union + memcpy replaces direct `uint32_t*` cast of `unsigned char*`
- `Cipher.getInstance()` moved out of hot path in `AudioStreamServer` (~92 allocations/s → 1 per session)

---

<!-- Format:
## [X.Y.Z] - YYYY-MM-DD

### Added
### Changed
### Fixed
### Removed
### Security
### Known limitations of this build
-->
