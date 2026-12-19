package com.example.navbridge

import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal class PrivacySettings(context: Context) {
    private val prefs = context.getSharedPreferences("privacy", Context.MODE_PRIVATE)
    var hideCues: Boolean
        get() = prefs.getBoolean("hide_details", false)
        set(value) { prefs.edit().putBoolean("hide_details", value).apply() }
    var appLock: Boolean
        get() = prefs.getBoolean("lock", false)
        set(value) { prefs.edit().putBoolean("lock", value).apply() }
}

internal fun MainActivity.showPrivacy() {
    val settings = PrivacySettings(this)
    val panel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val inset = (20 * resources.displayMetrics.density).toInt()
        setPadding(inset, inset / 2, inset, inset / 2)
    }
    fun textLine(value: String) = TextView(this).apply {
        text = value
        panel.addView(this)
    }
    fun title(value: String) = textLine(value).apply { textSize = 18f }
    title("Permissions")
    textLine("Notification access delivers events from Android. NavBridge reads only Google Maps content. Notification and vibration permissions let it post turn cues. Your band companion can read those cues.")
    title("On this phone")
    textLine("Only settings are saved. Up to 50 redacted events stay in memory. Raw text is temporary. Navigation text never goes to a provider. You choose whether to share a redacted preview.")
    title("Connections")
    val summary = textLine(features.privacySummary())
    if (features.supportsRide) {
        panel.addView(Button(this).apply {
            text = "Turn off online features and delete key"
            setOnClickListener {
                val deleted = features.disableOnline()
                summary.text = features.privacySummary()
                toast(if (deleted) "Online features off. Key deleted." else "Online features off. Keystore removal failed. Try again.")
            }
        })
    }
    title("Privacy controls")
    panel.addView(CheckBox(this).apply {
        text = "Hide cue details on lock screen"
        isChecked = settings.hideCues
        setOnCheckedChangeListener { _, checked -> settings.hideCues = checked }
    })
    textLine("Applies to new cues. Test that your band still receives the full cue. Android lock-screen settings also affect visibility.")
    panel.addView(CheckBox(this).apply {
        text = "App lock"
        isChecked = settings.appLock
        setOnCheckedChangeListener { _, checked ->
            if (checked && !context.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                isChecked = false
                toast("Set a device PIN, pattern or password first.")
            } else settings.appLock = checked
        }
    })
    textLine("Require your device credential when you return to diagnostics or settings. Background cue delivery continues.")
    protect(AlertDialog.Builder(this).setTitle("Privacy")
        .setView(ScrollView(this).apply { addView(panel) }).setPositiveButton("Done", null).show())
}
