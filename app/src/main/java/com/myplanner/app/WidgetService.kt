package com.myplanner.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.TypedValue
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return WidgetItemFactory(this.applicationContext)
    }
}

class WidgetItemFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {

    data class WTask(val id: String, val time: String, val title: String, val done: Boolean)
    private val items = mutableListOf<WTask>()
    private var fontSizeSp = 15f

    override fun onCreate() {}

    override fun onDataSetChanged() {
        items.clear()
        try {
            val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("planner_data", "") ?: return
            if (raw.isEmpty()) return
            val root = JSONObject(raw)

            val wCfg = root.optJSONObject("widgetSettings")
            fontSizeSp = (wCfg?.optDouble("fontSize", 15.0) ?: 15.0).toFloat()

            val selectedDate = prefs.getString("widget_selected_date", "") ?: ""
            val byDate = root.optJSONObject("widgetByDate")
            val arr = if (selectedDate.isNotEmpty() && byDate != null && byDate.has(selectedDate)) {
                byDate.optJSONArray(selectedDate)
            } else {
                root.optJSONArray("widgetToday")
            } ?: return

            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                items.add(
                    WTask(
                        id = obj.optString("id"),
                        time = obj.optString("time", ""),
                        title = obj.optString("title", ""),
                        done = obj.optBoolean("done", false)
                    )
                )
            }
        } catch (_: Exception) { }
    }

    override fun onDestroy() { items.clear() }
    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_item)
        if (position >= items.size) return views
        val item = items[position]

        views.setTextViewText(R.id.widget_item_check, if (item.done) "●" else "○")
        views.setTextViewText(R.id.widget_item_time, item.time)
        views.setTextViewText(R.id.widget_item_title, item.title)
        views.setTextViewTextSize(R.id.widget_item_title, TypedValue.COMPLEX_UNIT_SP, fontSizeSp)

        if (item.done) {
            views.setInt(R.id.widget_item_title, "setPaintFlags", Paint.STRIKE_THRU_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG)
            views.setTextColor(R.id.widget_item_title, Color.parseColor("#857567"))
        } else {
            views.setInt(R.id.widget_item_title, "setPaintFlags", Paint.ANTI_ALIAS_FLAG)
            views.setTextColor(R.id.widget_item_title, Color.parseColor("#3A2A1E"))
        }

        val fillInIntent = Intent().apply {
            putExtra(PlannerWidget.EXTRA_TASK_ID, item.id)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = true
}

class BackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        return try {
            val prefs = applicationContext.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("planner_data", "") ?: return Result.success()
            if (raw.isEmpty()) return Result.success()

            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
            val fileName = "MyPlanner_Backup_$stamp.json"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/MyPlanner")
                }
                val resolver = applicationContext.contentResolver
                val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { it.write(raw.toByteArray()) }
                }
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "MyPlanner")
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).writeText(raw)
            }
            Result.success()
        } catch (_: Exception) {
            Result.success()
        }
    }
}
