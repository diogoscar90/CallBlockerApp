# Decisões de projeto

Por que o app é do jeito que é. Cada seção registra o problema, a alternativa
descartada e o custo da escolha.

---

## 1. `CallScreeningService` em vez de ouvir `PHONE_STATE`

**Problema.** O esqueleto original tinha um `BroadcastReceiver` escutando
`TelephonyManager.EXTRA_STATE_RINGING`, com um comentário admitindo que em
versões antigas do Android "era possível encerrar a chamada".

Esse caminho não serve, por dois motivos independentes:

- Um broadcast é uma **notificação**, não uma decisão. Quando ele chega, o
  telefone já está tocando. Não há como silenciar nada por ali.
- Derrubar a chamada exigia chamar `ITelephony.endCall()` por reflexão numa API
  interna. Isso foi fechado e não funciona mais.

**Escolha.** `CallScreeningService` (API 29, Android 10). É a interface que o
Android oferece para um app decidir o destino de uma chamada **antes** de ela
tocar. A resposta é um `CallResponse`, e é ali que mora exatamente o
comportamento pedido:

```kotlin
CallResponse.Builder().setSilenceCall(true)   // toca em silêncio
CallResponse.Builder().setDisallowCall(true).setRejectCall(true)  // recusa
```

**Custo.** `minSdk` sobe de 24 para **29**. Não há meio-termo: abaixo do Android
10 não existe API para silenciar uma chamada, então suportar versões antigas
significaria entregar um app que não faz o que promete.

**Consequência operacional.** O serviço só é chamado se o app detiver a role
`ROLE_CALL_SCREENING`, concedida uma vez pelo usuário. O Android permite **um
único** app de filtragem por vez — conceder a este tira a role de outro.

---

## 2. Silenciar é o padrão; recusar é opcional

`AppSettings.action` começa em `SILENCE`. A chamada continua existindo: aparece
na tela, pode ser atendida e vai para o registro de chamadas. Só não toca nem
vibra.

`setSkipCallLog(false)` e `setSkipNotification(false)` são deliberados. Esconder
a chamada do registro economizaria um toque de incômodo e custaria a
possibilidade de descobrir, no dia seguinte, que a escola do filho ligou de um
número novo.

---

## 3. Recusa com atraso: por que não é só responder depois

**O que não funciona.** Segurar a resposta do screening por N segundos e então
responder `setDisallowCall(true)`. Durante a espera o telefone toca
**normalmente** — o silêncio só vale a partir da resposta —, e o framework
assume travamento se a resposta demorar.

**O que o app faz.** Responde na hora pedindo silêncio e agenda o encerramento
por fora, via `TelecomManager.endCall()`.

**Por que um `Handler` com `WakeLock`, e não outra coisa:**

| Alternativa | Por que não |
|---|---|
| `AlarmManager.setExact` | Exige `SCHEDULE_EXACT_ALARM` desde o Android 12, para uma janela de poucos segundos |
| Foreground service | Os tipos de serviço ligados a telefonia são reservados ao discador padrão |
| `Handler` + `PARTIAL_WAKE_LOCK` | ✅ O processo acabou de ser acordado pelo sistema e há uma chamada tocando — ele não é candidato a morrer nesse intervalo |

**Guarda contra o pior caso.** Antes de encerrar, o app confere o estado da
linha. Se o usuário atendeu dentro da janela de espera, a chamada **não** é
derrubada. Sem essa verificação, o app derrubaria ligações que o usuário quis
atender.

**Limites.** Atraso padrão **2s**, teto de **60s**. O teto existe porque a
garantia de que o processo sobrevive decresce com o tempo. Atraso `0` usa
`setDisallowCall` direto, sem depender de nada disso.

`TelecomManager.endCall()` está marcado como deprecated desde a API 29, em favor
do `InCallService` — que só o discador padrão pode implementar. Para um app de
screening, continua sendo o único caminho, e segue funcional.

---

## 4. Normalização de números

O pedido original: *"várias operadoras mandam a ligação de várias formas"*.

Para a mesma linha `(11) 95625-0535`:

```
(11) 95625-0535      +55 (11) 95625-0535     011956250535
11956250535          +5511956250535          01511956250535
956250535            95625-0535              005511956250535
```

### 4.1. Um regex só não resolve — e por quê

A primeira ideia seria um regex que aceitasse todas as formas. Isso casaria as
grafias, mas não responde à pergunta que importa: *estas duas strings são a
mesma linha?* Um regex permissivo o bastante para aceitar todas as formas acima
também aceita números diferentes.

O que o app faz é **canonicalizar**: regex para descascar, e comparação sobre o
resultado.

```
entrada → remove tudo que não é dígito ou '+'
        → descasca prefixo internacional ('+' ou '00')
        → descasca zero de seleção de operadora e CSP  (0, 015, ...)
        → decompõe em (DDI, DDD, assinante)
        → forma canônica
```

Os regex que fazem o trabalho estão em
[`PhoneNumberKeys.kt`](android/app/src/main/java/com/callblockerapp/phone/PhoneNumberKeys.kt):

```kotlin
SUBSCRIBER = "(?:9\\d{8}|[2-9]\\d{7})"   // 9 dígitos (celular) ou 8 (fixo/celular antigo)
AREA       = "[1-9][1-9]"                 // nenhum DDD brasileiro termina em 0
TRUNK_PREFIX            = "^0($AREA$SUBSCRIBER)$"        // 011956250535
CARRIER_SELECTION_PREFIX = "^0\\d{2}($AREA$SUBSCRIBER)$" // 01511956250535
```

As 12 grafias testadas convergem todas para `+5511956250535`.

### 4.2. Dois detalhes do plano de numeração brasileiro

**`AREA = [1-9][1-9]`** — não existe DDD terminado em 0. Restringir aqui evita
interpretar um número estrangeiro como nacional.

**O segundo dígito do celular não é restrito.** A faixa 6-9 vale só para os
números **migrados** do formato de 8 dígitos. Blocos abertos depois da migração
usam qualquer dígito — `95625-0535`, o próprio exemplo do pedido, é um deles.
Uma versão anterior deste código usava `9[6-9]\d{7}` e rejeitava justamente esse
número.

### 4.3. HashSet de variantes: o que ele resolve de verdade

O pedido mencionava gerar as formas possíveis num hashmap/hashset para consulta
O(1). É o que o app faz, mas com uma divisão de trabalho que vale registrar:

- **Diferenças de formatação** (pontuação, `+55`, `0`, CSP) são resolvidas pela
  canonicalização. Gerar uma variante para cada uma seria multiplicar o índice
  por dezenas sem ganho.
- **Ambiguidades reais** — casos em que duas strings diferentes são
  legitimamente a mesma linha e nenhuma canonicalização decide qual é a "certa"
  — essas sim viram variantes.

No Brasil há **uma** ambiguidade real: o nono dígito. Uma agenda antiga guarda
`8765-4321`; a operadora entrega `98765-4321`. São a mesma linha, e não há como
saber qual forma é a canônica.

As chaves que cada tipo de número gera:

| Entrada | O que é | Chaves |
|---|---|---|
| `(11) 3856-4605` | fixo, 8 dígitos | `551138564605` |
| `(11) 8856-4605` | celular na grafia antiga | `551188564605`, `5511988564605` |
| `(11) 98765-4321` | celular migrado | `5511987654321`, `551187654321` |
| `(11) 95625-0535` | celular de bloco pós-migração | `5511956250535` |

O índice fica com ~1,2 chave por número, não ~10.

### 4.3.1. Por que a variante do nono dígito é restrita à faixa 6-9

A variante de 8 dígitos só é gerada quando o número tem a forma `9[6-9]\d{7}`.
Parece uma restrição arbitrária, e não é — **relaxá-la criaria colisão com a
faixa dos fixos.**

Celulares antigos de 8 dígitos começavam com 6, 7, 8 ou 9. Fixos começam com 2
a 5. Se o app removesse o `9` inicial de qualquer celular, `(11) 95625-0535`
geraria a chave `551156250535` — e `(11) 5625-0535` é um **fixo válido**, de
outra pessoa. Esse fixo passaria a ser reconhecido como contato e tocaria
normalmente.

Pela mesma lógica, o caminho inverso (`[6-9]\d{7}` → prefixar `9`) também exclui
a faixa 2-5: um fixo não ganha variante, porque não existe celular migrado
correspondente a ele.

A assimetria dos erros (§5) foi considerada aqui: a restrição custa um falso
negativo hipotético — se existisse um bloco migrado fora da faixa 6-9, que não
existe — contra um falso reconhecimento concreto e frequente, já que a faixa
`9[2-5]xx-xxxx` é inteira de celulares ativos.

### 4.4. Conjuntos dos dois lados, não uma chave só

A mesma função gera as chaves ao indexar a agenda **e** ao receber a chamada.
Basta haver interseção entre os dois conjuntos:

```kotlin
ContactIndex(this).containsAny(PhoneNumberKeys.keysFor(parsed))
```

É o que permite casar um contato salvo sem o nono dígito com uma chamada que
chega com ele, sem precisar eleger uma forma canônica "verdadeira" — que não
existe quando a informação está genuinamente ausente dos dois lados.

### 4.5. Números sem DDD

Operadoras omitem o DDD em chamada local. `956250535` sozinho não identifica uma
linha — existe um `956250535` em cada DDD do país.

O app completa esses números com o DDD do próprio usuário. **Não** usa
`getLine1Number()`: exige `READ_PHONE_NUMBERS` e, mesmo com a permissão, boa
parte das operadoras não grava o número no SIM e o retorno vem vazio.

Em vez disso, deduz da agenda: o DDD mais frequente entre os contatos. A
varredura é feita em duas passadas — a primeira conta os DDDs, a segunda gera as
chaves. Dá a mesma resposta na prática, sem permissão nova. O usuário pode fixar
um DDD na tela se a dedução errar (mudar o DDD refaz o índice inteiro, porque
ele altera como os dois lados da comparação são completados).

**Trade-off aceito.** O app **não** gera uma chave "só o assinante, sem DDD".
Isso faria `(11) 95625-0535` casar com `(21) 95625-0535`, que são pessoas
diferentes. Um contato de outro DDD salvo sem DDD não será reconhecido — e é o
comportamento correto.

---

## 5. Errar para o lado de deixar tocar

Os dois erros possíveis não têm o mesmo peso:

- **Falso negativo** (telemarketing toca): um incômodo de cinco segundos.
- **Falso positivo** (conhecido silenciado): uma ligação perdida.

Três mecanismos decorrem disso:

**Fallback no `PhoneLookup`.** Se o índice deu negativo, o app consulta o
`PhoneLookup` do próprio Android — a mesma busca que o discador usa para mostrar
o nome do contato na tela. Se o sistema reconheceria o número, silenciar seria
incoerente. Também cobre a janela entre a agenda mudar e o índice ser
reconstruído. Só roda quando o caminho rápido já falhou.

**Índice antigo em vez de índice vazio.** Se a varredura falha (sem permissão,
erro de leitura), o índice anterior é preservado. Um índice vazio marcaria a
agenda inteira como desconhecida.

**Estado da linha antes de encerrar.** Já descrito em §3.

E **números curtos** (190, 1052, 3003-...) tocam normalmente por padrão:
telemarketing não usa numeração curta, serviços usam.

---

## 6. Toda a decisão em Kotlin; React Native só para configurar

O `CallScreeningService` é acordado pelo sistema no instante da chamada, com o
app fechado. Não há JavaScript rodando nesse momento, e subir o runtime só para
decidir custaria mais tempo do que o framework concede.

Então:

| Camada | Responsabilidade |
|---|---|
| Kotlin | Normalização, índice, decisão, persistência, agendamento |
| React Native | Tela de configuração e histórico |

`CallBlockerModule` não implementa regra nenhuma — lê e escreve configuração,
dispara varreduras, expõe o histórico.

A leitura da agenda também passou para Kotlin, via `ContactsContract`. Com isso
`react-native-contacts` saiu do projeto — o que resolveu de quebra um problema
concreto: a versão instalada não compila com a New Architecture do RN 0.80
(`ContactsManager` não implementa `removeContactsFromGroup` de `NativeContactsSpec`).

**Processo único.** O serviço roda no mesmo processo do app, não em
`:screening`. Um processo separado teria a própria cópia dos `SharedPreferences`
— que não são seguros entre processos — e o índice poderia ficar defasado em
relação ao que o app acabou de gravar. O custo de `loadReactNative` no processo
frio é pequeno: ele inicializa o SoLoader, não carrega o bundle JS (isso só
acontece quando a Activity sobe).

---

## 7. Quando o índice é reconstruído

Três gatilhos, em [`IndexScheduler`](android/app/src/main/java/com/callblockerapp/contacts/IndexScheduler.kt):

1. **Mudança na agenda** — o WorkManager observa o provider de contatos
   (`addContentUriTrigger`) e acorda o app quando alguém é adicionado ou
   editado. É o gatilho que importa: um contato salvo agora precisa estar no
   índice antes da próxima ligação dele. Agrupado em janela de 30s (teto de
   120s) para que uma importação de contatos não dispare centenas de varreduras.
   Gatilhos desse tipo são consumidos ao disparar, então o Worker se rearma ao
   terminar.
2. **Periódico** — a cada 6h, para sincronizações de conta que não notificam o
   provider.
3. **Sob demanda** — abertura do app, boot e o botão "Atualizar agora".

Preferido a um `ContentObserver`, que exigiria um processo vivo.

---

## 8. Armazenamento

`SharedPreferences` com um único `StringSet`, em arquivo dedicado.

A objeção óbvia é que `SharedPreferences` carrega o arquivo inteiro na primeira
leitura. Aqui isso é **vantagem**: não há consulta parcial a fazer, queremos o
conjunto todo em memória. Uma agenda típica (centenas a poucos milhares de
números, ~1,2 chave cada) vira alguns milhares de strings — parse na casa de
dezenas de milissegundos, dentro do orçamento do screening. O conjunto também
fica em cache estático; o processo costuma sobreviver entre chamadas.

**Ponto de virada:** acima de ~50 mil chaves isso passa a pesar e vale trocar por
SQLite com índice na coluna da chave. `ContactIndex` registra um aviso no log
quando esse limite se aproxima.

A escrita do índice usa `commit()` e não `apply()`: quem chama é um Worker que
precisa saber se o dado chegou ao disco antes de reportar sucesso.

---

## 9. O que ficou de fora

- **iOS.** `CallKit`/`CallDirectory` tem um modelo diferente — o app entrega uma
  lista de números ao sistema e não participa da decisão. Nada deste código
  nativo se aproveita.
- **Lista de exceções** (permitir ou bloquear números específicos fora da
  agenda). O índice e a política comportam isso sem mudança estrutural.
- **Prefixos por operadora** (bloquear todo `0800`, por exemplo).
- **Testes instrumentados.** O que tem teste é o normalizador, em JVM
  (`PhoneNumberKeysTest`, 18 casos) — é onde mora a lógica que erra em silêncio.
  O resto depende de APIs do Android e exigiria dispositivo ou Robolectric.

---

## 10. Limitações conhecidas

- **Uma role por aparelho.** Conceder a filtragem a este app a tira de outro.
- **O atraso da recusa é "melhor esforço".** Se o sistema matar o processo
  durante a espera, a chamada segue tocando em silêncio e não é derrubada. O
  registro no histórico reflete o que de fato aconteceu.
- **Sem `ANSWER_PHONE_CALLS`, o modo "recusar" vira "silenciar".** A tela avisa.
  Quem usa o padrão (silenciar) pode negar essa permissão sem perder nada.
- **Contato de outro DDD salvo sem DDD não é reconhecido.** Ver §4.5.
- **Números estrangeiros não geram variantes.** São comparados de forma exata —
  decompô-los exigiria uma base de planos de numeração.
