package com.example.navbridge

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.view.View
import android.view.WindowManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

class MainActivity : Activity() {
    private var unlocked = false
    private var confirming = false
    private var openDialog: AlertDialog? = null
    private lateinit var privacy: PrivacySettings
    private lateinit var column: LinearLayout
    private lateinit var rideButton: Button
    private lateinit var extrasStatus: TextView
    private lateinit var status: TextView
    private lateinit var raw: TextView
    private lateinit var showRaw: CheckBox
    private var preview: AlertDialog? = null
    private lateinit var replayButton: Button
    private lateinit var replayStatus: TextView
    private lateinit var cue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        privacy = PrivacySettings(this)
        features.init(this)
        val scroll = ScrollView(this)
        column = LinearLayout(this).apply {
            visibility = View.INVISIBLE
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        scroll.addView(column)
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        heading("NavBridge")
        status = label()
        action("Notification access") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        action("Cue notification settings") {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        action("Privacy") { showPrivacy() }
        action("Cue settings") { showCueSettings() }
        action("Info tail settings") { features.showSettings(this) }
        if (features.supportsRide) {
            rideButton = action("Start Ride mode") { features.rideAction(this) }
            label().text = "Weather data by Open-Meteo.com"
            label().text = "Air quality · CAMS / Open-Meteo · Places © OpenStreetMap contributors · Traffic © TomTom"
        }
        extrasStatus = label()
        action("Send test cue") { sendTest() }
        replayButton = action("Dry-run replay") { toggleReplay() }
        replayStatus = label()
        heading("Last cue sent")
        cue = label()
        heading("Last Maps notification")
        raw = label()
        showRaw = CheckBox(this).apply {
            text = "Show raw debug text"
            isSaveEnabled = false
            setOnCheckedChangeListener { _, checked ->
                DebugState.diagnostics.showRaw = checked
                refresh()
            }
            column.addView(this)
        }
        label().text = "Raw text applies to new events only and turns off when you leave the app."
        action("Clear diagnostics") { DebugState.clear() }
        action("Export and redact") { exportCapture() }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        if (!privacy.appLock || unlocked) showContent() else confirmCredential()
    }

    internal fun protect(dialog: AlertDialog, dismissed: () -> Unit = {}) {
        openDialog = dialog
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener {
            if (openDialog === dialog) openDialog = null
            dismissed()
        }
    }

    private fun showContent() {
        unlocked = true
        DebugState.onChange = ::refresh
        refresh()
        column.visibility = View.VISIBLE
    }

    @Suppress("DEPRECATION")
    private fun confirmCredential() {
        if (confirming) return
        val manager = getSystemService(KeyguardManager::class.java)
        val prompt = manager.createConfirmDeviceCredentialIntent("Unlock NavBridge", "Confirm to open diagnostics and settings.")
        if (prompt == null) {
            toast("Set a device PIN, pattern or password to unlock NavBridge.")
            finish()
            return
        }
        confirming = true
        startActivityForResult(prompt, REQUEST_UNLOCK)
    }

    @Deprecated("Device credential result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_UNLOCK && confirming) {
            confirming = false
            if (resultCode == RESULT_OK) unlocked = true else finish()
        }
    }

    override fun onPause() {
        unlocked = false
        column.visibility = View.INVISIBLE
        openDialog?.dismiss()
        DebugState.onChange = null
        DebugState.diagnostics.showRaw = false
        showRaw.isChecked = false
        raw.text = ""
        cue.text = ""
        preview?.dismiss()
        super.onPause()
    }

    private fun refresh() {
        if (!unlocked) return
        val access = packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
        val ignored = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val post = when {
            Build.VERSION.SDK_INT < 33 -> "Not required on this Android version"
            canPost() -> "Granted"
            else -> "Denied"
        }
        status.text = "Notification access: ${if (access) "Enabled" else "Disabled"}\n" +
            "Listener connected: ${if (DebugState.connected) "Yes" else "No"}\n" +
            "POST_NOTIFICATIONS: $post\nBattery optimization ignored: ${if (ignored) "Yes" else "No"}"
        if (features.supportsRide) rideButton.text = if (!features.rideActive) "Start Ride mode" else "Stop Ride mode"
        extrasStatus.text = features.diagnostics()
        replayButton.text = if (DryRun.running) "Stop replay" else "Dry-run replay"
        replayStatus.text = DryRun.status
        showRaw.isChecked = DebugState.diagnostics.showRaw
        if (DebugState.diagnostics.export == null) preview?.dismiss()
        raw.text = DebugState.diagnostics.lastMaps ?: "No Maps notification received in this process."
        cue.text = DebugState.diagnostics.lastCue ?: "No cue sent in this process."
    }

    internal fun canPost() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun toggleReplay() {
        when {
            DryRun.running -> DryRun.stop()
            canPost() -> DryRun.start(this)
            else -> requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_REPLAY)
        }
    }

    private fun sendTest() {
        if (!canPost()) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_TEST)
            return
        }
        val testCue = Cue.format(Instruction(Maneuver.LEFT, "Test cue", null), CueSettings.read(this).style)
        val delay = CueNotifier.startupDelayMs()
        if (delay > 0) toast("Test cue queued for startup (up to 10 seconds).")
        val context = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            val result = CueNotifier.post(context, testCue, "manual test")
            val message = when (result) {
                CueNotifier.Result.DUPLICATE -> "This cue was sent in the last 10 seconds."
                CueNotifier.Result.BLOCKED -> "Check cue notification settings."
                else -> null
            }
            if (message != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }, delay)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_RIDE) features.rideAction(this, afterPermission = true)
        if (requestCode == REQUEST_TEST && canPost()) sendTest()
        if (requestCode == REQUEST_REPLAY && canPost()) DryRun.start(this)
        if (!canPost()) toast("Enable notifications in Android app settings to receive cues.")
        refresh()
    }

    private fun exportCapture() {
        val safe = DebugState.diagnostics.export ?: return toast("No Maps capture to export yet.")
        preview = AlertDialog.Builder(this)
            .setTitle("Review redacted capture")
            .setMessage(safe)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Share") { _, _ ->
                val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, safe)
                startActivity(Intent.createChooser(share, "Share redacted capture"))
            }.setOnDismissListener { preview = null }.show()
    }

    private fun label() = TextView(this).also { column.addView(it) }
    private fun heading(title: String) = label().apply { text = title; textSize = 20f }
    private fun action(title: String, run: () -> Unit) = Button(this).apply {
        text = title
        setOnClickListener { run() }
        column.addView(this)
    }
    internal fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    internal companion object {
        const val REQUEST_UNLOCK = 4
        const val REQUEST_REPLAY = 1
        const val REQUEST_TEST = 2
        const val REQUEST_RIDE = 3
    }
}
