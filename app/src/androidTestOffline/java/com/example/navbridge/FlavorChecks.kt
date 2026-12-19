package com.example.navbridge

internal fun checkFlavor() {
    check(!features.supportsRide && !features.rideActive)
    check(features.diagnostics().isEmpty())
}
