package com.callblockerapp.screening

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log

/**
 * Encerra a chamada depois de alguns segundos de toque silencioso.
 *
 * Por que nao usar a propria resposta do screening: o `CallScreeningService`
 * aceita uma unica resposta e o framework a espera de imediato -- segurar a
 * resposta por N segundos nao deixa o telefone em silencio nesse intervalo, ele
 * simplesmente toca normal ate respondermos, e passado o prazo o sistema assume
 * que o app travou. Entao a resposta sai na hora pedindo silencio, e o
 * encerramento vem depois, por fora.
 *
 * Mecanismo: um [Handler] no processo do app, protegido por um `PARTIAL_WAKE_LOCK`
 * curto. Nao e [android.app.AlarmManager] porque alarmes exatos exigem permissao
 * especial desde o Android 12 e a janela aqui e de poucos segundos; nao e um
 * foreground service porque os tipos de servico ligados a telefonia sao
 * reservados ao discador padrao. O processo acabou de ser acordado pelo sistema
 * para fazer o screening e ha uma chamada tocando, entao ele nao e candidato a
 * ser morto nesse intervalo -- o wake lock cobre a sobra.
 *
 * Esse arranjo e o motivo de [android.app.Service] e o teto de
 * [com.callblockerapp.data.AppSettings.MAX_REJECT_DELAY_SECONDS] existirem: quanto
 * maior a espera, menor a garantia.
 */
object CallRejectionScheduler {

    private const val TAG = "CallRejection"
    private const val WAKE_LOCK_TAG = "CallBlockerApp:reject"

    /** Folga do wake lock sobre o atraso pedido, para cobrir o proprio encerramento. */
    private const val WAKE_LOCK_SLACK_MS = 5_000L

    private val handler = Handler(Looper.getMainLooper())

    /**
     * Agenda o encerramento da chamada.
     *
     * @param delaySeconds segundos de toque silencioso antes de recusar; 0 recusa
     *   no proximo ciclo do looper.
     * @param onRejected chamado apos o encerramento efetivo, para registro no
     *   historico. Nao e chamado se a chamada ja tiver terminado antes do prazo.
     */
    fun scheduleEndCall(context: Context, delaySeconds: Int, onRejected: () -> Unit) {
        val appContext = context.applicationContext
        val delayMs = delaySeconds.coerceAtLeast(0) * 1_000L

        val wakeLock = appContext.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            ?.apply { acquire(delayMs + WAKE_LOCK_SLACK_MS) }

        handler.postDelayed({
            try {
                if (endCall(appContext)) onRejected()
            } finally {
                // `acquire(timeout)` ja garante a liberacao, mas soltar aqui evita
                // segurar a CPU pela folga inteira quando terminamos antes.
                if (wakeLock?.isHeld == true) runCatching { wakeLock.release() }
            }
        }, delayMs)
    }

    /**
     * Encerra a chamada se ela ainda estiver tocando.
     *
     * A verificacao de estado e o que impede o caso pior: o usuario atende dentro
     * da janela de espera e o app derruba uma chamada que ele quis atender.
     *
     * @return true se a chamada foi efetivamente encerrada por nos.
     */
    private fun endCall(context: Context): Boolean {
        if (!canEndCalls(context)) {
            Log.w(TAG, "sem ANSWER_PHONE_CALLS; a chamada segue tocando em silencio")
            return false
        }

        if (callState(context) != TelephonyManager.CALL_STATE_RINGING) {
            Log.i(TAG, "chamada ja nao esta tocando (atendida ou desligada); nada a fazer")
            return false
        }

        val telecom = context.getSystemService(TelecomManager::class.java) ?: return false
        return try {
            // Depreciado na API 29 em favor do InCallService, que so o discador
            // padrao pode implementar. Para um app de screening este continua
            // sendo o unico caminho, e segue funcional.
            @Suppress("DEPRECATION")
            telecom.endCall().also { ended ->
                if (!ended) Log.w(TAG, "endCall recusado pelo sistema")
            }
        } catch (error: SecurityException) {
            Log.e(TAG, "endCall negado", error)
            false
        }
    }

    /** Encerrar chamada exige ANSWER_PHONE_CALLS para quem nao e o discador padrao. */
    fun canEndCalls(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED

    private fun callState(context: Context): Int {
        val telephony = context.getSystemService(TelephonyManager::class.java)
            ?: return TelephonyManager.CALL_STATE_IDLE

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephony.callStateForSubscription
            } else {
                @Suppress("DEPRECATION")
                telephony.callState
            }
        } catch (error: SecurityException) {
            // Sem READ_PHONE_STATE nao da para confirmar o estado. Nao encerrar e
            // o lado seguro: pior um telemarketing tocando em silencio do que uma
            // chamada atendida sendo derrubada.
            Log.e(TAG, "sem permissao para ler o estado da chamada", error)
            TelephonyManager.CALL_STATE_IDLE
        }
    }
}
