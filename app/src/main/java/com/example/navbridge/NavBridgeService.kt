package com.example.navbridge

import android.app.Notification
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

internal inline fun mapsOnly(packageName: String, read: () -> Unit) {
    if (packageName != "com.google.android.apps.maps") return
    read()
}

class NavBridgeService : NotificationListenerService() {
    private val interval = CueInterval()
    private val sessions = mutableMapOf<String, CueEngine>()
    private val handler = Handler(Looper.getMainLooper())
    private val startup = mutableMapOf<String, Runnable>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        features.init(this)
        DebugState.onTripEnd = ::clearSessions
        DebugState.connected = true
        DebugState.onChange?.invoke()
    }

    private fun forget(key: String) {
        startup.remove(key)?.let(handler::removeCallbacks)
        sessions.remove(key)
    }

    private fun clearSessions() {
        handler.removeCallbacksAndMessages(null)
        startup.clear()
        sessions.clear()
    }

    override fun onDestroy() {
        clearSessions()
        DebugState.onTripEnd = null
        super.onDestroy()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        clearSessions()
        DebugState.onTripEnd = null
        DebugState.connected = false
        DebugState.onChange?.invoke()
        requestRebind(ComponentName(this, NavBridgeService::class.java))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) =
        mapsOnly(sbn.packageName) { forget(sbn.key) }

    override fun onNotificationPosted(sbn: StatusBarNotification) = mapsOnly(sbn.packageName) {
        val capture = MapsNotificationReader.read(this, sbn)
        DebugState.diagnostics.record(capture)
        DebugState.onChange?.invoke()
        val key = sbn.key
        if (!capture.ongoing) {
            forget(key)
            return
        }
        // Preserve the parser's identity comparison without retaining its raw street in CueEngine.
        val step = capture.instruction?.let { it.copy(key = sessionFingerprint(it.key)) }
        if (capture.category == Notification.CATEGORY_NAVIGATION || step != null) features.navigationUpdate()
        val cues = sessions.getOrPut(key) { CueEngine(interval) }
        startup.remove(key)?.let(handler::removeCallbacks)
        val result = cues.deliver(this, step, CueSettings.read(this))
        // Retry the latest Maps step after the existing startup window without querying Android.
        if (result == CueNotifier.Result.STARTING) {
            val retry = Runnable {
                startup.remove(key)
                cues.deliver(this, step, CueSettings.read(this))
            }
            startup[key] = retry
            handler.postDelayed(retry, CueNotifier.startupDelayMs())
        }
    }
}
