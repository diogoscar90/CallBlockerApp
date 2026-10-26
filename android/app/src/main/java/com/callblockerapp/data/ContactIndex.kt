package com.callblockerapp.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log

/**
 * O HashSet de chaves da agenda, persistido.
 *
 * Esta e a estrutura que torna a decisao O(1) no momento da chamada: a varredura
 * da agenda acontece fora do caminho critico (ver `contacts/ContactsIndexer`) e
 * deixa aqui um conjunto plano de strings. Quando o telefone toca, o
 * CallScreeningService so precisa gerar as chaves do numero que chegou e testar
 * pertinencia.
 *
 * Armazenamento em [SharedPreferences] com um unico `StringSet`:
 *
 *  - O arquivo e carregado inteiro na primeira leitura, o que aqui e vantagem --
 *    nao ha consulta parcial a fazer, queremos o conjunto todo em memoria.
 *  - Uma agenda tipica (algumas centenas a poucos milhares de numeros, ~2 chaves
 *    por numero) resulta em alguns milhares de strings: parse na casa de dezenas
 *    de milissegundos, dentro do orcamento do screening.
 *  - Acima de ~50 mil chaves isso passa a pesar e vale trocar por SQLite com
 *    indice na coluna da chave. [SIZE_WARNING_THRESHOLD] registra um aviso
 *    quando esse ponto se aproxima.
 *
 * O conjunto tambem fica em cache estatico: o processo costuma sobreviver entre
 * chamadas, e nesse caso nem o arquivo e tocado.
 */
class ContactIndex(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences
        get() = appContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Chaves atuais, carregando do disco apenas uma vez por processo. */
    val keys: Set<String>
        get() = cached ?: synchronized(LOCK) {
            cached ?: prefs.getStringSet(KEY_ENTRIES, emptySet()).orEmpty().also { cached = it }
        }

    val size: Int get() = keys.size

    /** Epoch em milissegundos da ultima varredura bem-sucedida; 0 se nunca houve. */
    val lastIndexedAt: Long get() = prefs.getLong(KEY_INDEXED_AT, 0L)

    /** Quantidade de numeros (nao de chaves) lidos da agenda na ultima varredura. */
    val contactNumberCount: Int get() = prefs.getInt(KEY_NUMBER_COUNT, 0)

    /** True se alguma chave de [candidateKeys] estiver na agenda. */
    fun containsAny(candidateKeys: Set<String>): Boolean {
        if (candidateKeys.isEmpty()) return false
        val current = keys
        return candidateKeys.any { it in current }
    }

    /**
     * Substitui o indice inteiro.
     *
     * A escrita e sincrona ([SharedPreferences.Editor.commit]) de proposito: quem
     * chama e um Worker em background que precisa saber se o dado chegou ao disco
     * antes de reportar sucesso.
     */
    fun replace(newKeys: Set<String>, numberCount: Int, indexedAt: Long) {
        if (newKeys.size >= SIZE_WARNING_THRESHOLD) {
            Log.w(TAG, "indice com ${newKeys.size} chaves; considere migrar para SQLite")
        }
        val ok = prefs.edit()
            .putStringSet(KEY_ENTRIES, newKeys)
            .putInt(KEY_NUMBER_COUNT, numberCount)
            .putLong(KEY_INDEXED_AT, indexedAt)
            .commit()

        if (ok) {
            synchronized(LOCK) { cached = newKeys }
        } else {
            Log.e(TAG, "falha ao gravar o indice; mantendo o anterior")
        }
    }

    fun clear() {
        prefs.edit().clear().commit()
        synchronized(LOCK) { cached = null }
    }

    companion object {
        private const val TAG = "ContactIndex"
        private const val FILE = "call_blocker_contact_index"
        private const val KEY_ENTRIES = "entries"
        private const val KEY_INDEXED_AT = "indexed_at"
        private const val KEY_NUMBER_COUNT = "number_count"

        private const val SIZE_WARNING_THRESHOLD = 50_000

        private val LOCK = Any()

        @Volatile
        private var cached: Set<String>? = null
    }
}
