package com.example.navbridge

import android.app.AlertDialog
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView

internal fun MainActivity.showCueSettings() {
    val current = CueSettings.read(this)
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val inset = (20 * resources.displayMetrics.density).toInt()
        setPadding(inset, inset / 2, inset, inset / 2)
    }
    fun <T : View> field(label: String, input: T): T {
        input.id = View.generateViewId()
        form.addView(TextView(this).apply { text = label; labelFor = input.id })
        form.addView(input)
        return input
    }
    val thresholds = field("Distance thresholds in metres (comma-separated)", EditText(this).apply {
        setSingleLine()
        setText(current.thresholds.joinToString(","))
    })
    val gap = field("Minimum gap in seconds", EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(current.gapSeconds.toString())
    })
    val style = field("Cue style", Spinner(this).apply {
        adapter = ArrayAdapter(this@showCueSettings, android.R.layout.simple_spinner_dropdown_item,
            CueStyle.entries.map { it.label })
        setSelection(current.style.ordinal)
    })
    val cueOnNew = CheckBox(this).apply {
        text = "Cue on each new instruction"
        isChecked = current.cueOnNew
    }
    form.addView(cueOnNew)
    val dialog = AlertDialog.Builder(this)
        .setTitle("Cue settings")
        .setView(ScrollView(this).apply { addView(form) })
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Save", null)
        .show()
    protect(dialog)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val metres = CueSettings.parseThresholds(thresholds.text.toString())
        val seconds = gap.text.toString().trim().toIntOrNull()
        when {
            metres == null -> thresholds.error = "Enter positive whole metres separated by commas."
            seconds == null || seconds < 0 -> gap.error = "Enter zero or more whole seconds."
            else -> {
                CueSettings(metres, seconds, CueStyle.entries[style.selectedItemPosition], cueOnNew.isChecked)
                    .save(this)
                dialog.dismiss()
            }
        }
    }
}
