package com.callblockerapp.contacts

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * Reconstroi o indice da agenda em background.
 *
 * Enfileirado por [IndexScheduler] de tres formas: quando o Android avisa que a
 * agenda mudou, periodicamente como rede de seguranca, e sob demanda.
 */
class ContactsIndexWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val result = ContactsIndexer.rebuild(applicationContext)

        // Um disparo por mudanca na agenda vale uma vez so; o observador precisa
        // ser rearmado depois de cada execucao.
        IndexScheduler.armContactsChangeTrigger(applicationContext)

        return when (result) {
            is ContactsIndexer.Result.Success -> Result.success()

            // Sem permissao nao adianta repetir: o retry so acontece quando o
            // usuario conceder READ_CONTACTS, e ai o app reagenda na hora.
            ContactsIndexer.Result.PermissionDenied -> Result.success()

            is ContactsIndexer.Result.Failed -> Result.retry()
        }
    }

    companion object {
        const val NAME = "contacts-index"
    }
}
