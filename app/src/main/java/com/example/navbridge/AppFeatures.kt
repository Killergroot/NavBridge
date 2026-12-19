package com.example.navbridge

import android.content.Context

// The source set supplies the implementation. Offline has no ride or remote provider implementation.
internal interface AppFeatures {
    val supportsRide: Boolean get() = false
    val rideActive: Boolean get() = false
    fun init(context: Context)
    fun showSettings(activity: MainActivity)
    fun withTail(context: Context, infoOnly: Boolean, send: (String?) -> Boolean): Boolean
    fun navigationUpdate() = Unit
    fun rideAction(activity: MainActivity, afterPermission: Boolean = false) = Unit
    fun clearDiagnostics() = Unit
    fun diagnostics(): String = ""
    fun privacySummary(): String = "Offline build. No internet or location permissions, provider requests or saved traffic key."
    fun disableOnline(): Boolean = true
}

internal val features: AppFeatures = InfoRuntime
