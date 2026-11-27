package com.callblockerapp.contacts

import android.content.Context
import android.provider.ContactsContract
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Quando o indice da agenda e reconstruido.
 *
 * Tres gatilhos, em ordem de importancia:
 *
 *  1. **Mudanca na agenda** ([armContactsChangeTrigger]): o WorkManager observa o
 *     ContentProvider de contatos e acorda o app quando alguem e adicionado ou
 *     editado. E o gatilho que importa -- um contato salvo agora precisa estar no
 *     indice antes da proxima ligacao dele. Um gatilho desse tipo e consumido ao
 *     disparar, entao o Worker se rearma ao terminar.
 *
 *  2. **Periodico** ([schedulePeriodicRefresh]): a cada [REFRESH_INTERVAL_HOURS]
 *     horas. Rede de seguranca para sincronizacoes de conta que nao notificam o
 *     provider e para o caso de o observador ter sido perdido.
 *
 *  3. **Sob demanda** ([requestImmediateRefresh]): abertura do app, boot, e o
 *     botao de atualizar na tela de configuracao.
 */
object IndexScheduler {

    private const val REFRESH_INTERVAL_HOURS = 6L

    /** Janela de agrupamento: varias edicoes seguidas na agenda viram uma varredura. */
    private const val CHANGE_BATCH_DELAY_SECONDS = 30L

    /** Teto de espera depois da primeira mudanca, mesmo que as edicoes continuem. */
    private const val CHANGE_MAX_DELAY_SECONDS = 120L

    private const val WORK_PERIODIC = "${ContactsIndexWorker.NAME}-periodic"
    private const val WORK_TRIGGER = "${ContactsIndexWorker.NAME}-on-change"
    private const val WORK_IMMEDIATE = "${ContactsIndexWorker.NAME}-now"

    /** Instala todos os gatilhos. Idempotente -- pode ser chamado a cada abertura. */
    fun ensureScheduled(context: Context) {
        schedulePeriodicRefresh(context)
        armContactsChangeTrigger(context)
    }

    fun schedulePeriodicRefresh(context: Context) {
        val request = PeriodicWorkRequestBuilder<ContactsIndexWorker>(
            REFRESH_INTERVAL_HOURS,
            TimeUnit.HOURS,
        ).build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_PERIODIC,
            // KEEP para nao reiniciar o contador do periodo a cada abertura do app.
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * Rearma a observacao do provider de contatos.
     *
     * Gatilhos por content URI so existem em trabalho pontual e sao consumidos no
     * disparo, por isso o [ContactsIndexWorker] chama este metodo ao final de cada
     * execucao. REPLACE e proposital: se ja ha um armado, ele e o antigo.
     */
    fun armContactsChangeTrigger(context: Context) {
        val constraints = Constraints.Builder()
            .addContentUriTrigger(ContactsContract.Contacts.CONTENT_URI, true)
            .setTriggerContentUpdateDelay(CHANGE_BATCH_DELAY_SECONDS, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(CHANGE_MAX_DELAY_SECONDS, TimeUnit.SECONDS)
            .build()

        val request = OneTimeWorkRequestBuilder<ContactsIndexWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork(WORK_TRIGGER, ExistingWorkPolicy.REPLACE, request)
    }

    /** Varredura agora. KEEP evita empilhar varias se o usuario insistir no botao. */
    fun requestImmediateRefresh(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_IMMEDIATE,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ContactsIndexWorker>().build(),
        )
    }

    /**
     * Varredura obrigatoria depois de uma mudanca que invalida o indice atual
     * (o DDD, por exemplo).
     *
     * KEEP nao serve aqui: se ja houver uma varredura rodando, ela leu a
     * configuracao antiga, e descartar o pedido novo deixaria o indice errado
     * ate o proximo gatilho. APPEND_OR_REPLACE enfileira esta para depois da
     * que esta rodando -- e a trava em [ContactsIndexer.rebuild] garante que as
     * de outros gatilhos tambem nao gravem por cima dela.
     */
    fun requestRefreshAfterChange(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_IMMEDIATE,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<ContactsIndexWorker>().build(),
        )
    }
}
