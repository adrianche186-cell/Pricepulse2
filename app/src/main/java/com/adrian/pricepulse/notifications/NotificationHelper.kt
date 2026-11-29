package com.adrian.pricepulse.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.adrian.pricepulse.MainActivity
import com.adrian.pricepulse.R

object NotificationHelper {

    const val CHANNEL_ID = "pricepulse_price_alerts"
    const val EXTRA_OPEN_PRODUCT_HISTORY_ID = "open_product_history_id"

    private var channelCreated = false

    fun ensureChannel(context: Context) {

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }

        if (channelCreated) {
            return
        }

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Price Alerts",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications when a tracked product price drops"
            enableVibration(true)
            enableLights(true)
        }

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        notificationManager.createNotificationChannel(channel)

        channelCreated = true
    }

    fun notifyPriceDrop(
        context: Context,
        notificationId: Int,
        productId: Long,
        title: String,
        text: String
    ) {

        ensureChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {

            putExtra(EXTRA_OPEN_PRODUCT_HISTORY_ID, productId)

            flags =
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NEW_TASK
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(text)
            )
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat
            .from(context)
            .notify(notificationId, notification)
    }
}