package com.myplanner.app

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class QuickNoteActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 42, 48, 42)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FAF7F2"))
                cornerRadius = 48f
                setStroke(3, Color.parseColor("#E3D9C6"))
            }
        }

        val titleView = TextView(this).apply {
            text = "⚡︎ Быстрая заметка"
            textSize = 18f
            setTextColor(Color.parseColor("#4A3525"))
            setPadding(0, 0, 0, 24)
        }

        val input = EditText(this).apply {
            hint = "Записать идею, покупку или задачу..."
            textSize = 15f
            setTextColor(Color.parseColor("#3A2A1E"))
            setHintTextColor(Color.parseColor("#857567"))
            minLines = 2
            setPadding(28, 24, 28, 24)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2ECE1"))
                cornerRadius = 28f
            }
            requestFocus()
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, 28, 0, 0)
        }

        val cancelBtn = Button(this).apply {
            text = "Отмена"
            setTextColor(Color.parseColor("#857567"))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { finish() }
        }

        val saveBtn = Button(this).apply {
            text = "Сохранить"
            setTextColor(Color.parseColor("#FFFDF9"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B86B43"))
                cornerRadius = 28f
            }
            setPadding(36, 12, 36, 12)
            setOnClickListener {
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    saveQuickNote(txt)
                    Toast.makeText(this@QuickNoteActivity, "Сохранено в Быстрые заметки", Toast.LENGTH_SHORT).show()
                }
                finish()
            }
        }

        btnRow.addView(cancelBtn)
        btnRow.addView(saveBtn)
        root.addView(titleView)
        root.addView(input)
        root.addView(btnRow)
        setContentView(root)
    }

    private fun saveQuickNote(text: String) {
        try {
            val prefs = getSharedPreferences("MyPlannerPrefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("planner_data", "") ?: ""
            val root = if (raw.isNotEmpty()) JSONObject(raw) else JSONObject()
            val notes = root.optJSONArray("quickNotes") ?: JSONArray()
            notes.put(JSONObject().apply {
                put("id", "qn_" + System.currentTimeMillis())
                put("text", text)
                put("done", false)
            })
            root.put("quickNotes", notes)
            prefs.edit().putString("planner_data", root.toString()).apply()

            val manager = AppWidgetManager.getInstance(this)
            val ids = manager.getAppWidgetIds(ComponentName(this, PlannerWidget::class.java))
            if (ids.isNotEmpty()) {
                sendBroadcast(Intent(this, PlannerWidget::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                })
            }
        } catch (_: Exception) { }
    }
}
