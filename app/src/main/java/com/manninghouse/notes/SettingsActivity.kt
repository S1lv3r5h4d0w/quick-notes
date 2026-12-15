package com.manninghouse.notes

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** Per-widget settings: background colour, transparency, photo, text colour, delete all. */
class SettingsActivity : Activity() {

    companion object {
        private const val REQ_PHOTO = 1
        private const val PER_ROW = 6

        // null = Auto (follows your phone's colours and dark mode)
        private val SWATCHES: List<Pair<Int?, String>> = listOf(
            null to "Auto",
            0xFFFFFFFF.toInt() to "White",
            0xFFF5EBDC.toInt() to "Cream",
            0xFFFFE082.toInt() to "Yellow",
            0xFFC8E6C9.toInt() to "Mint",
            0xFFBBDEFB.toInt() to "Sky blue",
            0xFFD1C4E9.toInt() to "Lavender",
            0xFFF8BBD0.toInt() to "Pink",
            0xFF1B5E20.toInt() to "Forest green",
            0xFF1A237E.toInt() to "Navy",
            0xFF303030.toInt() to "Charcoal",
            0xFF000000.toInt() to "Black"
        )
    }

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private val swatchViews = ArrayList<Pair<Int?, TextView>>()
    private lateinit var seek: SeekBar
    private lateinit var seekValue: TextView
    private lateinit var removePhoto: Button
    private lateinit var photoHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setContentView(R.layout.activity_settings)
        setFinishOnTouchOutside(true)

        val style = WidgetStyle.load(this, widgetId)

        // Colour swatches
        buildSwatches()
        refreshSwatches(style.color)

        // Transparency (0% = solid, 100% = fully see-through)
        seek = findViewById(R.id.transparency_seek)
        seekValue = findViewById(R.id.transparency_value)
        seek.max = 100
        seek.progress = 100 - style.opacity
        seekValue.text = getString(R.string.percent, seek.progress)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                seekValue.text = getString(R.string.percent, progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {
                WidgetStyle.setOpacity(this@SettingsActivity, widgetId, 100 - bar.progress)
                refreshWidget()
            }
        })

        // Photo
        removePhoto = findViewById(R.id.remove_photo)
        photoHint = findViewById(R.id.photo_hint)
        updatePhotoUi(style.hasPhoto)
        findViewById<Button>(R.id.choose_photo).setOnClickListener { pickPhoto() }
        removePhoto.setOnClickListener {
            WidgetStyle.removePhoto(this, widgetId)
            updatePhotoUi(false)
            refreshWidget()
        }

        // Text colour
        val textGroup = findViewById<RadioGroup>(R.id.text_group)
        textGroup.check(
            when (style.textMode) {
                WidgetStyle.TEXT_LIGHT -> R.id.text_light
                WidgetStyle.TEXT_DARK -> R.id.text_dark
                else -> R.id.text_auto
            }
        )
        textGroup.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.text_light -> WidgetStyle.TEXT_LIGHT
                R.id.text_dark -> WidgetStyle.TEXT_DARK
                else -> WidgetStyle.TEXT_AUTO
            }
            WidgetStyle.setTextMode(this, widgetId, mode)
            refreshWidget()
        }

        // Delete all notes on this widget
        findViewById<Button>(R.id.delete_all).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.delete_all_title)
                .setMessage(R.string.delete_all_message)
                .setPositiveButton(R.string.delete) { _, _ ->
                    NoteStore.clearAll(this, widgetId)
                    refreshWidget()
                    Toast.makeText(this, R.string.all_deleted, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        findViewById<Button>(R.id.done_button).setOnClickListener { finish() }
    }

    private fun refreshWidget() = NotesWidget.refresh(applicationContext, widgetId)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildSwatches() {
        val rows = listOf(
            findViewById<LinearLayout>(R.id.swatch_row1),
            findViewById<LinearLayout>(R.id.swatch_row2)
        )
        SWATCHES.forEachIndexed { i, (color, name) ->
            val cell = FrameLayout(this)
            rows[i / PER_ROW].addView(cell, LinearLayout.LayoutParams(0, dp(46), 1f))
            val swatch = TextView(this).apply {
                gravity = Gravity.CENTER
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                contentDescription = name
                setOnClickListener {
                    WidgetStyle.setColor(this@SettingsActivity, widgetId, color)
                    refreshSwatches(color)
                    refreshWidget()
                }
            }
            cell.addView(swatch, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))
            swatchViews.add(color to swatch)
        }
    }

    private fun refreshSwatches(selected: Int?) {
        for ((color, view) in swatchViews) {
            val fill = color ?: getColor(R.color.widget_bg)
            val isSelected = color == selected
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
                setStroke(
                    if (isSelected) dp(3) else dp(1),
                    if (isSelected) getColor(R.color.accent) else 0x55888888
                )
            }
            view.text = when {
                isSelected -> "✓"
                color == null -> "A"
                else -> ""
            }
            view.setTextColor(if (Color.luminance(fill) < 0.5f) Color.WHITE else 0xFF1C1B1F.toInt())
        }
    }

    private fun pickPhoto() {
        // The Android photo picker: no storage permission needed
        val picker = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        } else {
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(picker, REQ_PHOTO)
        } catch (e: ActivityNotFoundException) {
            startActivityForResult(
                Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                    .addCategory(Intent.CATEGORY_OPENABLE),
                REQ_PHOTO
            )
        }
    }

    @Deprecated("Plain Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Toast.makeText(this, R.string.photo_loading, Toast.LENGTH_SHORT).show()

        Thread {
            val ok = WidgetStyle.savePhoto(applicationContext, widgetId, uri)
            runOnUiThread {
                if (!ok) {
                    Toast.makeText(this, R.string.photo_failed, Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                // A solid colour would hide the photo, so let it show through
                if (WidgetStyle.load(this, widgetId).opacity > 60) {
                    WidgetStyle.setOpacity(this, widgetId, 30)
                    seek.progress = 70
                }
                updatePhotoUi(true)
                refreshWidget()
            }
        }.start()
    }

    private fun updatePhotoUi(hasPhoto: Boolean) {
        removePhoto.visibility = if (hasPhoto) View.VISIBLE else View.GONE
        photoHint.visibility = if (hasPhoto) View.VISIBLE else View.GONE
    }
}
