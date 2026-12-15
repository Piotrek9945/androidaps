package app.aaps.plugins.sync.wear.calculator

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews
import app.aaps.plugins.sync.R

/**
 * 1x1 home screen widget: a syringe and the diabetes-calculator dose to give now ("6.1U"), local patch, branch
 * calculator-dose. Classic RemoteViews like AAPS's SmallWidget, so lock-screen hosts accept it. [CalculatorDose]
 * redraws it when its text changes; the system's 30 min period only turns an old dose into "?".
 */
class CalculatorDoseWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        render(context, appWidgetManager, appWidgetIds)
    }

    companion object {

        /** Redraws every placed widget; nothing when none is placed. */
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, CalculatorDoseWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val widget = CalculatorDose.current?.widget() ?: CalculatorDose.Widget("?", CalculatorDose.Widget.Tone.UNKNOWN)
            val views = RemoteViews(context.packageName, R.layout.calculator_dose_widget)
            views.setTextViewText(R.id.calculator_dose_widget_text, widget.text)
            views.setTextColor(R.id.calculator_dose_widget_text, color(widget.tone))
            // the syringe in the insulin colour, grey when the dose is unknown
            views.setInt(R.id.calculator_dose_widget_icon, "setColorFilter", if (widget.tone == CalculatorDose.Widget.Tone.UNKNOWN) color(widget.tone) else INSULIN)
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
                val pi = PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.calculator_dose_widget_root, pi)
            }
            manager.updateAppWidget(ids, views)
        }

        /** AAPS dark theme "insulin" colour (ElementColors), as the syringe of the IOB chip. */
        private val INSULIN = Color.parseColor("#67DFE8")

        private fun color(tone: CalculatorDose.Widget.Tone): Int = when (tone) {
            CalculatorDose.Widget.Tone.GIVE    -> Color.WHITE
            CalculatorDose.Widget.Tone.NOTHING -> Color.parseColor("#CFD8DC")
            CalculatorDose.Widget.Tone.BLOCKED -> Color.parseColor("#FFB74D")
            CalculatorDose.Widget.Tone.UNKNOWN -> Color.parseColor("#90A4AE")
        }
    }
}
