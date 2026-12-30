package com.phairplay.settings

/**
 * Gates explicit Miracast activation using the permission required by each platform.
 * Use MiracastPermission.needsRequest(sdk, enabling, isGranted) before saving the switch.
 */
internal object MiracastPermission {
    private const val NEARBY_WIFI = "android.permission.NEARBY_WIFI_DEVICES"
    private const val FINE = "android.permission.ACCESS_FINE_LOCATION"
    private const val COARSE = "android.permission.ACCESS_COARSE_LOCATION"

    fun required(sdk: Int) = if (sdk >= 33) NEARBY_WIFI else FINE

    // Android 12 requires the approximate option alongside precise location.
    fun request(sdk: Int) = if (sdk in 31..32) arrayOf(FINE, COARSE) else arrayOf(required(sdk))

    // A stored choice survives upgrades and takes precedence over the device default.
    fun initialEnabled(saved: Boolean?, sdk: Int, isGranted: (String) -> Boolean): Boolean =
        saved ?: isGranted(required(sdk))

    fun needsRequest(sdk: Int, enabling: Boolean, isGranted: (String) -> Boolean): Boolean =
        enabling && !isGranted(required(sdk))
}
