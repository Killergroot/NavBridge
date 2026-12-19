package com.example.navbridge

import android.Manifest
import android.app.AlertDialog
import android.content.Intent

internal fun MainActivity.toggleRide() {
    if (RideState.current != null) {
        RideState.stop?.invoke()
        return
    }
    if (!InfoRuntime.settings.online) {
        toast("Enable Online extras in Info tail settings to start Ride mode.")
        showExtrasSettings()
        return
    }
    protect(AlertDialog.Builder(this).setTitle("Use location for this ride?")
        .setMessage("Ride mode reads location about every 5 seconds for pace, distance and nearby information. Enabled online providers receive a location or search area. Precise location enables GPS bearing. You can stop from the ongoing notification.")
        .setNegativeButton("Cancel", null).setPositiveButton("Continue") { _, _ ->
            val permissions = mutableListOf<String>()
            if (!RideService.hasLocation(this)) permissions.addAll(listOf(
                Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            if (!canPost()) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            if (permissions.isEmpty()) startRide() else requestPermissions(permissions.toTypedArray(), MainActivity.REQUEST_RIDE)
        }.show())
}

internal fun MainActivity.startRide() {
    if (!InfoRuntime.settings.online) return
    if (!RideService.hasLocation(this) || !canPost() || !getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
        toast("Allow location and notifications to start Ride mode.")
        return
    }
    val lm = getSystemService(android.location.LocationManager::class.java)
    if (!lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) &&
        !lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)) {
        toast("Turn on device location to start Ride mode.")
        return
    }
    startForegroundService(Intent(this, RideService::class.java))
}

