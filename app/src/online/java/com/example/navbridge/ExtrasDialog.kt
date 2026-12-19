package com.example.navbridge

import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.Toast
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal fun MainActivity.showExtrasSettings() {
    val old = InfoRuntime.settings
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, pad / 2)
    }
    fun check(label: String, value: Boolean) = CheckBox(this).apply {
        text = label
        isChecked = value
        form.addView(this)
    }
    val online = check("Online extras and Ride location", old.online)
    val providers = InfoId.entries.associateWith { check(it.label, it in old.enabled) }
    form.addView(TextView(this).apply { text = "Nearby place categories" })
    val places = Place.entries.associateWith { check(it.label, it in old.places) }
    val key = EditText(this).apply {
        id = View.generateViewId()
        hint = if (old.sealedKey.isEmpty()) "TomTom API key" else "Key stored · enter to replace"
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        filters = arrayOf(InputFilter.LengthFilter(512))
        form.addView(this)
    }
    form.addView(Button(this).apply {
        text = "Delete key"
        setOnClickListener {
            key.text.clear()
            key.hint = "TomTom API key"
            providers.getValue(InfoId.ROAD).isChecked = false
            val removed = InfoRuntime.deleteKey()
            Toast.makeText(context, if (removed) "Key deleted" else "Setting cleared. Keystore deletion failed.", Toast.LENGTH_LONG).show()
        }
    })
    val emoji = check("Emoji prefixes", old.emoji)
    val pings = check("Standalone info pings when stopped", old.pings)
    val dialog = AlertDialog.Builder(this).setTitle("Info tail settings")
        .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Cancel", null)
        .setPositiveButton("Save") { _, _ ->
            val value = key.text.toString().trim()
            val sealed = if (value.isEmpty()) InfoRuntime.settings.sealedKey else try {
                RoadSecret.seal(value)
            } catch (_: Exception) {
                Toast.makeText(this, "Keystore unavailable. Changes were not saved.", Toast.LENGTH_LONG).show()
                return@setPositiveButton
            }
            InfoRuntime.configure(InfoSettings(online.isChecked, providers.filterValues { it.isChecked }.keys,
                places.filterValues { it.isChecked }.keys, sealed, emoji.isChecked, pings.isChecked))
        }.create()
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.show()
    protect(dialog) { key.text.clear() }
}
