package com.adrian.pricepulse.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.adrian.pricepulse.MainActivity
import com.adrian.pricepulse.R
import com.adrian.pricepulse.data.db.PricePulseDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Widget: primele 4 produse, cele cu cea mai mare scadere recenta primele.
 */
class PriceWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val rows = buildRows(context)
                for (id in appWidgetIds) {
                    appWidgetManager.updateAppWidget(id, buildViews(context, rows))
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun buildRows(context: Context): List<String> {
        val products = PricePulseDatabase.get(context).productDao().getAllProducts()

        fun dropPercent(prev: Long?, cur: Long?): Double =
            if (prev != null && cur != null && prev > 0L) (prev - cur).toDouble() / prev else -1.0

        return products
            .sortedByDescending { dropPercent(it.previousPrice, it.currentPrice) }
            .take(MAX_ROWS)
            .map { p ->
                val price = p.currentPrice?.let { String.format("%.2f %s", it / 100.0, p.currency) } ?: "—"
                val d = dropPercent(p.previousPrice, p.currentPrice)
                val arrow = when {
                    d > 0.0 -> " ↓${(d * 100).toInt()}%"
                    d < 0.0 && p.previousPrice != null && p.currentPrice != null &&
                        p.currentPrice > p.previousPrice -> " ↑"
                    else -> ""
                }
                "${p.title.take(26)}\n$price$arrow"
            }
    }

    private fun buildViews(context: Context, rows: List<String>): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_prices)

        val ids = intArrayOf(R.id.widget_row1, R.id.widget_row2, R.id.widget_row3, R.id.widget_row4)
        ids.forEachIndexed { index, viewId ->
            views.setTextViewText(viewId, rows.getOrNull(index).orEmpty())
        }
        views.setTextViewText(
            R.id.widget_empty,
            if (rows.isEmpty()) "No products yet" else ""
        )

        val intent = Intent(context, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, pi)
        return views
    }

    companion object {
        private const val MAX_ROWS = 4

        /** Apelat dupa fiecare verificare de pret. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PriceWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val intent = Intent(context, PriceWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}
