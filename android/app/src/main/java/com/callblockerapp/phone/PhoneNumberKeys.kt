package com.callblockerapp.phone

/**
 * Normalizacao de numeros de telefone e geracao das chaves usadas no indice da agenda.
 *
 * O problema: a mesma linha chega da operadora em formatos diferentes. Para
 * (11) 95625-0535 ja foram observados, entre outros:
 *
 *   (11) 95625-0535      +55 (11) 95625-0535     011956250535
 *   11956250535          +5511956250535          01511956250535
 *   956250535            95625-0535              005511956250535
 *
 * A estrategia tem duas metades:
 *
 *  1. [parse] reduz qualquer uma dessas formas a um [ParsedNumber] canonico
 *     (pais + DDD + assinante) usando regex. Pontuacao, prefixo internacional
 *     ("+" / "00"), zero de selecao de operadora e codigo de prestadora (CSP)
 *     sao descascados nessa etapa.
 *
 *  2. [keysFor] expande o numero canonico nas poucas grafias que a
 *     canonicalizacao sozinha nao consegue unificar, porque sao ambiguidades
 *     reais e nao diferencas de formatacao -- essencialmente o nono digito do
 *     celular brasileiro. O conjunto resultante vai para um HashSet, entao a
 *     consulta na hora da chamada e O(1).
 *
 * As chaves sao geradas pela MESMA funcao nos dois lados (ao indexar a agenda e
 * ao receber a chamada). Basta existir intersecao entre os dois conjuntos para
 * considerar o numero conhecido. Comparar conjuntos em vez de uma unica forma
 * canonica e o que permite casar um contato salvo sem o nono digito com uma
 * chamada que chega com ele.
 */
object PhoneNumberKeys {

    /** DDI assumido quando o numero chega sem prefixo internacional. */
    const val DEFAULT_COUNTRY_CODE = "55"

    /** Tudo que nao for digito ou "+" e descartado: espaco, parenteses, hifen, ponto, NBSP... */
    private val NON_DIALABLE = Regex("[^0-9+]")

    /** Rotulos de identificacao de chamador suprimida, em pt-BR e en. */
    private val ANONYMOUS_LABELS = setOf(
        "anonymous", "anonimo", "private", "privado", "restricted", "restrito",
        "unknown", "desconhecido", "unavailable", "indisponivel", "blocked", "bloqueado",
    )

    /**
     * Assinante brasileiro valido: celular de 9 digitos (sempre iniciado em 9) ou
     * numero de 8 digitos (fixo na faixa 2-5, celular antigo na faixa 6-9).
     *
     * A segunda posicao do celular de 9 digitos nao e restrita a faixa 6-9: essa
     * faixa so vale para os numeros que foram *migrados* do formato de 8 digitos.
     * Blocos abertos depois da migracao usam qualquer digito (95625-0535, p.ex.).
     */
    private const val SUBSCRIBER = "(?:9\\d{8}|[2-9]\\d{7})"

    /** DDD brasileiro: dois digitos, nenhum deles zero -- nao existe DDD terminado em 0. */
    private const val AREA = "[1-9][1-9]"

    /** Numero nacional brasileiro completo: DDD + assinante. */
    private val BR_NATIONAL = Regex("^($AREA)($SUBSCRIBER)$")

    /** Assinante brasileiro isolado, sem DDD. */
    private val BR_SUBSCRIBER = Regex("^$SUBSCRIBER$")

    /** 0 + DDD + assinante: zero de selecao de operadora sem CSP. Ex.: 011956250535. */
    private val TRUNK_PREFIX = Regex("^0($AREA$SUBSCRIBER)$")

    /** 0 + CSP(2) + DDD + assinante. Ex.: 015 11 95625 0535 (CSP 15 = Vivo). */
    private val CARRIER_SELECTION_PREFIX = Regex("^0\\d{2}($AREA$SUBSCRIBER)$")

    /** Celular de 9 digitos, capturando a grafia antiga de 8. */
    private val BR_MOBILE_9 = Regex("^9([6-9]\\d{7})$")

    /** Celular na grafia antiga de 8 digitos. Fixo (faixa 2-5) nao entra aqui. */
    private val BR_MOBILE_8 = Regex("^[6-9]\\d{7}$")

    /**
     * Resultado da normalizacao.
     *
     * @param countryCode DDI sem "+". Vazio quando o numero nao pode ser atribuido a um pais.
     * @param areaCode    DDD. Vazio quando o numero chegou sem DDD e nao havia um DDD padrao.
     * @param subscriber  numero do assinante, so digitos.
     * @param kind        como o numero deve ser tratado pela politica de bloqueio.
     */
    data class ParsedNumber(
        val countryCode: String,
        val areaCode: String,
        val subscriber: String,
        val kind: Kind,
    ) {
        /** Forma E.164 quando ha dados suficientes; caso contrario a melhor forma disponivel. */
        val e164: String
            get() = when {
                countryCode.isNotEmpty() -> "+$countryCode$areaCode$subscriber"
                else -> subscriber
            }
    }

    enum class Kind {
        /** Numero completo e utilizavel para comparacao. */
        NORMAL,

        /** Numero curto (190, 1052, 3003...): servicos e operadoras, nao telemarketing comum. */
        SHORT,

        /** Chamador oculto: a operadora nao entregou numero algum. */
        ANONYMOUS,
    }

    /**
     * Reduz [raw] a sua forma canonica.
     *
     * @param defaultAreaCode DDD do proprio aparelho, usado quando a chamada ou o
     *   contato vem sem DDD (a operadora costuma omitir o DDD em chamada local).
     *   Pode ser vazio: nesse caso o numero so casa com outro tambem sem DDD.
     */
    fun parse(raw: String?, defaultAreaCode: String = ""): ParsedNumber {
        if (raw.isNullOrBlank()) return ANONYMOUS
        if (raw.trim().lowercase() in ANONYMOUS_LABELS) return ANONYMOUS

        // "+" so tem significado na primeira posicao; o resto da pontuacao cai fora.
        val cleaned = NON_DIALABLE.replace(raw, "")
        val hadPlus = cleaned.startsWith("+")
        var digits = cleaned.replace("+", "")
        if (digits.isEmpty()) return ANONYMOUS

        // Prefixo internacional discado (00 no Brasil) equivale ao "+".
        var international = hadPlus
        if (!international && digits.startsWith("00") && digits.length > 10) {
            international = true
            digits = digits.substring(2)
        }

        if (!international) {
            // Zero de selecao de operadora, com ou sem CSP. Os dois padroes nao se
            // sobrepoem em comprimento (12 digitos sem CSP, 13-14 com), entao a
            // ordem do teste e indiferente -- fica a mais especifica primeiro.
            val stripped = CARRIER_SELECTION_PREFIX.matchEntire(digits)?.groupValues?.get(1)
                ?: TRUNK_PREFIX.matchEntire(digits)?.groupValues?.get(1)
            if (stripped != null) digits = stripped
        }

        // Nacional sem DDI. Testado antes do strip de "55" porque DDD 55 existe
        // (Santa Maria/RS) e um numero de 10-11 digitos iniciado em 55 e dele.
        asBrazilian(digits)?.let { return it }

        // DDI 55 presente, com ou sem "+". Agendas frequentemente guardam
        // 5511956250535 sem o "+", e essa forma precisa casar com +5511956250535.
        if (digits.startsWith(DEFAULT_COUNTRY_CODE)) {
            asBrazilian(digits.substring(DEFAULT_COUNTRY_CODE.length))?.let { return it }
        }

        // Assinante solto: a operadora omitiu o DDD por ser chamada local, entao o
        // DDD do proprio aparelho e a suposicao correta.
        if (BR_SUBSCRIBER.matches(digits)) {
            return ParsedNumber(DEFAULT_COUNTRY_CODE, defaultAreaCode, digits, Kind.NORMAL)
        }

        // Numero estrangeiro ou fora do plano de numeracao brasileiro. Nao temos
        // como decompor em DDI/DDD sem uma base de planos de numeracao, entao fica
        // opaco: a comparacao continua exata, so nao gera variantes. Chegar aqui
        // com ou sem "+" produz a mesma chave, que e o que importa.
        if (digits.length >= 10) {
            return ParsedNumber(countryCode = "", areaCode = "", subscriber = digits, kind = Kind.NORMAL)
        }

        return ParsedNumber(countryCode = "", areaCode = "", subscriber = digits, kind = Kind.SHORT)
    }

    /** Interpreta [digits] como numero nacional brasileiro, ou null se nao for um. */
    private fun asBrazilian(digits: String): ParsedNumber? =
        BR_NATIONAL.matchEntire(digits)?.let {
            ParsedNumber(DEFAULT_COUNTRY_CODE, it.groupValues[1], it.groupValues[2], Kind.NORMAL)
        }

    /**
     * Conjunto de chaves de indice para [raw].
     *
     * Chamada tanto ao montar o indice da agenda quanto ao receber a chamada; se os
     * dois conjuntos se cruzam, e a mesma linha. Retorna vazio para chamador oculto,
     * que nao pode ser comparado com nada.
     */
    fun keysFor(raw: String?, defaultAreaCode: String = ""): Set<String> =
        keysFor(parse(raw, defaultAreaCode))

    /** Sobrecarga para quando o numero ja foi normalizado, evitando reparse. */
    fun keysFor(parsed: ParsedNumber): Set<String> {
        if (parsed.kind == Kind.ANONYMOUS) return emptySet()

        val prefix = parsed.countryCode + parsed.areaCode
        return subscriberForms(parsed).mapTo(LinkedHashSet(2)) { prefix + it }
    }

    /**
     * Grafias equivalentes do numero do assinante.
     *
     * Unico caso real no Brasil: a migracao para o nono digito. Uma agenda antiga
     * guarda 5625-0535 enquanto a operadora entrega 95625-0535 -- e a mesma linha.
     * Fixo (faixa 2-5) nao tem essa ambiguidade e nao gera variante.
     */
    private fun subscriberForms(parsed: ParsedNumber): Set<String> {
        val subscriber = parsed.subscriber
        if (parsed.countryCode != DEFAULT_COUNTRY_CODE) return setOf(subscriber)

        BR_MOBILE_9.matchEntire(subscriber)?.let { return setOf(subscriber, it.groupValues[1]) }
        if (BR_MOBILE_8.matches(subscriber)) return setOf(subscriber, "9$subscriber")
        return setOf(subscriber)
    }

    private val ANONYMOUS = ParsedNumber("", "", "", Kind.ANONYMOUS)
}
