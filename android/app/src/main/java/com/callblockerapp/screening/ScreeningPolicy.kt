package com.callblockerapp.screening

import com.callblockerapp.data.AppSettings
import com.callblockerapp.phone.PhoneNumberKeys

/**
 * A regra de decisao, isolada de qualquer API do Android para poder ser testada
 * na JVM. [CallBlockerScreeningService] cuida apenas de colher as entradas e
 * executar a saida.
 *
 * O padrao e [Decision.Silence]: a chamada continua existindo, aparece na tela e
 * vai para o registro de chamadas, so nao toca nem vibra. Recusar e opcional e
 * fica por conta de [AppSettings.action].
 *
 * Toda duvida resolve a favor de deixar tocar. Um numero desconhecido que toca e
 * um incomodo; um numero conhecido silenciado e uma ligacao perdida.
 */
object ScreeningPolicy {

    sealed interface Decision {
        /** Motivo em pt-BR, exibido no historico. */
        val reason: String

        data class Allow(override val reason: String) : Decision

        data class Silence(override val reason: String) : Decision

        data class Reject(val delaySeconds: Int, override val reason: String) : Decision
    }

    /**
     * @param parsed numero ja normalizado.
     * @param isKnown se o numero foi encontrado na agenda.
     */
    fun decide(
        parsed: PhoneNumberKeys.ParsedNumber,
        isKnown: Boolean,
        settings: Snapshot,
    ): Decision {
        if (!settings.enabled) return Decision.Allow("bloqueio desligado")
        if (isKnown) return Decision.Allow("numero esta na agenda")

        return when (parsed.kind) {
            PhoneNumberKeys.Kind.ANONYMOUS ->
                if (settings.blockAnonymous) apply(settings, "chamador sem identificacao")
                else Decision.Allow("chamador sem identificacao, permitido nas configuracoes")

            PhoneNumberKeys.Kind.SHORT ->
                if (settings.allowShortNumbers) Decision.Allow("numero curto de servico")
                else applyToUnknown(settings, "numero curto fora da agenda")

            PhoneNumberKeys.Kind.NORMAL -> applyToUnknown(settings, "numero fora da agenda")
        }
    }

    /**
     * "Nao achei na agenda" so significa "desconhecido" se a agenda pode ser
     * consultada. Sem permissao, ou antes da primeira varredura, todo numero
     * daria negativo -- e silenciar tudo, familia inclusive, e o pior erro
     * possivel. Chamador oculto nao passa por aqui: ele nunca depende da agenda.
     */
    private fun applyToUnknown(settings: Snapshot, reason: String): Decision =
        if (settings.contactsAvailable) apply(settings, reason)
        else Decision.Allow("agenda indisponivel; sem como saber se e conhecido")

    private fun apply(settings: Snapshot, reason: String): Decision = when (settings.action) {
        AppSettings.Action.SILENCE -> Decision.Silence(reason)
        AppSettings.Action.REJECT -> Decision.Reject(settings.rejectDelaySeconds, reason)
    }

    /**
     * Copia imutavel da configuracao, lida de uma vez so no inicio do screening.
     *
     * Ler cada campo direto do SharedPreferences durante a decisao abriria espaco
     * para o usuario alterar uma opcao no meio e a chamada ser avaliada com
     * metade da configuracao antiga.
     */
    data class Snapshot(
        val enabled: Boolean,
        val action: AppSettings.Action,
        val rejectDelaySeconds: Int,
        val blockAnonymous: Boolean,
        val allowShortNumbers: Boolean,
        val usePhoneLookupFallback: Boolean,
        val notifyOnAction: Boolean,
        val areaCode: String,
        /**
         * Se a agenda pode ser consultada: ha READ_CONTACTS e o indice ja foi
         * montado ao menos uma vez. Falso faz a politica deixar tocar.
         */
        val contactsAvailable: Boolean,
    ) {
        companion object {
            fun of(settings: AppSettings, contactsAvailable: Boolean) = Snapshot(
                enabled = settings.enabled,
                action = settings.action,
                rejectDelaySeconds = settings.rejectDelaySeconds,
                blockAnonymous = settings.blockAnonymous,
                allowShortNumbers = settings.allowShortNumbers,
                usePhoneLookupFallback = settings.usePhoneLookupFallback,
                notifyOnAction = settings.notifyOnAction,
                areaCode = settings.effectiveAreaCode,
                contactsAvailable = contactsAvailable,
            )
        }
    }
}
