package com.example.navbridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Process
import android.os.SystemClock

internal object CueNotifier {
    private const val CHANNEL = "navigation_cues"

    private val recent = RecentCues()
    private var lastId: Int? = null

    // With memory-only history, the previous process could have posted just before it died.
    // After this one-time startup interval even a dismissed cue is safe to send again.
    fun startupDelayMs(): Long = (Process.getStartElapsedRealtime() + RecentCues.WINDOW_MS -
        SystemClock.elapsedRealtime()).coerceAtLeast(0)

    enum class Result { SENT, DUPLICATE, BLOCKED, STARTING }

    fun clearTrip(context: Context) {
        recent.clear()
        lastId = null
        val manager = context.getSystemService(NotificationManager::class.java)
        for (id in listOf(1, 2, 71)) manager.cancel(id)
    }

    fun postInfo(context: Context) = publish(context, Cue("Ride info", ""), "standalone info", true) == Result.SENT

    fun post(context: Context, cue: Cue, reason: String): Result = publish(context, cue, reason, false)

    private fun publish(context: Context, cue: Cue, reason: String, infoOnly: Boolean): Result {
        if (startupDelayMs() > 0) return Result.STARTING
        val now = SystemClock.elapsedRealtime()
        if (!infoOnly && recent.contains(cue, now)) return Result.DUPLICATE
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Navigation cues", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            }
        )
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE
        ) return Result.BLOCKED

        val sent = features.withTail(context, infoOnly) { tail ->
            val body = if (infoOnly) tail.orEmpty() else listOfNotNull(cue.body, tail).joinToString("\n")
            val builder = Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_cue)
                .setContentTitle(cue.title)
                .setContentText(body)
                .setCategory(if (infoOnly) Notification.CATEGORY_STATUS else Notification.CATEGORY_NAVIGATION)
                .setAutoCancel(true)
            if (PrivacySettings(context).hideCues) {
                val publicCue = Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_cue)
                    .setContentTitle("NavBridge cue")
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .build()
                builder.setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicCue)
            }
            if (!infoOnly && tail != null) builder.setStyle(Notification.BigTextStyle().bigText(body))
            // Only IDs 1 and 2 belong to turns. The ride service and info pings have their own IDs.
            val previous = if (infoOnly) null else lastId ?: 2
            val id = if (infoOnly) 71 else if (previous == 1) 2 else 1
            try {
                manager.notify(id, builder.build())
            } catch (_: SecurityException) {
                return@withTail false
            }
            if (!infoOnly) {
                lastId = id
                previous?.let(manager::cancel)
                recent.record(cue, SystemClock.elapsedRealtime())
            }
            DebugState.diagnostics.recordCue(cue, reason)
            DebugState.onChange?.invoke()
            true
        }
        if (!sent) return Result.BLOCKED
        return Result.SENT
    }
}
