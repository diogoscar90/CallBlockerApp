package com.callblockerapp.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Configuracao do bloqueio.
 *
 * Vive em [SharedPreferences] porque precisa ser legivel pelo
 * CallScreeningService, que o sistema instancia num processo possivelmente frio,
 * sem React Native carregado e com poucos segundos para responder.
 */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** O que fazer com uma chamada de numero fora da agenda. */
    enum class Action {
        /** Padrao: a chamada continua, mas sem toque e sem vibracao. */
        SILENCE,

        /** Recusa a chamada, opcionalmente depois de [rejectDelaySeconds]. */
        REJECT;

        companion object {
            fun from(value: String?) = entries.firstOrNull { it.name.equals(value, true) } ?: SILENCE
        }
    }

    /** Bloqueio ligado. Desligado, o app responde "pode tocar" para tudo. */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var action: Action
        get() = Action.from(prefs.getString(KEY_ACTION, null))
        set(value) = prefs.edit().putString(KEY_ACTION, value.name).apply()

    /**
     * Segundos de toque silencioso antes de recusar, quando [action] e [Action.REJECT].
     *
     * 0 recusa de imediato. O teto de [MAX_REJECT_DELAY_SECONDS] existe porque a
     * recusa adiada depende do processo continuar vivo durante a chamada.
     */
    var rejectDelaySeconds: Int
        get() = prefs.getInt(KEY_REJECT_DELAY, DEFAULT_REJECT_DELAY_SECONDS)
            .coerceIn(0, MAX_REJECT_DELAY_SECONDS)
        set(value) = prefs.edit()
            .putInt(KEY_REJECT_DELAY, value.coerceIn(0, MAX_REJECT_DELAY_SECONDS))
            .apply()

    /**
     * DDD informado manualmente pelo usuario. Vazio significa "automatico" e
     * entrega a decisao para [inferredAreaCode].
     */
    var areaCodeOverride: String
        // Filtrado tambem na leitura: versoes anteriores gravavam qualquer coisa
        // (um "1" solto, p.ex.), e um DDD invalido quebra toda comparacao de
        // numero sem DDD em silencio.
        get() = prefs.getString(KEY_AREA_OVERRIDE, "").orEmpty().takeIf { isValidAreaCode(it) }.orEmpty()
        set(value) {
            val digits = value.filter(Char::isDigit)
            require(digits.isEmpty() || isValidAreaCode(digits)) {
                "DDD invalido: \"$value\". Use dois digitos de 1 a 9, ou deixe vazio para automatico."
            }
            prefs.edit().putString(KEY_AREA_OVERRIDE, digits).apply()
        }

    /**
     * DDD deduzido da agenda: o mais frequente entre os contatos que tem DDD
     * explicito. Escrito pelo indexador.
     *
     * Deduzir da agenda em vez de ler a linha do chip e deliberado: obter o
     * proprio numero exige READ_PHONE_NUMBERS e, mesmo com a permissao, boa parte
     * das operadoras nao grava o numero no SIM -- `getLine1Number` volta vazio. A
     * agenda, que ja precisamos ler, da a mesma resposta na pratica.
     */
    var inferredAreaCode: String
        get() = prefs.getString(KEY_AREA_INFERRED, "").orEmpty()
        set(value) = prefs.edit()
            .putString(KEY_AREA_INFERRED, value.filter(Char::isDigit).take(2))
            .apply()

    /**
     * DDD efetivamente usado para completar numeros que chegam sem DDD.
     * Vazio significa "desconhecido": nesse caso um numero sem DDD so casa com um
     * contato tambem salvo sem DDD.
     */
    val effectiveAreaCode: String
        get() = areaCodeOverride.ifEmpty { inferredAreaCode }

    /** Aplicar a acao tambem quando a operadora nao entrega numero algum. */
    var blockAnonymous: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_ANONYMOUS, true)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_ANONYMOUS, value).apply()

    /**
     * Deixar numeros curtos (190, 1052, 3003-...) tocarem normalmente mesmo fora
     * da agenda. Telemarketing nao usa numeracao curta; servicos usam.
     */
    var allowShortNumbers: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_SHORT, true)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_SHORT, value).apply()

    /**
     * Antes de agir, confirmar contra o PhoneLookup do proprio Android. E a mesma
     * busca que o discador usa para mostrar o nome do contato na tela: se o
     * sistema reconhece o numero, silenciar seria contra-intuitivo. Custa uma
     * consulta ao ContentProvider, e so acontece quando o indice ja deu negativo.
     */
    var usePhoneLookupFallback: Boolean
        get() = prefs.getBoolean(KEY_PHONE_LOOKUP, true)
        set(value) = prefs.edit().putBoolean(KEY_PHONE_LOOKUP, value).apply()

    /** Notificar a cada chamada silenciada ou recusada. */
    var notifyOnAction: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY, true)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFY, value).apply()

    companion object {
        /** Mesmo criterio de [com.callblockerapp.phone.PhoneNumberKeys]: nenhum DDD tem zero. */
        private val AREA_CODE = Regex("^[1-9][1-9]$")

        fun isValidAreaCode(value: String) = AREA_CODE.matches(value)

        const val DEFAULT_REJECT_DELAY_SECONDS = 2
        const val MAX_REJECT_DELAY_SECONDS = 60

        private const val FILE = "call_blocker_settings"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ACTION = "action"
        private const val KEY_REJECT_DELAY = "reject_delay_seconds"
        private const val KEY_AREA_OVERRIDE = "area_code_override"
        private const val KEY_AREA_INFERRED = "area_code_inferred"
        private const val KEY_BLOCK_ANONYMOUS = "block_anonymous"
        private const val KEY_ALLOW_SHORT = "allow_short_numbers"
        private const val KEY_PHONE_LOOKUP = "use_phone_lookup_fallback"
        private const val KEY_NOTIFY = "notify_on_action"
    }
}
