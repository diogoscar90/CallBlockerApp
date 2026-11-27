package com.callblockerapp.bridge

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import com.callblockerapp.contacts.ContactsIndexer
import com.callblockerapp.contacts.IndexScheduler
import com.callblockerapp.data.AppSettings
import com.callblockerapp.data.CallLogStore
import com.callblockerapp.data.ContactIndex
import com.callblockerapp.notify.Notifier
import com.callblockerapp.phone.PhoneNumberKeys
import com.callblockerapp.screening.CallBlockerScreeningService
import com.callblockerapp.screening.CallRejectionScheduler
import com.callblockerapp.screening.ScreeningPolicy
import com.facebook.react.bridge.ActivityEventListener
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.WritableMap
import java.util.concurrent.Executors

/**
 * Superficie do nucleo nativo para a interface em React Native.
 *
 * A divisao e deliberada: toda a decisao e a persistencia ficam em Kotlin, e o
 * React Native cuida so da tela de configuracao. O motivo e que o
 * `CallScreeningService` roda com o app fechado, acordado pelo sistema no
 * instante da chamada -- nao ha JavaScript rodando nesse momento, e subir o
 * runtime so para decidir custaria mais tempo do que o framework concede.
 *
 * Este modulo entao nao implementa regra nenhuma: le e escreve configuracao,
 * dispara varreduras e expoe o historico.
 */
class CallBlockerModule(reactContext: ReactApplicationContext) :
    ReactContextBaseJavaModule(reactContext) {

    /** Varredura da agenda e I/O de disco nunca na thread do JS. */
    private val worker = Executors.newSingleThreadExecutor()

    private var pendingRolePromise: Promise? = null

    private val activityListener: ActivityEventListener = object : BaseActivityEventListener() {
        override fun onActivityResult(
            activity: Activity,
            requestCode: Int,
            resultCode: Int,
            data: Intent?,
        ) {
            if (requestCode != REQUEST_SCREENING_ROLE) return
            val promise = pendingRolePromise ?: return
            pendingRolePromise = null
            promise.resolve(resultCode == Activity.RESULT_OK)
        }
    }

    init {
        reactContext.addActivityEventListener(activityListener)
    }

    override fun getName() = NAME

    override fun invalidate() {
        reactApplicationContext.removeActivityEventListener(activityListener)
        worker.shutdown()
        super.invalidate()
    }

    // --- Estado -----------------------------------------------------------

    /** Tudo que a tela precisa para se desenhar, numa chamada so. */
    @ReactMethod
    fun getStatus(promise: Promise) = onWorker(promise) {
        val context = reactApplicationContext
        val settings = AppSettings(context)
        val index = ContactIndex(context)

        Arguments.createMap().apply {
            putBoolean("hasScreeningRole", CallBlockerScreeningService.hasScreeningRole(context))
            putBoolean("hasContactsPermission", ContactsIndexer.hasPermission(context))
            putBoolean("canEndCalls", CallRejectionScheduler.canEndCalls(context))
            putInt("indexedNumbers", index.contactNumberCount)
            putInt("indexedKeys", index.size)
            putDouble("lastIndexedAt", index.lastIndexedAt.toDouble())
            putString("effectiveAreaCode", settings.effectiveAreaCode)
            putString("inferredAreaCode", settings.inferredAreaCode)
            putMap("settings", settingsToMap(settings))
        }
    }

    @ReactMethod
    fun getSettings(promise: Promise) = onWorker(promise) {
        settingsToMap(AppSettings(reactApplicationContext))
    }

    /**
     * Grava apenas as chaves presentes em [patch]; o resto fica como esta.
     * Devolve a configuracao resultante, ja normalizada pelos limites do
     * [AppSettings] (o atraso e truncado, o DDD fica com dois digitos).
     */
    @ReactMethod
    fun updateSettings(patch: ReadableMap, promise: Promise) = onWorker(promise) {
        val settings = AppSettings(reactApplicationContext)

        if (patch.hasKey("enabled")) settings.enabled = patch.getBoolean("enabled")
        if (patch.hasKey("action")) {
            settings.action = AppSettings.Action.from(patch.getString("action"))
        }
        if (patch.hasKey("rejectDelaySeconds")) {
            settings.rejectDelaySeconds = patch.getInt("rejectDelaySeconds")
        }
        if (patch.hasKey("areaCodeOverride")) {
            settings.areaCodeOverride = patch.getString("areaCodeOverride").orEmpty()
            // O DDD muda como os numeros sem DDD sao completados, dos dois lados
            // da comparacao. O indice inteiro precisa ser refeito.
            IndexScheduler.requestRefreshAfterChange(reactApplicationContext)
        }
        if (patch.hasKey("blockAnonymous")) settings.blockAnonymous = patch.getBoolean("blockAnonymous")
        if (patch.hasKey("allowShortNumbers")) {
            settings.allowShortNumbers = patch.getBoolean("allowShortNumbers")
        }
        if (patch.hasKey("usePhoneLookupFallback")) {
            settings.usePhoneLookupFallback = patch.getBoolean("usePhoneLookupFallback")
        }
        if (patch.hasKey("notifyOnAction")) settings.notifyOnAction = patch.getBoolean("notifyOnAction")

        settingsToMap(settings)
    }

    // --- Role de filtragem de chamadas -------------------------------------

    /**
     * Abre o dialogo do sistema que concede `ROLE_CALL_SCREENING`.
     *
     * Sem essa role o sistema nunca chama o servico de screening -- e o unico
     * passo que o usuario precisa dar obrigatoriamente. Resolve com `true` se
     * concedida.
     */
    @ReactMethod
    fun requestScreeningRole(promise: Promise) {
        val activity = reactApplicationContext.currentActivity
        if (activity == null) {
            promise.reject(E_NO_ACTIVITY, "Nenhuma tela em primeiro plano para abrir o dialogo")
            return
        }

        val roles = reactApplicationContext.getSystemService(RoleManager::class.java)
        if (roles == null || !roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            promise.reject(E_ROLE_UNAVAILABLE, "Este aparelho nao oferece filtragem de chamadas")
            return
        }
        if (roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
            promise.resolve(true)
            return
        }

        pendingRolePromise?.reject(E_CANCELLED, "Substituido por um novo pedido")
        pendingRolePromise = promise
        activity.startActivityForResult(
            roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING),
            REQUEST_SCREENING_ROLE,
        )
    }

    // --- Indice da agenda ---------------------------------------------------

    /** Reconstroi o indice agora e devolve o resultado da varredura. */
    @ReactMethod
    fun refreshIndex(promise: Promise) = onWorker(promise) {
        when (val result = ContactsIndexer.rebuild(reactApplicationContext)) {
            is ContactsIndexer.Result.Success -> Arguments.createMap().apply {
                putBoolean("ok", true)
                putInt("numbers", result.numberCount)
                putInt("keys", result.keyCount)
                putString("areaCode", result.areaCode)
            }

            ContactsIndexer.Result.PermissionDenied ->
                throw IllegalStateException("Permissao de acesso aos contatos nao concedida")

            is ContactsIndexer.Result.Failed -> throw result.error
        }
    }

    /** (Re)instala os gatilhos automaticos de indexacao. Chamado na abertura do app. */
    @ReactMethod
    fun ensureScheduled(promise: Promise) = onWorker(promise) {
        Notifier.ensureChannel(reactApplicationContext)
        IndexScheduler.ensureScheduled(reactApplicationContext)
        IndexScheduler.requestImmediateRefresh(reactApplicationContext)
        true
    }

    // --- Diagnostico --------------------------------------------------------

    /**
     * Mostra como um numero seria interpretado e o que aconteceria com ele.
     *
     * Existe para o usuario conferir um caso concreto sem precisar receber a
     * ligacao -- principalmente para checar se um contato da agenda esta mesmo
     * sendo reconhecido.
     */
    @ReactMethod
    fun inspectNumber(rawNumber: String, promise: Promise) = onWorker(promise) {
        val context = reactApplicationContext
        val snapshot = ScreeningPolicy.Snapshot.of(
            AppSettings(context),
            contactsAvailable = ContactsIndexer.isAvailable(context),
        )
        val parsed = PhoneNumberKeys.parse(rawNumber, snapshot.areaCode)
        val keys = PhoneNumberKeys.keysFor(parsed)
        val known = ContactIndex(context).containsAny(keys)
        val decision = ScreeningPolicy.decide(parsed, known, snapshot)

        Arguments.createMap().apply {
            putString("input", rawNumber)
            putString("canonical", parsed.e164)
            putString("kind", parsed.kind.name)
            putString("areaCode", parsed.areaCode)
            putBoolean("isKnown", known)
            putString("reason", decision.reason)
            putString(
                "outcome",
                when (decision) {
                    is ScreeningPolicy.Decision.Allow -> "ALLOWED"
                    is ScreeningPolicy.Decision.Silence -> "SILENCED"
                    is ScreeningPolicy.Decision.Reject -> "REJECTED"
                },
            )
            putInt(
                "rejectDelaySeconds",
                (decision as? ScreeningPolicy.Decision.Reject)?.delaySeconds ?: 0,
            )
            putArray("keys", Arguments.fromList(keys.toList()))
        }
    }

    @ReactMethod
    fun getHistory(limit: Int, promise: Promise) = onWorker(promise) {
        val entries = CallLogStore(reactApplicationContext).recent(limit)
        Arguments.createArray().apply {
            entries.forEach { entry ->
                pushMap(
                    Arguments.createMap().apply {
                        putDouble("timestamp", entry.timestamp.toDouble())
                        putString("rawNumber", entry.rawNumber)
                        putString("canonicalNumber", entry.canonicalNumber)
                        putString("outcome", entry.outcome.name)
                        putString("reason", entry.reason)
                    },
                )
            }
        }
    }

    @ReactMethod
    fun clearHistory(promise: Promise) = onWorker(promise) {
        CallLogStore(reactApplicationContext).clear()
        true
    }

    // --- Infra --------------------------------------------------------------

    private fun settingsToMap(settings: AppSettings): WritableMap = Arguments.createMap().apply {
        putBoolean("enabled", settings.enabled)
        putString("action", settings.action.name)
        putInt("rejectDelaySeconds", settings.rejectDelaySeconds)
        putString("areaCodeOverride", settings.areaCodeOverride)
        putBoolean("blockAnonymous", settings.blockAnonymous)
        putBoolean("allowShortNumbers", settings.allowShortNumbers)
        putBoolean("usePhoneLookupFallback", settings.usePhoneLookupFallback)
        putBoolean("notifyOnAction", settings.notifyOnAction)
    }

    /** Executa [block] fora da thread do JS e resolve a promise com o retorno. */
    private fun onWorker(promise: Promise, block: () -> Any?) {
        worker.execute {
            try {
                promise.resolve(block())
            } catch (error: Throwable) {
                promise.reject(E_FAILED, error.message, error)
            }
        }
    }

    companion object {
        const val NAME = "CallBlocker"

        private const val REQUEST_SCREENING_ROLE = 7301

        private const val E_FAILED = "E_CALL_BLOCKER"
        private const val E_NO_ACTIVITY = "E_NO_ACTIVITY"
        private const val E_ROLE_UNAVAILABLE = "E_ROLE_UNAVAILABLE"
        private const val E_CANCELLED = "E_CANCELLED"
    }
}
