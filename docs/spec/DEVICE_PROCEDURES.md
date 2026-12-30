# PhairPlay – Device Procedures of the v4.0 baseline

Version: 4.0
Status: Active
Date: 2026-11-05
Owner: product track (`docs/spec/`)

> **Why this document exists.** The acceptance criteria of the project distinguish
> between a criterion that a build server can prove and a criterion that needs a
> real television. The second kind is written as a **device procedure** with the
> identifier `DT-xx`.
>
> * **DT-01 … DT-16** are defined in
>   [`../guides/DEVICE_TEST_PLAN.md`](../guides/DEVICE_TEST_PLAN.md) — the plan the
>   owner runs on a Google TV and a Fire TV. That document belongs to the QA track
>   and is not changed here.
> * **DT-17 … DT-23** are defined **here**. They are the procedures that the
>   requirements of the v4.0 baseline needed and that the existing plan does not
>   cover: the cleartext configuration of the LAN, the log of a release build and
>   the installation from the store.
>
> **The contract between the two documents.** A requirement may only be proven on
> a device by a `DT-xx` that is **defined** — a procedure that nobody wrote is not
> a proof. The generator of the traceability matrix checks this:
> `scripts/build-traceability.sh` reads the `DT-xx` of a requirement and looks it
> up in this document and in the device test plan. A `DT-xx` that is named but not
> defined makes the generator fail.

---

## DT-17 — Cleartext HTTP inside the LAN

**Proves:** NFR-28 — the app declares a network security configuration that
permits cleartext only where the protocol needs it, and the features that need
cleartext actually work.

**Why a device is needed:** the platform default for an app that targets API 28
or later refuses cleartext traffic. Whether the app overrides that default — and
whether the override is narrow enough — is only visible on a real device, with a
real media server in the real network.

**Preconditions:** a Google TV (or a Fire TV) with PhairPlay installed and
running; a PC in the same LAN with `python3 -m http.server 8080` serving a
directory that contains one MP4.

**Steps:**

```bash
# 1. the configuration exists and names no public domain
adb shell run-as com.phairplay.googletv cat res/xml/network_security_config.xml
grep -c "cleartextTrafficPermitted" app/src/main/res/xml/network_security_config.xml

# 2. the media file is reachable over plain HTTP from the television
#    (the file name must be the one that is served)
adb shell am start -a android.intent.action.VIEW -d "http://<PC-IP>:8080/sample.mp4"

# 3. the GENA notification reaches the control point
#    subscribe with a control point (see DT-11), then press Play on the
#    television and watch the NOTIFY arrive in the log of the control point
```

**Pass condition:** the file `app/src/main/res/xml/network_security_config.xml`
exists, it names no public domain, the picture of the MP4 appears on the
television within 5 s, and the `NOTIFY` of the GENA subscription arrives at the
control point. A `Cleartext HTTP traffic … not permitted` message in the log
means the configuration is missing or too narrow — the criterion is **not met**.

**Fails today.** The file does not exist in the repository (verified with
`find app/src -name "network_security_config*"` → 0 matches), so both steps 2
and 3 fail. Backlog B-13.

---

## DT-18 — The release build writes to the log

**Proves:** NFR-31 — a release build writes warnings and errors to the log (after
the reduction of NFR-29); a release build that writes nothing makes a field
failure undiagnosable.

**Why a device is needed:** the release build has no `DEBUG` flag and no
`Timber.DebugTree`. Whether a tree is planted at all is a property of the
release binary, and the message only appears on a real device.

**Preconditions:** a **release** APK (not a debug APK) installed on a Google TV;
the `adb` connection open.

**Steps:**

```bash
# 1. clear the log and start the receiver
adb logcat -c
adb shell am start -n com.phairplay.googletv/com.phairplay.MainActivity
sleep 3

# 2. provoke a warning: switch a receiver off and on again in the app
#    (or: disconnect the network for two seconds)

# 3. read the log
adb logcat -d -s PhairPlay:* AndroidRuntime:E
```

**Pass condition:** the log contains at least one **warning** of the receiver
itself, and it contains **no** debug message. The address of a peer in the log is
reduced (`192.168.x.y`, not the full address) — that proves that the reduction of
NFR-29 is active in the release build too.

**Fails today.** `PhairPlayApp.kt:40` plants a tree only under
`BuildConfig.DEBUG`, so a release build writes nothing at all. Backlog B-15.

---

## DT-19 — The installation from the store and the privacy policy inside the app

**Proves:** FR-72, FR-73 and NFR-21 — the privacy policy is reachable inside the
app, it names every declared permission, and the published build targets the API
level that the Play policy demands.

**Why a device is needed:** the store installation is signed by Google, not by
the local release key. The in-app policy entry and the Play App Signing
fingerprint can only be checked on a device that received the build from the
store.

**Preconditions:** the `.aab` of the release uploaded to the **internal testing**
track of the Play Console; a television that is enrolled in the internal test
track.

**Steps:**

```bash
# 1. the target API level of the build that is uploaded
grep -n "targetSdk" app/build.gradle.kts

# 2. install the store build on the television (the Play console offers it in
#    the internal track; the package is com.phairplay.googletv)
#    then open Settings -> Privacy policy on the television

# 3. compare the fingerprint of the store build with the one of a sideloaded build
keytool -printcert -jarfile app-googletv-release.apk | grep SHA1
```

**Pass condition:** the target API level is at least the minimum that the Play
console shows on the day of the upload; the privacy policy opens **inside the
app** and names every permission of the manifest; the fingerprint of the store
build is **not** the fingerprint of the local release key (Play App Signing).

**Not executed yet.** The internal track has not been used on a real television.
Backlog B-21.

---

## DT-20 — The receiver appears in the picker of the sender (Android 14)

**Proves:** FR-75 and FR-76 — the `_airplay._tcp` service is advertised under a
name that does not collide with the services of the platform, and the advertised
device id is unique and not the hardware address of the television.

**Why a device is needed:** the collision only exists on the platform versions
that check the instance name across all service types (Android 14 and newer).
The behaviour of the mDNS daemon cannot be reproduced on the development machine.

**Preconditions:** an Android 14 television (or dongle) with the release build
installed; a phone with the sender (iOS or macOS) in the same network.

**Steps:**

```bash
# 1. start the app on the television and read the registration out of the log
adb logcat -d | grep -i "MdnsAdvertiser\|mDNS" | tail -20

# 2. the advertisement must carry the suffix, and there must be no
#    NameConflictException in the log
adb logcat -d | grep -c "NameConflictException"

# 3. the device id must not be the placeholder of every television
adb logcat -d | grep -i "deviceid"
```

**Pass condition:** the log shows the `_airplay._tcp` registration **without**
a `NameConflictException`; the instance name ends in `(AirPlay)`; the device id
is not `aa:bb:cc:dd:ee:ff`; and the receiver **appears in the picker of the
sender** within about five seconds.

**Not executed yet.** The procedure was written after issue #23; the reporter of
that issue offered to run it on his device.

---

## DT-21 — Back keeps the receiver alive

**Proves:** FR-25 — the receiver runs as a foreground service, so it keeps operating
while the app is in the background. The Back button on a television is the ordinary
way out of an app; it must not take the receiver down.

**Why a device is needed:** the behaviour depends on the task lifecycle of the
platform. Back used to finish the activity, the task was removed, and only then did
`PhairPlayService.onTaskRemoved` stop every receiver. That chain cannot be reproduced
on the development machine.

**Preconditions:** a Google TV (or a Fire TV) with the release build installed; a
sender (macOS or iOS) in the same network; `adb` connected to the television.

**Steps:**

```bash
# 1. start the app on the television
adb shell am start -n com.phairplay.googletv/com.phairplay.MainActivity

# 2. press Back — the way out of the app on a television
adb shell input keyevent KEYCODE_BACK

# 3. the app must be in the background but alive: the launcher is visible,
#    the process is still there and the task was NOT removed
adb shell pidof com.phairplay.googletv
adb logcat -d | grep -c "App task removed"

# 4. the receivers must still be registered and the port still open
adb logcat -d | grep -i "mDNS" | tail -10
```

**Pass condition:** the process is still alive, the log shows **no** `App task
removed`, the `_airplay._tcp` and `_raop._tcp` registrations are still in the log, and
the television **appears in the picker of the sender** within about five seconds.

**The other half — the receiver must still be stoppable.** A receiver that cannot be
switched off would be a privacy problem, so the app has to keep the ways to stop it:
the Start/Stop/Restart buttons on the home screen, the Stop action of the
notification and the gesture that removes the app from the task list. On a television
without a Recents screen the gesture is missing, and then the buttons and the
notification are the way out.

```bash
# the stop button of the home screen (or the notification action) must work
adb shell am force-stop com.phairplay.googletv
adb logcat -d | grep -i "mDNS" | tail -5
```

**Pass condition:** after the receiver was switched off, the registrations are gone
from the log and the television no longer appears in the picker of the sender.

**Not executed yet.** The procedure was written after pull request #29. The author of
that pull request verified the first half on a Xiaomi TV Box S 2nd gen (LineageOS
24.0 / Android 17); the second half was not verified, because that launcher has no
Recents screen.

## DT-22 — The picture follows the rotation of the sender

**Proves:** FR-78 — the receiver adopts the picture size that the sender announces in the
middle of a session. The receiver advertises the AirPlay feature bit "Screen Rotate", so
a sender may turn the picture at any time.

**Why a device is needed:** the sender decides what it sends. Whether the new picture size
arrives as a new configuration record or in band, in front of the next keyframe, can only
be observed in the stream of a real sender — and only the hardware decoder of a television
shows whether the rebuilt decoder really decodes the new size.

**Preconditions:** a Google TV (or a Fire TV) with the release build installed; an iPhone
in the same network; the debug overlay switched on in the settings; `adb` connected to
the television.

**Steps:**

```bash
# 1. start the app on the television and switch the debug overlay on
adb shell am start -n com.phairplay.googletv/com.phairplay.MainActivity

# 2. mirror the screen of the phone and turn the phone
#    (the sender rotates the picture — watch the overlay)

# 3. the log must name the old and the new picture size
adb logcat -d | grep -E "changed the picture size|configuration record|in-band SPS"

# 4. if the sender restarts the data connection, the log says so
adb logcat -d | grep -E "the sender reconnected|no new data connection"

# 4. the overlay must show the new size and the number of the size changes
```

**Pass condition:** the picture on the television turns with the phone, it is neither
stretched nor cropped, the log shows one line `the sender changed the picture size`, and
the overlay shows `sizeChange 1` (or more) and the new size after `OUT`. If the sender
restarts the data connection, the log shows `the sender reconnected` and the overlay
shows `reconnect 1` — the picture must survive that as well.

**Not executed yet.** The procedure was written together with the fix of issue #30. The
reporter of that issue was asked for a screenshot of the overlay and the log of a rotated
session; the measurement is still open.

## DT-23 — The colours of the picture are the colours of the sender

**Proves:** FR-79 — the receiver shows the decoded picture on a SurfaceView of the display and
not through the SurfaceTexture of a TextureView.

**Why a device is needed:** the wrong colours appear in the conversion of the vendor on Fire OS —
red becomes blue and blue becomes orange, while green stays correct. Only a television shows
whether the picture reaches the panel unchanged; no automated test can see it.

**Preconditions:** a Fire TV 4K (Fire OS 7) with the release build installed; an iPhone in the
same network; `adb` connected to the television.

**Steps:**

```bash
# 1. start the app on the television
adb shell am start -n com.phairplay.firetv/com.phairplay.MainActivity

# 2. mirror the screen of the phone and look at the colours of the picture
#    (a red screen must stay red, a blue screen must stay blue)

# 3. the log must show the surface that carries the picture
adb logcat -d | grep -E "StreamingScreen: surface"
```

**Pass condition:** red stays red, blue stays blue and green stays green on the television — the
colours of the phone and of the television are identical. The picture is neither stretched nor
cropped.

**Not executed yet.** The procedure was written together with the fix of issue #36. The
reporter of that issue verified the fix on his own Fire TV 4K; the measurement of this build is
still open.

---

---

## Summary

| Procedure | Proves | Requirements | State on 2026-12-31 |
|---|---|---|---|
| DT-01 … DT-16 | the classical device plan | see the plan | not executed — no device |
| DT-17 | the cleartext configuration of the LAN | NFR-28 | **fails** — the configuration does not exist |
| DT-18 | the log of a release build | NFR-31 | **fails** — a release build writes nothing |
| DT-19 | the store installation and the in-app policy | FR-72, FR-73, NFR-21 | not executed — no internal track yet |
| DT-20 | the advertisement of the receiver on Android 14 | FR-75, FR-76 | not executed — the reporter of issue #23 offered to run it |
| DT-21 | Back keeps the receiver alive | FR-25 | not executed — the author of pull request #29 verified the first half on his own box |
| DT-22 | The picture follows the rotation of the sender | FR-78 | not executed — the reporter of issue #30 was asked for the overlay and the log |
| DT-23 | The colours of the picture are the colours of the sender | FR-79 | not executed — the reporter of issue #36 verified the fix on his own Fire TV 4K |
