package piru.module

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

// This provider is not exported. A launcher can only submit the exact immutable
// actions supplied by Piru. The Swift side resolves each token against live data.
class MedChecklistWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            TAP, REFRESH, PAGE, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
            AppWidgetManager.ACTION_APPWIDGET_UPDATE, AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED -> {
                if (ids(context).isEmpty()) return
                if (intent.action == PAGE) {
                    val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                    if (id !in ids(context)) return
                    pages[id] = intent.getIntExtra("page", 0)
                }
                val token = if (intent.action == TAP) intent.data?.lastPathSegment ?: return else ""
                val request = UUID.randomUUID().toString()
                waiting[request] = goAsync()
                handler.postDelayed({
                    waiting.remove(request)?.let { pending ->
                        try {
                            if (token.isNotEmpty()) {
                                // An unconfirmed write must not offer a blind retry.
                                updateViews(context, JSONObject().put("rows", JSONArray()).put("notice", "unavailable"))
                            }
                        } finally {
                            pending.finish()
                        }
                    }
                }, 8500L)
                PiruAppDelegate.shared.onChecklist(request + "|" + token)
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { pages.remove(it) }
    }

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(action(context, ""))
    }

    companion object {
        private const val PAGE = "piru.module.CHECKLIST_PAGE"
        private val pages = mutableMapOf<Int, Int>()
        private const val TAP = "piru.module.CHECKLIST_TAP"
        private const val REFRESH = "piru.module.CHECKLIST_REFRESH"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        private val waiting = mutableMapOf<String, BroadcastReceiver.PendingResult>()
        private val handler = Handler(Looper.getMainLooper())

        private fun ids(c: Context) = AppWidgetManager.getInstance(c)
            .getAppWidgetIds(ComponentName(c, MedChecklistWidget::class.java))

        private fun action(c: Context, token: String): PendingIntent {
            val intent = Intent(c, MedChecklistWidget::class.java)
                .setAction(if (token.isEmpty()) REFRESH else TAP)
                .setData(Uri.Builder().scheme("piru-widget").authority("check").appendPath(token).build())
            return PendingIntent.getBroadcast(c, 0, intent, FLAGS)
        }

        private fun nextPage(c: Context, id: Int, page: Int): PendingIntent {
            val intent = Intent(c, MedChecklistWidget::class.java)
                .setAction(PAGE)
                .setData(Uri.parse("piru-widget://page/$id/$page"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra("page", page)
            return PendingIntent.getBroadcast(c, 0, intent, FLAGS)
        }

        fun install(c: Context) {
            AndroidPlatform.checklistPresent = { ids(c).isNotEmpty() }
            AndroidPlatform.checklistOutput = { payload ->
                handler.post {
                    val page = JSONObject(payload)
                    val request = page.getString("request")
                    try {
                        if (ids(c).isNotEmpty()) display(c, page)
                    } finally {
                        waiting.remove(request)?.finish()
                    }
                }
            }
        }

        private fun display(c: Context, page: JSONObject) {
            val next = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, page.getInt("boundary"))
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 1)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
            }
            c.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.RTC, next.timeInMillis, action(c, "")
            )
            updateViews(c, page)
        }

        private fun updateViews(c: Context, page: JSONObject) {
            val manager = AppWidgetManager.getInstance(c)
            for (id in ids(c)) {
                val options = manager.getAppWidgetOptions(id)
                val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
                val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
                manager.updateAppWidget(id, render(c, page, id, width, height))
            }
        }

        fun render(c: Context, page: JSONObject, id: Int, width: Int, height: Int): RemoteViews {
            val root = RemoteViews(c.packageName, R.layout.med_checklist)
            root.removeAllViews(R.id.med_rows)
            val rows = page.getJSONArray("rows")
            val notice = when (page.getString("notice")) {
                "changed" -> R.string.med_changed
                "locked" -> R.string.med_hidden
                "unavailable" -> R.string.med_unavailable
                else -> 0
            }
            val search = Intent(Intent.ACTION_VIEW, Uri.parse("piru://quicklog?widgetSearch=1"), c, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val other = PendingIntent.getActivity(c, 0, search, FLAGS)
            val lines = mutableListOf<RemoteViews>()
            var used = 0
            fun newLine() {
                lines.add(RemoteViews(c.packageName, R.layout.med_line))
                used = 0
            }
            fun chip(label: String, background: Int, color: Int, tap: PendingIntent?, size: Int) {
                if (lines.isEmpty() || used + size > width - 8) newLine()
                val pill = RemoteViews(c.packageName, R.layout.med_chip)
                pill.setTextViewText(R.id.med_chip, label)
                pill.setTextColor(R.id.med_chip, color)
                pill.setInt(R.id.med_chip, "setBackgroundResource", background)
                if (tap != null) pill.setOnClickPendingIntent(R.id.med_chip, tap)
                lines.last().addView(R.id.med_line, pill)
                used += size
            }
            val neutral = 0xFFD8D6DE.toInt()
            if (notice != 0) {
                chip(c.getString(notice), R.drawable.med_other, neutral, action(c, ""), width)
            }
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val done = row.getBoolean("done")
                val due = row.getBoolean("due")
                val title = row.getString("title")
                val time = row.getString("detail")
                val icon = when {
                    done -> "✓ "
                    row.getBoolean("prn") -> ""
                    else -> "○ "
                }
                val label = icon + title + if (time.isEmpty()) "" else "\n$time"
                val bg = when {
                    done -> R.drawable.med_done
                    due -> R.drawable.med_due
                    else -> R.drawable.med_pending
                }
                val color = if (done) 0xFF35E877.toInt() else 0xFFFF668A.toInt()
                chip(label, bg, color, if (done) null else action(c, row.getString("token")),
                    30 + 8 * maxOf(icon.length + title.length, time.length))
            }
            // Keep search on the last line. If the launcher is too short, a separate
            // immutable action cycles through the overflow without submitting a dose.
            val label = "＋ " + c.getString(R.string.med_other)
            val otherWidth = 30 + 8 * label.length
            val capacity = maxOf(2, (height - 8) / 50)
            if (lines.size > capacity || (lines.size == capacity && used + otherWidth > width - 8)) {
                val perPage = capacity - 1
                val count = (lines.size + perPage - 1) / perPage
                val index = (pages[id] ?: 0).coerceIn(0, count - 1)
                val start = index * perPage
                for (line in lines.drop(start).take(perPage)) root.addView(R.id.med_rows, line)
                lines.clear()
                chip(label, R.drawable.med_other, neutral, other, 0)
                chip("${index + 1}/$count  ›", R.drawable.med_other, neutral,
                    nextPage(c, id, (index + 1) % count), 0)
            } else {
                pages.remove(id)
                chip(label, R.drawable.med_other, neutral, other, otherWidth)
            }
            for (line in lines) root.addView(R.id.med_rows, line)
            return root
        }
    }
}
