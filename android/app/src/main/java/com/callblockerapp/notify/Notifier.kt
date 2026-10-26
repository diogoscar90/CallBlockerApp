package com.callblockerapp.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.callblockerapp.MainActivity
import com.callblockerapp.R
import com.callblockerapp.data.CallLogStore

/**
 * Avisa o usuario do que foi feito com uma chamada.
 *
 * Uma chamada silenciada nao produz nenhum sinal perceptivel -- esse e o ponto
 * dela --, entao sem notificacao o usuario so descobre o que aconteceu abrindo o
 * registro de chamadas. A notificacao e o unico feedback imediato de que o app
 * esta funcionando, e tambem a forma de flagrar um falso positivo a tempo de
 * retornar a ligacao.
 */
object Notifier {

    private const val CHANNEL_ID = "screened_calls"

    /**
     * Uma notificacao por chamada, usando o instante como id: chamadas
     * consecutivas nao se sobrepoem.
     */
    private const val ID_BASE = 2_000

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_screened_calls),
            // LOW: aparece na barra sem som nem pop-up. Uma notificacao barulhenta
            // sobre uma chamada que acabou de ser silenciada anularia o objetivo.
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_screened_calls_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun notifyScreenedCall(context: Context, entry: CallLogStore.Entry) {
        if (!canNotify(context)) return
        ensureChannel(context)

        val title = when (entry.outcome) {
            CallLogStore.Outcome.SILENCED -> context.getString(R.string.notification_silenced)
            CallLogStore.Outcome.REJECTED -> context.getString(R.string.notification_rejected)
            CallLogStore.Outcome.ALLOWED -> return
        }

        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = android.app.Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_call_mute)
            .setContentTitle(title)
            .setContentText(entry.canonicalNumber.ifEmpty { entry.rawNumber })
            .setSubText(entry.reason)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(entry.timestamp)
            .build()

        context.getSystemService(NotificationManager::class.java)
            ?.notify(ID_BASE + (entry.timestamp % 1_000).toInt(), notification)
    }

    /** POST_NOTIFICATIONS so e exigida a partir do Android 13. */
    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
}
