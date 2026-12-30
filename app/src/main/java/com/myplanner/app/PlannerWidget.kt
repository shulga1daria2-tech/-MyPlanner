package com.myplanner.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class PlannerWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_TOGGLE_TASK = "com.myplanner.app.ACTION_TOGGLE_TASK"
        const val ACTION_SELECT_DAY = "com.myplanner.app.ACTION_SELECT_DAY"
        const val ACTION_SHIFT_WEEK = "com.myplanner.app.ACTION_SHIFT_WEEK"
        const val ACTION_RESET_TODAY = "com.myplanner.app.ACTION_RESET_TODAY"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_DATE_ISO = "extra_date_iso"
        const val EXTRA_WEEK_DELTA = "extra_week_delta"
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, PlannerWidget::class.java))

        when (intent.action) {
            ACTION_TOGGLE_TASK -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
                toggleTaskInPrefs(context, taskId)
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
                onUpdate(context, manager, ids)
            }
            ACTION_SELECT_DAY -> {
                val dateIso = intent.getStringExtra(EXTRA_DATE_ISO) ?: return
                prefs.edit().putString("widget_selected_date", dateIso).apply()
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
                onUpdate(context, manager, ids)
            }
            ACTION_SHIFT_WEEK -> {
                val delta = intent.getIntExtra(EXTRA_WEEK_DELTA, 0)
                val curOffset = prefs.getInt("widget_week_offset", 0) + delta
                prefs.edit().putInt("widget_week_offset", curOffset).apply()
                onUpdate(context, manager, ids)
            }
            ACTION_RESET_TODAY -> {
                val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val todayIso = isoFmt.format(Calendar.getInstance().time)
                prefs.edit()
                    .putInt("widget_week_offset", 0)
                    .putString("widget_selected_date", todayIso)
                    .apply()
                manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
                onUpdate(context, manager, ids)
            }
        }
    }

    private fun toggleTaskInPrefs(context: Context, taskId: String) {
        try {
            val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("planner_data", "") ?: return
            if (raw.isEmpty()) return
            val root = JSONObject(raw)
            val selectedDate = prefs.getString("widget_selected_date", "") ?: ""
            val byDate = root.optJSONObject("widgetByDate")
            val dayArr = if (selectedDate.isNotEmpty() && byDate != null && byDate.has(selectedDate)) {
                byDate.optJSONArray(selectedDate)
            } else {
                root.optJSONArray("widgetToday")
            } ?: return

            val toggledIds = root.optJSONArray("widgetToggled") ?: JSONArray()
            for (i in 0 until dayArr.length()) {
                val obj = dayArr.getJSONObject(i)
                if (obj.optString("id") == taskId) {
                    val newState = !obj.optBoolean("done", false)
                    obj.put("done", newState)
                    toggledIds.put(JSONObject().apply {
                        put("id", taskId)
                        put("done", newState)
                    })
                    break
                }
            }
            root.put("widgetToggled", toggledIds)
            prefs.edit().putString("planner_data", root.toString()).apply()
        } catch (_: Exception) { }
    }

    private fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_layout)
        val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("planner_data", "") ?: ""
        val root = try { if (raw.isNotEmpty()) JSONObject(raw) else null } catch (_: Exception) { null }

        val wCfg = root?.optJSONObject("widgetSettings")
        val bgHex = wCfg?.optString("bgColor", "#FAF7F2") ?: "#FAF7F2"
        val alphaPct = wCfg?.optInt("alpha", 96) ?: 96
        try {
            val alphaInt = (alphaPct.coerceIn(0, 100) * 255) / 100
            if (bgHex == "none") {
                views.setInt(R.id.widget_bg_img, "setImageAlpha", 0)
            } else {
                views.setInt(R.id.widget_bg_img, "setColorFilter", Color.parseColor(bgHex))
                views.setInt(R.id.widget_bg_img, "setImageAlpha", alphaInt)
            }
        } catch (_: Exception) { }

        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayIso = isoFmt.format(Calendar.getInstance().time)
        var selectedIso = prefs.getString("widget_selected_date", "") ?: ""
        if (selectedIso.isEmpty()) selectedIso = todayIso

        val headerText = try {
            val parsed = isoFmt.parse(selectedIso)
            if (parsed != null) {
                SimpleDateFormat("d MMMM, EE", Locale("ru")).format(parsed).replaceFirstChar { it.uppercase() }
            } else selectedIso
        } catch (_: Exception) { selectedIso }
        views.setTextViewText(R.id.widget_title, headerText)

        val weekOffset = prefs.getInt("widget_week_offset", 0)
        val cal = Calendar.getInstance()
        cal.add(Calendar.WEEK_OF_YEAR, weekOffset)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val offsetToMonday = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
        cal.add(Calendar.DAY_OF_MONTH, offsetToMonday)

        val dayNames = arrayOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
        val colIds = arrayOf(R.id.wcol_0, R.id.wcol_1, R.id.wcol_2, R.id.wcol_3, R.id.wcol_4, R.id.wcol_5, R.id.wcol_6)
        val dayIds = arrayOf(R.id.wd_0, R.id.wd_1, R.id.wd_2, R.id.wd_3, R.id.wd_4, R.id.wd_5, R.id.wd_6)
        val barIds = arrayOf(R.id.wb_0, R.id.wb_1, R.id.wb_2, R.id.wb_3, R.id.wb_4, R.id.wb_5, R.id.wb_6)
        val weekBusy = root?.optJSONObject("widgetWeekBusy")

        for (i in 0..6) {
            val dNum = cal.get(Calendar.DAY_OF_MONTH)
            val iso = isoFmt.format(cal.time)
            views.setTextViewText(dayIds[i], "${dayNames[i]}\n$dNum")

            val busyPct = weekBusy?.optInt(iso, 0) ?: 0
            views.setProgressBar(barIds[i], 100, busyPct, false)

            if (iso == selectedIso) {
                views.setTextColor(dayIds[i], Color.parseColor("#B86B43"))
                views.setInt(colIds[i], "setBackgroundColor", Color.parseColor("#E6D5C3"))
            } else if (i >= 5) {
                views.setTextColor(dayIds[i], Color.parseColor("#C97A63"))
                views.setInt(colIds[i], "setBackgroundColor", Color.TRANSPARENT)
            } else {
                views.setTextColor(dayIds[i], Color.parseColor("#3A2A1E"))
                views.setInt(colIds[i], "setBackgroundColor", Color.TRANSPARENT)
            }

            val selIntent = Intent(context, PlannerWidget::class.java).apply {
                action = ACTION_SELECT_DAY
                putExtra(EXTRA_DATE_ISO, iso)
            }
            val selPending = PendingIntent.getBroadcast(
                context, (100 + i), selIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(colIds[i], selPending)
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        val prevPending = PendingIntent.getBroadcast(
            context, 201,
            Intent(context, PlannerWidget::class.java).apply { action = ACTION_SHIFT_WEEK; putExtra(EXTRA_WEEK_DELTA, -1) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nextPending = PendingIntent.getBroadcast(
            context, 202,
            Intent(context, PlannerWidget::class.java).apply { action = ACTION_SHIFT_WEEK; putExtra(EXTRA_WEEK_DELTA, 1) },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val todayPending = PendingIntent.getBroadcast(
            context, 207,
            Intent(context, PlannerWidget::class.java).apply { action = ACTION_RESET_TODAY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_prev_week, prevPending)
        views.setOnClickPendingIntent(R.id.widget_next_week, nextPending)
        views.setOnClickPendingIntent(R.id.widget_today_btn, todayPending)

        val qnPending = PendingIntent.getActivity(
            context, 203,
            Intent(context, QuickNoteActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_quick_note_btn, qnPending)

        val addPending = PendingIntent.getActivity(
            context, 204,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_date", selectedIso)
                putExtra("open_add", true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_add_task_btn, addPending)

        val openDayPending = PendingIntent.getActivity(
            context, 205,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_date", selectedIso)
                putExtra("open_add", false)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_title, openDayPending)
        views.setOnClickPendingIntent(R.id.widget_empty, openDayPending)
        views.setOnClickPendingIntent(R.id.widget_body_click, openDayPending)
        views.setOnClickPendingIntent(R.id.widget_root, openDayPending)

        val serviceIntent = Intent(context, WidgetService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
        views.setRemoteAdapter(R.id.widget_list, serviceIntent)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)

        val togglePending = PendingIntent.getBroadcast(
            context, 206,
            Intent(context, PlannerWidget::class.java).apply { action = ACTION_TOGGLE_TASK },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.widget_list, togglePending)

        appWidgetManager.updateAppWidget(appWidgetId, views)
        appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list)
    }
}
