package piru.module

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.*

private const val ID = AppWidgetManager.EXTRA_APPWIDGET_ID
private fun Context.settings(id: Int) = getSharedPreferences("quick-log-$id", Context.MODE_PRIVATE)

// The launcher receives only the chosen label and an opaque, immutable action.
// Piru handles unlock, review, logging and undo in its normal Quick Log flow.
class QuickLogWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val prefs = context.settings(id)
            val link = Uri.parse("piru://quicklog").buildUpon()
            val name = prefs.getString("name", "").orEmpty()
            if (name.isNotBlank()) {
                link.appendQueryParameter(if (prefs.getBoolean("routine", false)) "routine" else "substance", name)
            }
            val intent = Intent(Intent.ACTION_VIEW, link.build(), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val tap = PendingIntent.getActivity(context, id, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)
            val views = RemoteViews(context.packageName, R.layout.quick_log_widget)
            val label = prefs.getString("label", "").orEmpty().ifBlank { context.getString(R.string.widget_log) }
            views.setTextViewText(R.id.quick_log_button, "＋ $label")
            views.setOnClickPendingIntent(R.id.quick_log_button, tap)
            manager.updateAppWidget(id, views)
        }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { context.deleteSharedPreferences("quick-log-$it") }
    }
}

class QuickLogConfiguration : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setResult(RESULT_CANCELED)
        val widgetId = intent.getIntExtra(ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val manager = AppWidgetManager.getInstance(this)
        if (manager.getAppWidgetInfo(widgetId)?.provider != android.content.ComponentName(this, QuickLogWidget::class.java)) {
            finish()
            return
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        val choices = RadioGroup(this)
        fun option(title: Int) = RadioButton(this).apply {
            setId(android.view.View.generateViewId())
            setText(title)
            choices.addView(this)
        }
        val substance = option(R.string.widget_substance)
        val routine = option(R.string.widget_routine)
        substance.isChecked = true
        box.addView(choices)
        fun field(title: Int) = EditText(this).apply {
            setHint(title)
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(android.text.InputFilter.LengthFilter(120))
            box.addView(this)
        }
        // Configuration is exported to launchers. Never reveal an existing target here.
        val name = field(R.string.widget_name)
        val label = field(R.string.widget_label)
        box.addView(Button(this).apply {
            setText(android.R.string.ok)
            setOnClickListener {
                settings(widgetId).edit().putBoolean("routine", routine.isChecked)
                    .putString("name", name.text.toString().trim())
                    .putString("label", label.text.toString().trim()).apply()
                QuickLogWidget().onUpdate(this@QuickLogConfiguration, manager, intArrayOf(widgetId))
                setResult(RESULT_OK, Intent().putExtra(ID, widgetId))
                finish()
            }
        })
        setContentView(ScrollView(this).apply { addView(box) })
    }
}
