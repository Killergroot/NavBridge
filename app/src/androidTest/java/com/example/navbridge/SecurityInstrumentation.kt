package com.example.navbridge

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.os.Bundle
import android.os.Process
import android.service.notification.StatusBarNotification

// Platform instrumentation only. Synthetic inputs, no Maps access, provider traffic or stored user key.
class SecurityInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = runCatching {
            runOnMainSync {
                val other = object : StatusBarNotification("other.app", "other.app", 1, null,
                    Process.myUid(), Process.myPid(), 0, Notification(), Process.myUserHandle(), 0L) {
                    // Android reads content in the superclass constructor to compute its group key.
                    var armed = false
                    override fun getNotification(): Notification = if (armed) error("Content accessed") else super.getNotification()
                    override fun getPostTime(): Long = if (armed) error("Timestamp accessed") else super.getPostTime()
                    override fun getKey(): String = if (armed) error("Notification key accessed") else super.getKey()
                }
                other.armed = true
                val listener = NavBridgeService()
                listener.onNotificationPosted(other)
                listener.onNotificationRemoved(other)
            }
            checkFlavor()
        }
        val report = "NavBridge security checks " + (result.exceptionOrNull()?.let {
            "FAILED (" + it.javaClass.simpleName + ")"
        } ?: "PASSED")
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString(REPORT_KEY_STREAMRESULT, report) })
    }
}
