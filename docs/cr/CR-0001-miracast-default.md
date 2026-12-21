# CR-0001 — Permission-aware Miracast default

Owner request approved on 2026-12-20. Product and Project review covers
FR-31, FR-32 and NFR-30. No milestone, codec or sender scope changes.

## Problem and decision

An unconditional start shows Error on a clean installation before the
user has had a chance to grant access. Use the [FR-32 default](../spec/REQUIREMENTS.md)
only when no stored switch exists. Preserve explicit choices on upgrade.
Resetting preferences restores the same default as first launch.

## Impact and verification

No additional permission, stored key, network input or privacy exposure.
A later revocation can still interrupt an explicitly enabled receiver.

| How to verify | Pass condition |
|---|---|
| Run [DT-06a](../guides/DEVICE_TEST_PLAN.md) on a fresh installation | Home shows Disabled until activation and no startup Nearby devices dialog appears |
| Run `./gradlew :test-runner:test` | AppSettingsTest and MiracastPermissionTest cover missing and granted access, legacy devices and saved choices |
