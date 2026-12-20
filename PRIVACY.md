# Privacy policy of PhairPlay

**Last updated:** 2026-12-20
**Applies to:** every version of PhairPlay for Google TV and Fire TV, from 1.0.0-alpha.1 on

PhairPlay shows the screen of your phone or laptop on your television. It is a
receiver, not a service: there is no account, no cloud, and no company behind it
that could collect anything. This policy is short because the application does
not do what most applications do.

---

## 0. Where you can read this

* **In the app:** Settings → About → **Privacy policy**. The entry opens this
  document; on a television without a browser the address is shown instead, so
  you can read it on your phone.
* **On the web:** <https://github.com/mazer666/PhairPlay/blob/main/PRIVACY.md>
* **In the store listing:** the same address is given in the Google Play entry
  of the app.

## 1. The short version

* PhairPlay **does not collect** personal data.
* PhairPlay **does not send** anything to a server, because it has no server and
  makes no connection to the internet. The only network it ever talks to is your
  local Wi-Fi.
* PhairPlay **does not** ask for an account and it **does not** contain
  advertising, analytics or telemetry. There is no crash reporter, no usage
  counter and no "send diagnostics" button.
* The data PhairPlay stores stays **on the television**: a few settings, a random
  device identifier, and the key that identifies the TV to your phone.
* While a mirroring session runs, the picture, the sound and the title of the
  track that is playing travel over your local network — that is the feature.
  They are not written to the disk and not forwarded anywhere else.

## 2. What leaves the television, and where it goes

Everything below stays inside your local network. The entries are the places
where data is *put on the wire*; the "who sees it" column is the honest answer
for a home network.

| What | Transport | Who can see it |
|---|---|---|
| The name of the TV (your device name, or the name you set in Settings) | mDNS service name and TXT record, DLNA `friendlyName` | Every device in the same Wi-Fi that listens for AirPlay/UPnP |
| A device id of the app — a random address that the app generates for itself, **not** the hardware address of the TV | mDNS TXT record (`deviceid`), `GET /info`, `GET /server-info` | The same — the AirPlay protocol requires an identity |
| A random identifier of the TV (`pi`, and the DLNA `UDN`) | mDNS TXT record, DLNA device description | The same |
| The public key of the TV | `GET /info` (`pk`) | The same |
| The mirrored picture and sound | AirPlay (TCP 7000, UDP 6001/6002) and Miracast (TCP 7236, infrastructure setup on TCP 7250, an RTSP connection back to the requesting local peer and a temporary UDP media port) | The sender that started the session |
| The title, artist and album of the playing track, and its cover image | AirPlay `SET_PARAMETER` | The sender that started the session |
| The picture you share with "AirPlay photo" | AirPlay `PUT /photo` | The sender that started the session |
| The volume you set on the TV remote | AirPlay `SET_PARAMETER`, and the reverse DACP channel back to the sender | The sender that started the session |
| The TV's IP address in the LAN | SSDP `LOCATION`, the DLNA description URL, the reverse DACP/NTP connections | Every device in the same Wi-Fi |

**Not on the list, and not happening:** no analytics, no telemetry, no
advertising identifier, no crash report, no "device fingerprint" uploaded
anywhere, no push notification, no cloud backup, no account, no e-mail, no
update check against a server.

**The one thing to know:** while the receiver is switched on, the TV announces
itself on the local network. A guest in your Wi-Fi can therefore see the name
of your television and the identifiers of the app — a random device id and a
random persistent id. **The hardware address of the television is not among
them**: the app generates its own identity instead of reading the MAC address
of the network card. What is announced is what the AirPlay protocol requires —
a sender has to be able to find the receiver — and it cannot be switched off
while the receiver is running. If that bothers you, switch the
AirPlay receiver off in Settings; the TV then disappears from the network
completely.

## 3. What is stored on the television, and where

All of it lives in the private storage of the application
(`/data/data/com.phairplay.<flavour>/`). No other application can read it, and
because `android:allowBackup="false"` is set, **none of it is included in the
Android cloud backup**.

**And none of it leaves the device in any other way either.** `android:allowBackup
="false"` alone is not enough for that: on Android 12 and newer the *device-to-device
transfer* — the migration of the app's data onto a newly set-up device — follows the
data extraction rules, and the platform documentation says that on devices of some
manufacturers it happens even when the backup is switched off. PhairPlay therefore
names two rule files in the manifest (`res/xml/data_extraction_rules.xml` for Android
12 and newer, `res/xml/backup_rules.xml` for Android 11 and older), and both exclude
every domain. The identity of the television and the keys of the paired controllers
therefore stay on the television that holds them.

| What | Where | Why |
|---|---|---|
| Your settings: display name, the switches for AirPlay / Miracast / Cast / DLNA, PIN authentication, "start on boot", debug overlay, high resolution, mirror audio | `datastore/phairplay_settings.preferences_pb` | The settings belong to you and must survive a restart. |
| A random identifier for the TV (`phairplay_device_uuid`) and the 32-byte seed of the TV's Ed25519 key pair (`pairing_ed25519_seed`) | `shared_prefs/phairplay_prefs.xml` | macOS and iOS recognise the receiver by these two values. Without them the TV would appear as a new device after every restart. |
| The public keys of the controllers that completed the PIN pairing, and the number of failed pairing attempts | `shared_prefs/phairplay_pairings.xml` | So a paired Mac does not have to enter the PIN again, and so that a wrong PIN cannot be guessed endlessly. |
| The mirrored picture, the shared photo, the album cover | **nowhere** — only in memory, while it is on screen | A stream is not a file. Nothing is written to the disk. |
| The system log | **nowhere** — a release build writes no log at all (see §5) | — |

Nothing else is stored. There is no cache directory, no download directory, no
"recent files" list, and no crash dump on the disk.

### How to remove it

* **Everything at once:** Android → *Settings* → *Apps* → *PhairPlay* →
  *Storage* → *Clear storage*. The TV forgets its identity and appears in the
  AirPlay menu as a new device; every paired Mac has to pair again.
* **Only the pairing:** clear the storage as above — the paired controllers are
  part of it.
* **Everything, including the app:** uninstall PhairPlay. Android removes the
  private storage with it.

## 4. The permissions PhairPlay asks for, and what it does with them

| Permission | Why it is needed | Is it privacy relevant? |
|---|---|---|
| `INTERNET` | AirPlay, Miracast and DLNA are socket protocols. Android requires this permission for every TCP or UDP socket. It does **not** mean that the app talks to the internet — the code contains no internet endpoint. | No. The app never opens a connection outside your LAN. |
| `CHANGE_WIFI_MULTICAST_STATE` | The multicast lock that keeps mDNS (and therefore the AirPlay entry in the sender's menu) alive. | No. |
| `ACCESS_WIFI_STATE` | Required by Wi-Fi Direct (Miracast) and by the Google Cast SDK. It is **not** used to read the IP address or the hardware address of the network card — the app reads the IP address with `java.net.NetworkInterface`, which needs no permission, and it does not read the hardware address at all. | No. |
| `ACCESS_NETWORK_STATE` | Detects that the TV came back from standby or changed Wi-Fi, so the advertisement can be repeated. | No. |
| `CHANGE_WIFI_STATE` | Required by the Wi-Fi Direct framework (Miracast). | No. |
| `NEARBY_WIFI_DEVICES` | Android 13+ replaced the location permission for Wi-Fi Direct with this one. The app declares it with `neverForLocation`: it never derives a location from a Wi-Fi result. | No — the flag promises exactly that. |
| `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` | Android asks for a location permission for Wi-Fi Direct up to Android 12. Both are capped at API 32, so a current TV does not receive them at all. | **Yes, in principle** — a location permission is the most privacy-sensitive permission on Android. That is why it is limited to the versions that need it, and why only explicit Miracast activation can trigger the request (see §6). |
| `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_CONNECTED_DEVICE` | The receiver must keep running while the app is in the background. | No. |
| `RECEIVE_BOOT_COMPLETED` | The optional "start on boot" switch. | No. |
| `SYSTEM_ALERT_WINDOW` | A *special app access*, not a runtime permission, and not granted at install time. It is used for one thing only: to bring the streaming screen to the front when a mirroring session starts while the app is in the background. The app never draws an overlay. Without the grant, the app simply does not come forward on its own. | Low. It would allow drawing over other apps in principle; the app does not do that. |
| `POST_NOTIFICATIONS` | The foreground service notification. Requested at runtime, and it can be declined. | No. |

PhairPlay asks for **no** camera, **no** microphone, **no** storage, **no**
contacts, **no** phone, and **no** Bluetooth. It
cannot record anything, cannot read your files, and does not read your location.

## 5. The logs

* A **release build writes nothing to the system log.** No logging backend is
  installed, so there is no log file to collect, and no log that could be read
  by anyone.
* A **debug build** writes to the Android system log, as every development
  build does. Before a message is written, it passes through a central
  reduction (`com.phairplay.util.LogRedactor`): the host part of an IP address,
  the device-specific half of a MAC address, complete UUIDs, and the
  credentials and query string of a URL are replaced by placeholders. The
  reduction is on by default in every build, so a log excerpt that you paste
  into a public issue tracker does not carry the addresses of your network.
* The reduction cannot recognise free text. A device name, the name of the
  sender, and the title of a playing track are logged as they are — that is a
  known and accepted limitation, listed in
  `docs/security/FINDINGS.md`.
* The **diagnostics report** that you can copy out of the app is reduced a second
  time, and more strictly. The report on the screen names the television and its
  address, because that is what you need in order to find the device. The **copied**
  text does not: it carries no IP address, no MAC address, no UUID, neither the name
  of the television nor the name of the sender. What stays is what makes a bug report
  useful — the version, the platform, the state of every protocol, the ports, the
  result of the self test and the resource measurement.

## 6. Wi-Fi Direct permissions

Miracast advertises a temporary random display identifier over local DNS-SD. It changes when the receiver restarts. Only use this unauthenticated receiver on a trusted network.

On Android 13 and later, switching Miracast on in Settings shows an explanation
before asking for Nearby devices access (`NEARBY_WIFI_DEVICES`) if needed.
This lets nearby senders discover the receiver. PhairPlay does not derive
your location. Cancelling or denying the request leaves the switch off.
Earlier builds, including alpha.9, did not show this prompt.

On Android 12 and earlier, turning on Miracast shows an explanation and
requests precise location (`ACCESS_FINE_LOCATION`) if missing. Android 12
requires the approximate option (`ACCESS_COARSE_LOCATION`) in the same
dialog. Approximate access alone leaves Miracast off. Choose precise access
while using the app. Wi-Fi Direct needs this grant for discovery. PhairPlay
does not read, store or share your location or request background location.
Other protocols do not require this permission.

## 7. The children

PhairPlay is a tool for a television. It collects nothing, shows no advertising
and asks for no account, so there is nothing it would collect from a child
either.

## 8. The source code

The source of PhairPlay is open, and the source is the proof: every statement
in this document can be checked against the code. The manifest that the
permissions come from is
`app/src/main/AndroidManifest.xml`, the log reduction is
`app/src/main/kotlin/com/phairplay/util/LogRedactor.kt`, and the security
review of the current release is
`docs/security/FINDINGS.md`.

## 9. The changes of this policy

Every change of this policy is a change of the repository, with the date in the
header of this file and in `CHANGELOG.md`.

## 10. The contact

Questions about this policy or about the privacy of a mirroring session belong
into the issue tracker of the project:
<https://github.com/mazer666/PhairPlay/issues> — every question and every report
about the privacy of PhairPlay belongs there, and the report is public.
