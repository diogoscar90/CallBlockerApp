package com.callblockerapp.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.callblockerapp.contacts.IndexScheduler

/**
 * Reinstala os gatilhos de indexacao depois de um reinicio.
 *
 * O WorkManager restaura sozinho o trabalho periodico, mas a observacao do
 * provider de contatos precisa ser rearmada, e uma varredura logo no boot cobre
 * mudancas feitas na agenda com o aparelho desligado (sincronizacao de conta,
 * restauracao de backup).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        IndexScheduler.ensureScheduled(context)
        IndexScheduler.requestImmediateRefresh(context)
    }
}
