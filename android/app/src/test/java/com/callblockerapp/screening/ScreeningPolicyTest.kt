package com.callblockerapp.screening

import com.callblockerapp.data.AppSettings
import com.callblockerapp.phone.PhoneNumberKeys
import com.callblockerapp.screening.ScreeningPolicy.Decision
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A regra de decisao. O caso que mais importa aqui e o de "na duvida, deixa
 * tocar": sem agenda consultavel, nenhum numero pode ser tratado como
 * desconhecido.
 */
class ScreeningPolicyTest {

    private val snapshot = ScreeningPolicy.Snapshot(
        enabled = true,
        action = AppSettings.Action.SILENCE,
        rejectDelaySeconds = 2,
        blockAnonymous = true,
        allowShortNumbers = true,
        usePhoneLookupFallback = true,
        notifyOnAction = true,
        areaCode = "11",
        contactsAvailable = true,
    )

    private val unknownMobile = PhoneNumberKeys.parse("+5511956250535", "11")
    private val anonymous = PhoneNumberKeys.parse(null, "11")
    private val short = PhoneNumberKeys.parse("190", "11")

    private fun decide(
        parsed: PhoneNumberKeys.ParsedNumber = unknownMobile,
        known: Boolean = false,
        settings: ScreeningPolicy.Snapshot = snapshot,
    ) = ScreeningPolicy.decide(parsed, known, settings)

    @Test
    fun `desconhecido e silenciado`() {
        assertTrue(decide() is Decision.Silence)
    }

    @Test
    fun `desconhecido e recusado no modo recusar`() {
        val decision = decide(settings = snapshot.copy(action = AppSettings.Action.REJECT))
        assertTrue(decision is Decision.Reject && decision.delaySeconds == 2)
    }

    @Test
    fun `conhecido sempre toca`() {
        assertTrue(decide(known = true) is Decision.Allow)
    }

    @Test
    fun `bloqueio desligado deixa tudo tocar`() {
        assertTrue(decide(settings = snapshot.copy(enabled = false)) is Decision.Allow)
        assertTrue(decide(anonymous, settings = snapshot.copy(enabled = false)) is Decision.Allow)
    }

    @Test
    fun `sem agenda consultavel o desconhecido toca`() {
        val noContacts = snapshot.copy(contactsAvailable = false)
        assertTrue(decide(settings = noContacts) is Decision.Allow)
        assertTrue(
            decide(settings = noContacts.copy(action = AppSettings.Action.REJECT)) is Decision.Allow,
        )
    }

    @Test
    fun `sem agenda consultavel o numero curto toca mesmo com a opcao desligada`() {
        val settings = snapshot.copy(contactsAvailable = false, allowShortNumbers = false)
        assertTrue(decide(short, settings = settings) is Decision.Allow)
    }

    @Test
    fun `chamador oculto nao depende da agenda`() {
        // Oculto nunca casaria com a agenda mesmo com ela disponivel; a opcao
        // dele vale do mesmo jeito com ou sem permissao.
        val noContacts = snapshot.copy(contactsAvailable = false)
        assertTrue(decide(anonymous, settings = noContacts) is Decision.Silence)
        assertTrue(
            decide(anonymous, settings = noContacts.copy(blockAnonymous = false)) is Decision.Allow,
        )
    }

    @Test
    fun `numero curto toca por padrao e e filtrado com a opcao desligada`() {
        assertTrue(decide(short) is Decision.Allow)
        assertTrue(decide(short, settings = snapshot.copy(allowShortNumbers = false)) is Decision.Silence)
    }
}
