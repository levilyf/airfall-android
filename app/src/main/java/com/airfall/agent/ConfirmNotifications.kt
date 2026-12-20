package com.airfall.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

object ConfirmNotifications {
    private const val CHANNEL_ID = "airfall_confirmations"

    fun show(context: Context, id: String, summary: String, countdownSeconds: Int) {
        if (id.isBlank()) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Airfall action approvals", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Approve or deny actions requested by the Airfall agent."
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(channel)
        }
        val notificationId = id.hashCode() and 0x7fffffff
        fun actionIntent(action: String): PendingIntent {
            val requestCode = notificationId + if (action == ConfirmationReceiver.ACTION_ALLOW) 1 else 2
            val intent = Intent(context, ConfirmationReceiver::class.java)
                .setAction(action)
                .putExtra(ConfirmationReceiver.EXTRA_CONFIRM_ID, id)
            return PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val expiry = if (countdownSeconds > 0) "Approval expires in $countdownSeconds seconds." else "Approval required."
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Airfall needs approval")
            .setContentText(summary.take(120))
            .setStyle(Notification.BigTextStyle().bigText(summary + "\n\n" + expiry))
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Deny", actionIntent(ConfirmationReceiver.ACTION_DENY)).build())
            .addAction(Notification.Action.Builder(null, "Allow once", actionIntent(ConfirmationReceiver.ACTION_ALLOW)).build())
            .build()
        manager.notify(notificationId, notification)
    }

    fun dismiss(context: Context, id: String) {
        if (id.isBlank()) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(id.hashCode() and 0x7fffffff)
    }
}

class ConfirmationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_CONFIRM_ID).orEmpty()
        if (id.isBlank()) return
        BrainClient.replyToConfirmation(id, intent.action == ACTION_ALLOW)
        ConfirmNotifications.dismiss(context, id)
    }

    companion object {
        const val EXTRA_CONFIRM_ID = "confirm_id"
        const val ACTION_ALLOW = "com.airfall.agent.CONFIRM_ALLOW"
        const val ACTION_DENY = "com.airfall.agent.CONFIRM_DENY"
    }
}
