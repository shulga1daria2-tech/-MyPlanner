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
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class PlannerWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_TOGGLE_TASK = "com.myplanner.app.ACTION_TOGGLE_TASK"
        const val EXTRA_TASK_ID = "extra_task_id"
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_TASK) {
            val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: return
            toggleTaskInPrefs(context, taskId)
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlannerWidget::class.java))
            manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
            onUpdate(context, manager, ids)
        }
    }

    private fun toggleTaskInPrefs(context: Context, taskId: String) {
        try {
            val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("planner_data", "") ?: return
            if (raw.isEmpty()) return
            val root = JSONObject(raw)
            val widgetTasks = root.optJSONArray("widgetToday") ?: return
            val toggledIds = root.optJSONArray("widgetToggled") ?: org.json.JSONArray()

            for (i in 0 until widgetTasks.length()) {
                val obj = widgetTasks.getJSONObject(i)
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
        val todayStr = SimpleDateFormat("d MMMM, EEEE", Locale("ru")).format(Date())
        views.setTextViewText(R.id.widget_title, todayStr.replaceFirstChar { it.uppercase() })

        // Заполняем полосу недели Пн - Вс
        val cal = Calendar.getInstance()
        val todayDay = cal.get(Calendar.DAY_OF_YEAR)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val offsetToMonday = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
        cal.add(Calendar.DAY_OF_MONTH, offsetToMonday)

        val dayNames = arrayOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
        val dayIds = arrayOf(R.id.wd_0, R.id.wd_1, R.id.wd_2, R.id.wd_3, R.id.wd_4, R.id.wd_5, R.id.wd_6)

        val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("planner_data", "") ?: ""
        val weekCounts = try {
            if (raw.isNotEmpty()) JSONObject(raw).optJSONObject("widgetWeekCounts") else null
        } catch (_: Exception) { null }
        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        for (i in 0..6) {
            val dNum = cal.get(Calendar.DAY_OF_MONTH)
            val iso = isoFmt.format(cal.time)
            val cnt = weekCounts?.optInt(iso, 0) ?: 0
            val label = if (cnt > 0) "${dayNames[i]}\n$dNum ($cnt)" else "${dayNames[i]}\n$dNum"
            views.setTextViewText(dayIds[i], label)

            if (cal.get(Calendar.DAY_OF_YEAR) == todayDay) {
                views.setTextColor(dayIds[i], Color.parseColor("#B86B43"))
                views.setInt(dayIds[i], "setBackgroundColor", Color.parseColor("#E6D5C3"))
            } else {
                views.setTextColor(dayIds[i], Color.parseColor("#3A2A1E"))
                views.setInt(dayIds[i], "setBackgroundColor", Color.TRANSPARENT)
            }
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }

        val serviceIntent = Intent(context, WidgetService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
        }
        views.setRemoteAdapter(R.id.widget_list, serviceIntent)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)

        val toggleIntent = Intent(context, PlannerWidget::class.java).apply {
            action = ACTION_TOGGLE_TASK
        }
        val togglePendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        views.setPendingIntentTemplate(R.id.widget_list, togglePendingIntent)

        val openAppIntent = Intent(context, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            context,
            1,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_title, openPending)

        appWidgetManager.updateAppWidget(appWidgetId, views)
        appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetId, R.id.widget_list)
    }
}
