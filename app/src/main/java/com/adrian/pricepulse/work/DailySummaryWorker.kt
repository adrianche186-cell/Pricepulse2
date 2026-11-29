package com.adrian.pricepulse.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.adrian.pricepulse.data.db.PricePulseDatabase
import com.adrian.pricepulse.notifications.NotificationHelper
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Rezumat zilnic (09:00): cate produse au scazut in ultimele 24h si care a scazut cel mai mult.
 */
class DailySummaryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val dao = PricePulseDatabase.get(applicationContext).productDao()
            val since = System.currentTimeMillis() - 24L * 3600L * 1000L

            data class Drop(val title: String, val percent: Double, val newPrice: Long, val currency: String)

            val drops = dao.getAllProducts().mapNotNull { p ->
                val h = dao.getFullHistory(p.id) // DESC
                if (h.size < 2 || h[0].timestamp < since || h[0].price >= h[1].price) return@mapNotNull null
                Drop(
                    title = p.title,
                    percent = (h[1].price - h[0].price).toDouble() / h[1].price * 100.0,
                    newPrice = h[0].price,
                    currency = p.currency
                )
            }.sortedByDescending { it.percent }

            if (drops.isNotEmpty()) {
                val best = drops.first()
                NotificationHelper.notifyPriceDrop(
                    context = applicationContext,
                    notificationId = SUMMARY_NOTIFICATION_ID,
                    productId = 0L,
                    title = "${drops.size} price drop${if (drops.size > 1) "s" else ""} today",
                    text = "Biggest: ${best.title.take(40)} ↓${best.percent.toInt()}% " +
                        "(${String.format("%.2f %s", best.newPrice / 100.0, best.currency)})"
                )
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "pricepulse_daily_summary"
        private const val SUMMARY_NOTIFICATION_ID = 2_000_000

        fun schedule(context: Context) {
            val now = Calendar.getInstance()
            val next = (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 9)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
            }

            val request = PeriodicWorkRequestBuilder<DailySummaryWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(next.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
