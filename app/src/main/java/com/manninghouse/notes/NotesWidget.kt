package com.manninghouse.notes

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews

class NotesWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateWidget(context, manager, id)
    }

    // Fires when the widget's size changes, e.g. folding/unfolding the phone.
    // Re-sending the full view here stops the other screen showing a stale list.
    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, widgetId: Int, newOptions: Bundle
    ) {
        updateWidget(context, manager, widgetId)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            NoteStore.removeWidget(context, id)
            WidgetStyle.clear(context, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action
        if (action != ACTION_ITEM && action != ACTION_TOGGLE_REORDER) return
        val widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

        if (action == ACTION_TOGGLE_REORDER) {
            NoteStore.toggleReorderMode(context, widgetId)
        } else {
            val noteId = intent.getLongExtra(EXTRA_NOTE_ID, -1L)
            when (intent.getStringExtra(EXTRA_COMMAND)) {
                CMD_TOGGLE -> NoteStore.toggle(context, widgetId, noteId)
                CMD_DELETE -> NoteStore.delete(context, widgetId, noteId)
                CMD_UP -> NoteStore.move(context, widgetId, noteId, -1)
                CMD_DOWN -> NoteStore.move(context, widgetId, noteId, 1)
                else -> return
            }
        }
        refresh(context, widgetId)
    }

    companion object {
        private const val ACTION_ITEM = "com.manninghouse.notes.ITEM_CLICK"
        private const val ACTION_TOGGLE_REORDER = "com.manninghouse.notes.TOGGLE_REORDER"
        private const val EXTRA_NOTE_ID = "note_id"
        private const val EXTRA_COMMAND = "command"
        private const val CMD_TOGGLE = "toggle"
        private const val CMD_DELETE = "delete"
        private const val CMD_UP = "up"
        private const val CMD_DOWN = "down"

        // Text / icon colours used when the background isn't the default
        private val LIGHT_TEXT = 0xFFFFFFFF.toInt()
        private val LIGHT_SUB = 0xB3FFFFFF.toInt()
        private val LIGHT_ICON = 0xE6FFFFFF.toInt()
        private val DARK_TEXT = 0xFF1C1B1F.toInt()
        private val DARK_SUB = 0x991C1B1F.toInt()
        private val DARK_ICON = 0xCC1C1B1F.toInt()

        fun allWidgetIds(context: Context): IntArray =
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, NotesWidget::class.java))

        fun refresh(context: Context, widgetId: Int) {
            updateWidget(context, AppWidgetManager.getInstance(context), widgetId)
        }

        // Note: launchers re-apply updates onto the existing views, so every
        // visual property is set explicitly here, every time.
        private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_notes)
            val reorder = NoteStore.isReorderMode(context, widgetId)
            val style = WidgetStyle.load(context, widgetId)
            val light = WidgetStyle.lightText(style)

            // Background: optional photo, with a colour layer on top
            val photo = if (style.hasPhoto) WidgetStyle.loadPhoto(context, widgetId) else null
            if (photo != null) {
                views.setImageViewBitmap(R.id.bg_photo, photo)
                views.setViewVisibility(R.id.bg_photo, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.bg_photo, View.GONE)
            }
            val bgColor = style.color
            if (bgColor == null) {
                views.setColor(R.id.bg_color, "setColorFilter", R.color.widget_bg)
            } else {
                views.setInt(R.id.bg_color, "setColorFilter", bgColor)
            }
            views.setInt(R.id.bg_color, "setImageAlpha", style.opacity * 255 / 100)

            // Title (tap to rename this list)
            views.setTextViewText(
                R.id.widget_title,
                NoteStore.getTitle(context, widgetId) ?: context.getString(R.string.widget_title)
            )
            textColor(views, R.id.widget_title, light, sub = false)
            textColor(views, R.id.empty_text, light, sub = true)
            views.setOnClickPendingIntent(
                R.id.widget_title,
                activityIntent(context, widgetId, AddNoteActivity::class.java, AddNoteActivity.ACTION_RENAME)
            )

            // Settings
            tintIcon(views, R.id.settings_button, light)
            views.setOnClickPendingIntent(
                R.id.settings_button,
                activityIntent(context, widgetId, SettingsActivity::class.java, "com.manninghouse.notes.SETTINGS")
            )

            // Reorder mode button (highlighted while on)
            views.setImageViewResource(
                R.id.reorder_button,
                if (reorder) R.drawable.ic_reorder_active else R.drawable.ic_reorder
            )
            tintIcon(views, R.id.reorder_button, if (reorder) null else light)
            val toggleIntent = Intent(context, NotesWidget::class.java)
                .setAction(ACTION_TOGGLE_REORDER)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            views.setOnClickPendingIntent(
                R.id.reorder_button,
                PendingIntent.getBroadcast(
                    context, widgetId, toggleIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )

            // "+" button opens the add-note popup for THIS widget
            tintIcon(views, R.id.add_button, light)
            views.setOnClickPendingIntent(
                R.id.add_button,
                activityIntent(context, widgetId, AddNoteActivity::class.java, AddNoteActivity.ACTION_ADD)
            )

            // This widget's notes
            val notes = NoteStore.load(context, widgetId)
            val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true)
            notes.forEachIndexed { i, note ->
                items.addItem(
                    note.id,
                    buildRow(context, note, reorder, i == 0, i == notes.size - 1, light)
                )
            }
            views.setRemoteAdapter(R.id.notes_list, items.build())
            views.setEmptyView(R.id.notes_list, R.id.empty_text)

            // Taps inside the list come back here, tagged with this widget's id
            val template = Intent(context, NotesWidget::class.java)
                .setAction(ACTION_ITEM)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            views.setPendingIntentTemplate(
                R.id.notes_list,
                PendingIntent.getBroadcast(
                    context, widgetId, template,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )

            manager.updateAppWidget(widgetId, views)
        }

        private fun activityIntent(
            context: Context, widgetId: Int, cls: Class<out Activity>, action: String
        ): PendingIntent {
            val intent = Intent(context, cls)
                .setAction(action)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(
                context, widgetId, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        /** light: null = system colours, true = white text, false = dark text */
        private fun textColor(views: RemoteViews, id: Int, light: Boolean?, sub: Boolean) {
            when (light) {
                null -> views.setColor(
                    id, "setTextColor", if (sub) R.color.widget_subtext else R.color.widget_text
                )
                true -> views.setTextColor(id, if (sub) LIGHT_SUB else LIGHT_TEXT)
                false -> views.setTextColor(id, if (sub) DARK_SUB else DARK_TEXT)
            }
        }

        private fun tintIcon(views: RemoteViews, id: Int, light: Boolean?) {
            // A transparent filter (0) leaves the icon's own colours alone
            views.setInt(
                id, "setColorFilter",
                when (light) {
                    null -> 0
                    true -> LIGHT_ICON
                    false -> DARK_ICON
                }
            )
        }

        private fun buildRow(
            context: Context, note: Note, reorder: Boolean,
            isFirst: Boolean, isLast: Boolean, light: Boolean?
        ): RemoteViews {
            val row = RemoteViews(context.packageName, R.layout.widget_item)
            val done = note.isChecklist && note.done

            row.setTextViewText(R.id.note_text, note.text)
            row.setImageViewResource(
                R.id.note_icon,
                when {
                    !note.isChecklist -> R.drawable.ic_bullet
                    note.done -> R.drawable.ic_checked
                    else -> R.drawable.ic_unchecked
                }
            )
            // Always set these explicitly: list rows get recycled.
            row.setInt(
                R.id.note_text, "setPaintFlags",
                if (done) Paint.ANTI_ALIAS_FLAG or Paint.STRIKE_THRU_TEXT_FLAG else Paint.ANTI_ALIAS_FLAG
            )
            textColor(row, R.id.note_text, light, sub = done)
            tintIcon(row, R.id.note_icon, light)
            tintIcon(row, R.id.move_up, light)
            tintIcon(row, R.id.move_down, light)
            tintIcon(row, R.id.delete_button, light)

            // Reorder mode: show arrows, hide delete (no accidental deletes while moving)
            row.setViewVisibility(
                R.id.move_up,
                if (!reorder) View.GONE else if (isFirst) View.INVISIBLE else View.VISIBLE
            )
            row.setViewVisibility(
                R.id.move_down,
                if (!reorder) View.GONE else if (isLast) View.INVISIBLE else View.VISIBLE
            )
            row.setViewVisibility(R.id.delete_button, if (reorder) View.GONE else View.VISIBLE)

            row.setOnClickFillInIntent(R.id.row_root, command(note.id, CMD_TOGGLE))
            row.setOnClickFillInIntent(R.id.delete_button, command(note.id, CMD_DELETE))
            row.setOnClickFillInIntent(R.id.move_up, command(note.id, CMD_UP))
            row.setOnClickFillInIntent(R.id.move_down, command(note.id, CMD_DOWN))
            return row
        }

        private fun command(noteId: Long, cmd: String): Intent =
            Intent().putExtra(EXTRA_NOTE_ID, noteId).putExtra(EXTRA_COMMAND, cmd)
    }
}
