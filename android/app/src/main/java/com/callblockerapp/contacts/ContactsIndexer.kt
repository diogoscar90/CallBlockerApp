package com.callblockerapp.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.Log
import com.callblockerapp.data.AppSettings
import com.callblockerapp.data.ContactIndex
import com.callblockerapp.phone.PhoneNumberKeys

/**
 * Le a agenda e reconstroi o [ContactIndex].
 *
 * Roda fora do caminho critico -- em Worker, na abertura do app ou no boot --
 * justamente para que a decisao durante a chamada seja so uma consulta a um
 * HashSet. Ler alguns milhares de linhas do ContactsContract leva centenas de
 * milissegundos; nao daria para fazer isso com o telefone tocando.
 *
 * A varredura e feita em duas passadas sobre os numeros ja carregados: a
 * primeira descobre qual DDD predomina na agenda, a segunda gera as chaves
 * usando esse DDD para completar os contatos salvos sem ele. Sem isso, um
 * contato gravado como "95625-0535" nao casaria com a mesma linha chegando como
 * "+5511956250535".
 */
object ContactsIndexer {

    private const val TAG = "ContactsIndexer"

    /** Resultado de uma varredura. */
    sealed interface Result {
        data class Success(val numberCount: Int, val keyCount: Int, val areaCode: String) : Result

        /** Sem READ_CONTACTS: o indice anterior e preservado. */
        data object PermissionDenied : Result

        data class Failed(val error: Throwable) : Result
    }

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * A agenda pode ser usada para decidir: ha permissao e o indice ja foi
     * montado ao menos uma vez. Sem isso, "nao esta no indice" nao quer dizer
     * "desconhecido" -- ver [com.callblockerapp.screening.ScreeningPolicy].
     */
    fun isAvailable(context: Context): Boolean =
        hasPermission(context) && ContactIndex(context).lastIndexedAt > 0

    /**
     * Varre a agenda e substitui o indice.
     *
     * Serializado: varios gatilhos (periodico, mudanca na agenda, sob demanda,
     * botao da tela) podem disparar ao mesmo tempo, e o DDD e lido no inicio de
     * cada varredura. Sem a trava, uma varredura que comecou antes de o usuario
     * trocar o DDD poderia terminar depois da que ja usa o novo e gravar por
     * cima um indice montado com o DDD antigo.
     *
     * @param now epoch em milissegundos a registrar como horario da varredura.
     */
    @Synchronized
    fun rebuild(context: Context, now: Long = System.currentTimeMillis()): Result {
        if (!hasPermission(context)) {
            Log.w(TAG, "READ_CONTACTS ausente; indice mantido como estava")
            return Result.PermissionDenied
        }

        val settings = AppSettings(context)

        return try {
            val rawNumbers = readAllNumbers(context)

            // Passada 1: o DDD mais frequente entre os contatos que tem um.
            // So vale quando o usuario nao fixou um DDD na tela de configuracao.
            if (settings.areaCodeOverride.isEmpty()) {
                inferAreaCode(rawNumbers)?.let { settings.inferredAreaCode = it }
            }
            val areaCode = settings.effectiveAreaCode

            // Passada 2: as chaves propriamente ditas.
            val keys = HashSet<String>(rawNumbers.size * 2)
            var numberCount = 0
            for (raw in rawNumbers) {
                val generated = PhoneNumberKeys.keysFor(raw, areaCode)
                if (generated.isEmpty()) continue
                numberCount++
                keys += generated
            }

            // Indice vazio com agenda vazia e legitimo; indice vazio por erro de
            // leitura nao e, e o catch abaixo cobre esse caso preservando o antigo.
            ContactIndex(context).replace(keys, numberCount, now)
            Log.i(TAG, "indice reconstruido: $numberCount numeros -> ${keys.size} chaves (DDD $areaCode)")
            Result.Success(numberCount, keys.size, areaCode)
        } catch (error: Exception) {
            Log.e(TAG, "falha ao varrer a agenda; indice anterior preservado", error)
            Result.Failed(error)
        }
    }

    private fun readAllNumbers(context: Context): List<String> {
        val numbers = ArrayList<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            null,
            null,
            null,
        ).use { cursor ->
            checkNotNull(cursor) { "ContentResolver devolveu cursor nulo para a agenda" }
            val numberColumn =
                cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                cursor.getString(numberColumn)?.let(numbers::add)
            }
        }
        return numbers
    }

    /** DDD mais frequente entre os numeros que trazem um, ou null se nenhum trouxer. */
    private fun inferAreaCode(rawNumbers: List<String>): String? = rawNumbers
        .asSequence()
        .map { PhoneNumberKeys.parse(it).areaCode }
        .filter { it.isNotEmpty() }
        .groupingBy { it }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key
}
