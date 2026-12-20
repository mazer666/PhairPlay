package com.phairplay.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Protects the consent boundary for Wi-Fi Direct across Android versions.
 * Run with ./gradlew :test-runner:test --tests '*MiracastPermissionTest'.
 */
class MiracastPermissionTest {
    @Test fun missingPreferenceUsesThePlatformGrant() {
        for (sdk in listOf(25, 32, 33, 37)) {
            val required = if (sdk >= 33) "android.permission.NEARBY_WIFI_DEVICES"
                else "android.permission.ACCESS_FINE_LOCATION"
            assertFalse(MiracastPermission.initialEnabled(null, sdk) { false })
            assertTrue(MiracastPermission.initialEnabled(null, sdk) { it == required })
            assertFalse(MiracastPermission.initialEnabled(null, sdk) { it != required })
        }
    }

    @Test fun savedChoiceOverridesDeviceDefault() {
        for (saved in listOf(true, false)) {
            assertEquals(saved, MiracastPermission.initialEnabled(saved, 33) { error("Unexpected lookup") })
        }
    }

    @Test fun onlyExplicitActivationWithoutAccessRequestsNearbyDevices() {
        for (sdk in listOf(33, 37)) {
            assertEquals(listOf("android.permission.NEARBY_WIFI_DEVICES"), MiracastPermission.request(sdk).toList())
            assertTrue(MiracastPermission.needsRequest(sdk, enabling = true) { permission ->
                assertEquals("android.permission.NEARBY_WIFI_DEVICES", permission)
                false
            })
            assertFalse(MiracastPermission.needsRequest(sdk, enabling = false) { error("Disabling must skip permission checks") })
            assertFalse(MiracastPermission.needsRequest(sdk, enabling = true) { true })
        }
    }

    @Test fun legacyActivationRequiresPreciseAccessAndPairsCoarseOnAndroid12() {
        for (sdk in 25..32) {
            val fine = "android.permission.ACCESS_FINE_LOCATION"
            val coarse = "android.permission.ACCESS_COARSE_LOCATION"
            assertEquals(if (sdk >= 31) listOf(fine, coarse) else listOf(fine), MiracastPermission.request(sdk).toList())
            assertTrue(MiracastPermission.needsRequest(sdk, true) { it == coarse })
            assertFalse(MiracastPermission.needsRequest(sdk, true) { it == fine })
            assertFalse(MiracastPermission.needsRequest(sdk, false) { error("Disabling must skip permission checks") })
        }
    }
}
