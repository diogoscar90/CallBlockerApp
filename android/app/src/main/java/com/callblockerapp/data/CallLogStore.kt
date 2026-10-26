package com.callblockerapp.data

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Historico do que o app fez com cada chamada recebida.
 *
 * Existe para auditoria: a unica forma de o usuario perceber um falso positivo
 * (um conhecido que foi silenciado por engano) e conseguir ver a decisao e o
 * motivo dela. Guarda tambem as chamadas liberadas, senao so se enxerga metade
 * da historia.
 *
 * Mantem no maximo [MAX_ENTRIES] registros, os mais recentes primeiro, em um
 * unico JSON dentro de [android.content.SharedPreferences]. E um log curto de
 * uso humano, nao uma base de dados.
 */
class CallLogStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    enum class Outcome {
        /** Tocou em silencio. */
        SILENCED,

        /** Recusada. */
        REJECTED,

        /** Tocou normalmente. */
        ALLOWED,
    }

    data class Entry(
        val timestamp: Long,
        val rawNumber: String,
        val canonicalNumber: String,
        val outcome: Outcome,
        /** Texto curto em pt-BR explicando por que a decisao foi essa. */
        val reason: String,
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put(F_TIMESTAMP, timestamp)
            .put(F_RAW, rawNumber)
            .put(F_CANONICAL, canonicalNumber)
            .put(F_OUTCOME, outcome.name)
            .put(F_REASON, reason)

        companion object {
            fun fromJson(json: JSONObject) = Entry(
                timestamp = json.optLong(F_TIMESTAMP),
                rawNumber = json.optString(F_RAW),
                canonicalNumber = json.optString(F_CANONICAL),
                outcome = runCatching { Outcome.valueOf(json.optString(F_OUTCOME)) }
                    .getOrDefault(Outcome.ALLOWED),
                reason = json.optString(F_REASON),
            )
        }
    }

    fun append(entry: Entry) {
        val entries = read()
        entries.add(0, entry)
        while (entries.size > MAX_ENTRIES) entries.removeAt(entries.lastIndex)
        write(entries)
    }

    /**
     * Corrige o desfecho de uma entrada ja registrada.
     *
     * Serve a recusa com atraso: a chamada e registrada como silenciada assim
     * que a decisao e tomada (para nao perder o registro se o processo morrer
     * durante a espera) e vira recusada quando o encerramento acontece de fato.
     * Sem isso a mesma chamada apareceria duas vezes no historico.
     */
    fun updateOutcome(timestamp: Long, outcome: Outcome, reason: String) {
        val entries = read()
        val index = entries.indexOfFirst { it.timestamp == timestamp }
        if (index < 0) return
        entries[index] = entries[index].copy(outcome = outcome, reason = reason)
        write(entries)
    }

    fun recent(limit: Int = MAX_ENTRIES): List<Entry> = read().take(limit.coerceAtLeast(0))

    fun clear() = prefs.edit().remove(KEY_ENTRIES).apply()

    private fun read(): MutableList<Entry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return mutableListOf()
        return runCatching {
            val array = JSONArray(raw)
            MutableList(array.length()) { Entry.fromJson(array.getJSONObject(it)) }
        }.getOrElse {
            Log.w(TAG, "historico ilegivel, descartando", it)
            mutableListOf()
        }
    }

    private fun write(entries: List<Entry>) {
        val array = JSONArray().apply { entries.forEach { put(it.toJson()) } }
        prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    companion object {
        const val MAX_ENTRIES = 200

        private const val TAG = "CallLogStore"
        private const val FILE = "call_blocker_history"
        private const val KEY_ENTRIES = "entries"

        private const val F_TIMESTAMP = "timestamp"
        private const val F_RAW = "raw"
        private const val F_CANONICAL = "canonical"
        private const val F_OUTCOME = "outcome"
        private const val F_REASON = "reason"
    }
}
