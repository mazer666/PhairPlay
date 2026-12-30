# CR-0004 — Ask for Wi-Fi Direct access on older devices

Owner request for B-11, FR-59 and NFR-30. This updates AC-M6.7 because
the former blanket restriction left Android 11 receivers in Error.

Use the [platform-specific consent flow](../../PRIVACY.md#6-wi-fi-direct-permissions).
Preserve the fresh-install default and saved settings. This introduces
a sensitive runtime request on older systems. It adds no manifest permission,
location lookup, persistent field, network input or dependency.

Run [DT-06a and DT-06b](../guides/DEVICE_TEST_PLAN.md#dt-06b--miracast-permission-through-android-12)
and the JVM permission tests. Only the appropriate grant may start the receiver.

## Device result

On YESOUL BX_A133_A21_YESOUL_O running Android 11, granting fine access
through ADB cleared Error. After the Fire TV debug update and revocation,
Home showed Disabled. Enabling showed the explanation and Android prompt.
Denial left Miracast disabled. On retry, allowing access while using the app
started advertising without a manual restart and TCP 7236 was listening.
Android 12 approximate-only handling was checked in JVM tests only.
This verifies receiver startup. Native sender playback remains untested.
