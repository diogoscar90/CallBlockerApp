package com.callblockerapp.phone

import com.callblockerapp.phone.PhoneNumberKeys.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O indice so funciona se as grafias de uma mesma linha convergirem. Estes testes
 * sao a especificacao executavel disso: cada grupo abaixo deve produzir conjuntos
 * de chaves que se cruzam, e grupos diferentes nunca devem se cruzar.
 */
class PhoneNumberKeysTest {

    private val areaCode = "11"

    private fun keys(raw: String) = PhoneNumberKeys.keysFor(raw, areaCode)

    private fun assertMatches(a: String, b: String) {
        assertTrue(
            "esperado casar: '$a' ${keys(a)} x '$b' ${keys(b)}",
            keys(a).intersect(keys(b)).isNotEmpty(),
        )
    }

    private fun assertDoesNotMatch(a: String, b: String) {
        assertTrue(
            "nao deveria casar: '$a' ${keys(a)} x '$b' ${keys(b)}",
            keys(a).intersect(keys(b)).isEmpty(),
        )
    }

    /** As formas que as operadoras entregam para a mesma linha (11) 95625-0535. */
    private val sameMobile = listOf(
        "(11) 95625-0535",
        "11956250535",
        "11 95625 0535",
        "+55 (11) 95625-0535",
        "+5511956250535",
        "5511956250535",
        "011956250535",
        "01511956250535",
        "0 11 95625-0535",
        "005511956250535",
        "+55 11 9.5625.0535",
        " +55 (11) 95625-0535 ",
    )

    @Test
    fun `todas as grafias da mesma linha convergem`() {
        for (form in sameMobile) {
            assertMatches(sameMobile.first(), form)
        }
    }

    @Test
    fun `grafias da mesma linha produzem a mesma chave canonica`() {
        val canonical = sameMobile.map { PhoneNumberKeys.parse(it, areaCode).e164 }.toSet()
        assertEquals(setOf("+5511956250535"), canonical)
    }

    @Test
    fun `numero local sem DDD assume o DDD do aparelho`() {
        assertMatches("956250535", "+5511956250535")
        assertMatches("95625-0535", "(11) 95625-0535")
    }

    @Test
    fun `numero local sem DDD nao casa com outro DDD`() {
        assertEquals(
            emptySet<String>(),
            PhoneNumberKeys.keysFor("956250535", "21")
                .intersect(PhoneNumberKeys.keysFor("+5511956250535", "21")),
        )
    }

    @Test
    fun `nono digito casa com a grafia antiga de oito digitos`() {
        assertMatches("(11) 98765-4321", "(11) 8765-4321")
        assertMatches("+5511987654321", "1187654321")
        assertMatches("987654321", "87654321")
    }

    @Test
    fun `celular alocado apos a migracao nao gera variante de oito digitos`() {
        // 95625-0535 nunca existiu como 5625-0535: a faixa 2-5 na segunda posicao
        // e posterior a migracao do nono digito.
        assertEquals(setOf("5511956250535"), keys("(11) 95625-0535"))
    }

    @Test
    fun `fixo nao gera variante de nono digito`() {
        assertEquals(setOf("551134567890"), keys("(11) 3456-7890"))
        assertDoesNotMatch("(11) 3456-7890", "(11) 93456-7890")
    }

    @Test
    fun `DDDs diferentes nao casam`() {
        assertDoesNotMatch("(11) 95625-0535", "(21) 95625-0535")
        assertDoesNotMatch("+5511956250535", "+5521956250535")
    }

    @Test
    fun `assinantes diferentes no mesmo DDD nao casam`() {
        assertDoesNotMatch("(11) 95625-0535", "(11) 95625-0536")
    }

    @Test
    fun `DDD 55 nao e confundido com o DDI 55`() {
        // Santa Maria/RS. 55 3220-1234 e nacional, nao "+5 5 3220...".
        val parsed = PhoneNumberKeys.parse("(55) 3220-1234", areaCode)
        assertEquals("55", parsed.areaCode)
        assertEquals("32201234", parsed.subscriber)
        assertEquals("+555532201234", parsed.e164)
    }

    @Test
    fun `DDI 55 explicito sobre DDD 55`() {
        assertMatches("+5555999887766", "5599988-7766")
        assertEquals("+5555999887766", PhoneNumberKeys.parse("+55 (55) 99988-7766", areaCode).e164)
    }

    @Test
    fun `numero estrangeiro casa consigo mesmo com e sem mais`() {
        assertMatches("+1 212 555 1234", "+12125551234")
        assertMatches("+12125551234", "12125551234")
        assertDoesNotMatch("+12125551234", "+12125551235")
    }

    @Test
    fun `chamador oculto nao gera chave`() {
        for (raw in listOf(null, "", "   ", "Anonymous", "restrito", "DESCONHECIDO")) {
            assertEquals(Kind.ANONYMOUS, PhoneNumberKeys.parse(raw, areaCode).kind)
            assertTrue(PhoneNumberKeys.keysFor(raw, areaCode).isEmpty())
        }
    }

    @Test
    fun `numero curto e classificado como servico`() {
        for (raw in listOf("190", "1052", "4004", "100")) {
            assertEquals(raw, Kind.SHORT, PhoneNumberKeys.parse(raw, areaCode).kind)
        }
    }

    @Test
    fun `numero normal nao e classificado como curto`() {
        for (raw in sameMobile) {
            assertEquals(raw, Kind.NORMAL, PhoneNumberKeys.parse(raw, areaCode).kind)
        }
    }

    @Test
    fun `sem DDD do aparelho o numero solto so casa com outro solto`() {
        val solto = PhoneNumberKeys.keysFor("95625-0535", defaultAreaCode = "")
        assertEquals(setOf("55956250535"), solto)
        assertTrue(solto.intersect(PhoneNumberKeys.keysFor("956250535", "")).isNotEmpty())
        assertFalse(solto.intersect(PhoneNumberKeys.keysFor("+5511956250535", "")).isNotEmpty())
    }

    @Test
    fun `ramal colado no numero nao e confundido com a linha`() {
        // 11 3456-7890 ramal 22 vira 1134567890 22 -> 12 digitos, fora do plano BR.
        // Deve ficar opaco em vez de virar outro numero nacional valido.
        assertDoesNotMatch("113456789022", "(11) 3456-7890")
    }

    @Test
    fun `geracao de chaves e estavel entre chamadas`() {
        assertEquals(keys("(11) 95625-0535"), keys("+55 11 95625-0535"))
    }
}
