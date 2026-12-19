package com.example.navbridge

import android.content.Context
import android.content.res.Resources
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView

internal object MapsNotificationReader {
    @Suppress("DEPRECATION")
    fun read(context: Context, sbn: StatusBarNotification): MapsCapture {
        val n = sbn.notification
        return MapsCapture.from(sbn).copy(layouts = listOf(
            readLayout(context, "contentView", n.contentView),
            readLayout(context, "bigContentView", n.bigContentView),
            readLayout(context, "headsUpContentView", n.headsUpContentView)
        ))
    }

    private fun readLayout(context: Context, source: String, remote: RemoteViews?): LayoutCapture {
        if (remote == null) return LayoutCapture(source, status = "absent")
        val texts = mutableListOf<ViewText>()
        return try {
            collect(remote.apply(context, FrameLayout(context)), texts)
            LayoutCapture(source, texts)
        } catch (error: RuntimeException) {
            val status = "unreadable (${error.javaClass.simpleName})"
            LayoutCapture(source, texts, status)
        }
    }

    private fun collect(view: View, texts: MutableList<ViewText>) {
        if (view is TextView && !view.text.isNullOrBlank()) {
            val id = if (view.id == View.NO_ID) null else try {
                view.resources.getResourceEntryName(view.id)
            } catch (_: Resources.NotFoundException) {
                null
            }
            texts.add(ViewText(view.text.toString(), id))
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), texts)
    }
}
