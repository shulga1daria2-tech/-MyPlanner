package com.myplanner.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == Activity.RESULT_OK && result.data?.data != null) {
            arrayOf(result.data!!.data!!)
        } else {
            null
        }
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        createNotificationChannel()
        requestPermissionsIfNeeded()
        scheduleAutoBackup()

        webView = WebView(this)
        setContentView(webView)

        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                fileChooserLauncher.launch(Intent.createChooser(intent, "Выберите файл"))
                return true
            }
        }
        webView.addJavascriptInterface(AndroidBridge(this), "AndroidBridge")

        handleLaunchIntent(intent)
        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            handleLaunchIntent(intent)
            webView.reload()
        }
    }

    private fun handleLaunchIntent(intent: Intent) {
        val openDate = intent.getStringExtra("open_date")
        val openAdd = intent.getBooleanExtra("open_add", false)
        if (openDate != null || openAdd) {
            val prefs = getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            prefs.edit()
                .putString("launch_date", openDate ?: "")
                .putBoolean("launch_add", openAdd)
                .apply()
        }
    }

    private fun scheduleAutoBackup() {
        val workRequest = PeriodicWorkRequestBuilder<BackupWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "MyPlannerAutoBackup",
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )
    }

    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "myplanner_tasks",
                "Напоминания о задачах",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о начале задач из планера"
                enableVibration(true)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    inner class AndroidBridge(private val context: Context) {

        @JavascriptInterface
        fun syncData(jsonData: String) {
            val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            prefs.edit().putString("planner_data", jsonData).apply()
            updateWidgets()
        }

        @JavascriptInterface
        fun loadData(): String {
            val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            return prefs.getString("planner_data", "") ?: ""
        }

        @JavascriptInterface
        fun consumeLaunchParams(): String {
            val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            val d = prefs.getString("launch_date", "") ?: ""
            val add = prefs.getBoolean("launch_add", false)
            prefs.edit().remove("launch_date").remove("launch_add").apply()
            return JSONObject().apply {
                put("date", d)
                put("add", add)
            }.toString()
        }

        @JavascriptInterface
        fun exportBackup(jsonData: String) {
            try {
                val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
                val fileName = "MyPlanner_$stamp.json"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/MyPlanner")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
                    if (uri != null) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(jsonData.toByteArray()) }
                    }
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "MyPlanner")
                    if (!dir.exists()) dir.mkdirs()
                    File(dir, fileName).writeText(jsonData)
                }
                runOnUiThread {
                    Toast.makeText(context, "Сохранено в Documents/MyPlanner/$fileName", Toast.LENGTH_LONG).show()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(context, "Ошибка сохранения файла", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun scheduleAlarm(id: String, title: String, timeText: String, triggerAtMillis: Long) {
            if (triggerAtMillis <= System.currentTimeMillis()) return
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                putExtra("task_id", id)
                putExtra("task_title", title)
                putExtra("task_time", timeText)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                } else {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                }
            } catch (_: Exception) {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
        }

        @JavascriptInterface
        fun cancelAlarm(id: String) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, AlarmReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                id.hashCode(),
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
            }
        }

        private fun updateWidgets() {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val ids = appWidgetManager.getAppWidgetIds(
                    ComponentName(context, PlannerWidget::class.java)
                )
                if (ids.isNotEmpty()) {
                    val intent = Intent(context, PlannerWidget::class.java).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                    context.sendBroadcast(intent)
                }
            } catch (_: Exception) { }
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val id = intent.getStringExtra("task_id") ?: "0"

        if (action == "com.myplanner.app.ACTION_COMPLETE_ALARM") {
            markTaskDoneFromNotification(context, id)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(id.hashCode())
            return
        }

        val title = intent.getStringExtra("task_title") ?: "Задача начинается"
        val time = intent.getStringExtra("task_time") ?: ""

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            id.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val doneIntent = Intent(context, AlarmReceiver::class.java).apply {
            this.action = "com.myplanner.app.ACTION_COMPLETE_ALARM"
            putExtra("task_id", id)
        }
        val donePending = PendingIntent.getBroadcast(
            context,
            (id + "_done").hashCode(),
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, "myplanner_tasks")
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("⏰ $time — Пора начинать!")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .addAction(android.R.drawable.checkbox_on_background, "✓ Выполнено", donePending)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(id.hashCode(), notification)
    }

    private fun markTaskDoneFromNotification(context: Context, taskId: String) {
        try {
            val prefs = context.getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("planner_data", "") ?: return
            if (raw.isEmpty()) return
            val root = JSONObject(raw)
            val toggled = root.optJSONArray("widgetToggled") ?: JSONArray()
            toggled.put(JSONObject().apply {
                put("id", taskId)
                put("done", true)
            })
            root.put("widgetToggled", toggled)
            prefs.edit().putString("planner_data", root.toString()).apply()

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlannerWidget::class.java))
            if (ids.isNotEmpty()) {
                context.sendBroadcast(Intent(context, PlannerWidget::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                })
            }
        } catch (_: Exception) { }
    }
}
