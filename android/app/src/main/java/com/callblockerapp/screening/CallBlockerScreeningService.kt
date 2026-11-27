package com.callblockerapp.screening

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import com.callblockerapp.contacts.ContactsIndexer
import com.callblockerapp.data.AppSettings
import com.callblockerapp.data.CallLogStore
import com.callblockerapp.data.ContactIndex
import com.callblockerapp.notify.Notifier
import com.callblockerapp.phone.PhoneNumberKeys

/**
 * Decide o que fazer com cada chamada recebida.
 *
 * Este e o unico mecanismo com que um app comum consegue silenciar uma chamada
 * no Android moderno. A abordagem antiga -- ouvir o broadcast `PHONE_STATE` e
 * derrubar a linha via `ITelephony` por reflexao -- nao silencia nada e deixou
 * de funcionar; o `CallScreeningService` substitui as duas coisas e e o caminho
 * suportado desde o Android 10.
 *
 * O servico so e chamado se o app detiver a role `ROLE_CALL_SCREENING`, que o
 * usuario concede uma vez na tela de configuracao. Sem ela o sistema nunca
 * instancia esta classe.
 *
 * Restricao de tempo: o framework espera a resposta e assume travamento se ela
 * demorar. Por isso a parte cara -- varrer a agenda -- acontece antes, em
 * background, e aqui so ha consulta a um HashSet ja pronto.
 */
class CallBlockerScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        // Chamadas que nos mesmos originamos nao interessam.
        if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val settings = ScreeningPolicy.Snapshot.of(
            AppSettings(this),
            contactsAvailable = ContactsIndexer.isAvailable(this),
        )
        val rawNumber = extractNumber(callDetails)

        val parsed = if (isPresentationRestricted(callDetails)) {
            // A operadora sinalizou identificacao suprimida. Isso e mais confiavel
            // que inspecionar o texto do numero, que nesses casos pode vir vazio
            // ou com um rotulo qualquer.
            PhoneNumberKeys.ParsedNumber("", "", "", PhoneNumberKeys.Kind.ANONYMOUS)
        } else {
            PhoneNumberKeys.parse(rawNumber, settings.areaCode)
        }

        val known = isKnown(parsed, rawNumber, settings)
        val decision = ScreeningPolicy.decide(parsed, known, settings)

        Log.i(TAG, "chamada de '$rawNumber' -> ${parsed.e164}: $decision")
        respond(callDetails, decision, parsed, rawNumber, settings)
    }

    /**
     * Responde ao framework e dispara o efeito colateral correspondente.
     *
     * A resposta sempre sai imediatamente, inclusive no caso de recusa adiada:
     * ela pede silencio agora e o encerramento vem depois, por
     * [CallRejectionScheduler].
     */
    private fun respond(
        callDetails: Call.Details,
        decision: ScreeningPolicy.Decision,
        parsed: PhoneNumberKeys.ParsedNumber,
        rawNumber: String,
        settings: ScreeningPolicy.Snapshot,
    ) {
        when (decision) {
            is ScreeningPolicy.Decision.Allow -> {
                respondToCall(callDetails, CallResponse.Builder().build())
                record(CallLogStore.Outcome.ALLOWED, parsed, rawNumber, decision.reason, settings)
            }

            is ScreeningPolicy.Decision.Silence -> {
                respondToCall(callDetails, silenceResponse())
                record(CallLogStore.Outcome.SILENCED, parsed, rawNumber, decision.reason, settings)
            }

            is ScreeningPolicy.Decision.Reject -> {
                if (decision.delaySeconds <= 0) {
                    respondToCall(callDetails, rejectResponse())
                    record(CallLogStore.Outcome.REJECTED, parsed, rawNumber, decision.reason, settings)
                    return
                }

                // Deixa tocar em silencio pelo tempo pedido e so entao derruba.
                respondToCall(callDetails, silenceResponse())

                // Registrada como silenciada desde ja: e o que de fato acontece
                // agora, e se o processo nao sobreviver a espera o historico
                // continua contando a verdade. A entrada e corrigida -- nao
                // duplicada -- se o encerramento acontecer. A notificacao fica
                // para o desfecho, para nao anunciar "silenciada" e em seguida
                // derrubar a chamada.
                val pending = record(
                    CallLogStore.Outcome.SILENCED,
                    parsed,
                    rawNumber,
                    "${decision.reason}; recusa prevista em ${decision.delaySeconds}s",
                    settings,
                    notify = false,
                )

                val appContext = applicationContext
                CallRejectionScheduler.scheduleEndCall(appContext, decision.delaySeconds) {
                    val rejected = pending.copy(
                        outcome = CallLogStore.Outcome.REJECTED,
                        reason = "${decision.reason}; recusada apos ${decision.delaySeconds}s",
                    )
                    CallLogStore(appContext)
                        .updateOutcome(pending.timestamp, rejected.outcome, rejected.reason)
                    if (settings.notifyOnAction) Notifier.notifyScreenedCall(appContext, rejected)
                }
            }
        }
    }

    /**
     * Toca em silencio: sem som e sem vibracao, mas a chamada existe, aparece na
     * tela e pode ser atendida.
     *
     * `setSkipCallLog` e `setSkipNotification` ficam em false de proposito -- o
     * usuario tem que conseguir ver depois quem ligou.
     */
    private fun silenceResponse(): CallResponse = CallResponse.Builder()
        .setSilenceCall(true)
        .setDisallowCall(false)
        .setRejectCall(false)
        .setSkipCallLog(false)
        .setSkipNotification(false)
        .build()

    /** Recusa imediata: para quem liga soa como linha ocupada ou caixa postal. */
    private fun rejectResponse(): CallResponse = CallResponse.Builder()
        .setDisallowCall(true)
        .setRejectCall(true)
        .setSkipCallLog(false)
        .setSkipNotification(true)
        .build()

    /**
     * O numero esta na agenda?
     *
     * Caminho rapido: intersecao com o [ContactIndex], O(1).
     *
     * Caminho de seguranca: se o indice nao reconheceu e o usuario deixou a opcao
     * ligada, consulta o `PhoneLookup` do proprio Android -- a mesma busca que o
     * discador usa para exibir o nome do contato. Se o sistema mostraria o nome
     * na tela, silenciar seria incoerente. Cobre tambem a janela em que a agenda
     * mudou e o indice ainda nao foi reconstruido.
     */
    private fun isKnown(
        parsed: PhoneNumberKeys.ParsedNumber,
        rawNumber: String,
        settings: ScreeningPolicy.Snapshot,
    ): Boolean {
        if (parsed.kind == PhoneNumberKeys.Kind.ANONYMOUS) return false

        if (ContactIndex(this).containsAny(PhoneNumberKeys.keysFor(parsed))) return true

        return settings.usePhoneLookupFallback && phoneLookupFinds(rawNumber)
    }

    private fun phoneLookupFinds(rawNumber: String): Boolean {
        if (rawNumber.isBlank()) return false
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(rawNumber),
        )
        return try {
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)
                .use { cursor -> cursor != null && cursor.moveToFirst() }
        } catch (error: Exception) {
            Log.w(TAG, "PhoneLookup falhou para '$rawNumber'", error)
            false
        }
    }

    /** Grava a decisao no historico e devolve a entrada criada. */
    private fun record(
        outcome: CallLogStore.Outcome,
        parsed: PhoneNumberKeys.ParsedNumber,
        rawNumber: String,
        reason: String,
        settings: ScreeningPolicy.Snapshot,
        notify: Boolean = true,
    ): CallLogStore.Entry {
        val entry = CallLogStore.Entry(
            timestamp = System.currentTimeMillis(),
            rawNumber = rawNumber,
            canonicalNumber = parsed.e164,
            outcome = outcome,
            reason = reason,
        )
        CallLogStore(this).append(entry)

        if (notify && settings.notifyOnAction && outcome != CallLogStore.Outcome.ALLOWED) {
            Notifier.notifyScreenedCall(this, entry)
        }
        return entry
    }

    /** Extrai o numero do `tel:` da chamada, ja decodificado. */
    private fun extractNumber(callDetails: Call.Details): String {
        val handle = callDetails.handle ?: return ""
        return Uri.decode(handle.schemeSpecificPart).orEmpty().trim()
    }

    private fun isPresentationRestricted(callDetails: Call.Details): Boolean =
        callDetails.handlePresentation != android.telecom.TelecomManager.PRESENTATION_ALLOWED

    companion object {
        private const val TAG = "CallScreening"

        /** True se o usuario ja concedeu a role que permite filtrar chamadas. */
        fun hasScreeningRole(context: Context): Boolean {
            val roles = context.getSystemService(RoleManager::class.java) ?: return false
            return roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
                roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
        }
    }
}
