# CallBlockerApp

> Não sei nada de Kotlin mas vou acabar aprendendo esse trem na força do ódio,
> tudo por causa das ligações para vender crédito consignado para CLT. Eu não
> estou suportando mais! Eu estou no limite.
> Maldita Anatel que não resolve nada!

Quem não está na sua agenda **toca em silêncio**. Sem som, sem vibração — a
chamada ainda aparece na tela e fica no registro, você só não é interrompido.

Opcionalmente, recusa a ligação depois de alguns segundos.

---

## O que faz

| | |
|---|---|
| **Padrão** | Número fora da agenda toca em silêncio |
| **Opcional** | Recusar, com atraso configurável (padrão **2s**, pode ser `0`) |
| **Agenda** | Varrida automaticamente; a consulta na hora da chamada é O(1) |
| **Formatos** | `(11) 95625-0535`, `+5511956250535`, `011956250535`, `956250535`... todos casam |
| **Auditoria** | Histórico de todas as decisões, com o motivo de cada uma |

Requer **Android 10** (API 29) ou superior — abaixo disso o Android não oferece
API para silenciar chamada.

---

## Instalação

```bash
npm install
npm run android
```

Na primeira abertura, o app pede:

1. **Filtragem de chamadas** (`ROLE_CALL_SCREENING`) — obrigatória. Sem ela o
   Android não avisa o app das chamadas e nada é silenciado. Só um app por
   aparelho pode ter essa role.
2. **Acesso à agenda** — obrigatória. É a lista de quem pode tocar.
3. **Estado do telefone** e **encerrar chamadas** — só necessárias no modo
   "recusar".
4. **Notificações** — opcional, mas é o único aviso de que algo foi silenciado.

---

## Como funciona

```
                  ┌─────────────────────────────────────┐
  agenda muda ───►│  ContactsIndexWorker                │
  a cada 6h  ───►│  varre a agenda → gera as chaves    │
  boot       ───►│                                     │
                  └──────────────┬──────────────────────┘
                                 │ HashSet<String>
                                 ▼
                         ┌───────────────┐
                         │ ContactIndex  │
                         └───────┬───────┘
                                 │  O(1)
  chamada chega ──► CallScreeningService ──► silenciar / recusar / deixar tocar
```

O trabalho caro — ler a agenda — acontece fora do caminho crítico. Quando o
telefone toca, resta só uma consulta a um `HashSet` já pronto, porque o
`CallScreeningService` tem poucos segundos para responder.

### Os formatos das operadoras

A mesma linha chega de formas diferentes dependendo da operadora e da rota:

```
(11) 95625-0535      +55 (11) 95625-0535     011956250535
11956250535          +5511956250535          01511956250535
956250535            95625-0535              005511956250535
```

O app descasca cada uma com regex — pontuação, prefixo internacional, zero de
seleção de operadora, código de prestadora — até a forma canônica
`+5511956250535`, e gera a partir dela as chaves do índice.

Variantes só existem para ambiguidades **reais**, não para diferenças de
formatação. No Brasil é uma só: o nono dígito. Uma agenda antiga guarda
`8765-4321`, a operadora entrega `98765-4321` — mesma linha, e nenhuma das duas
é "mais canônica" que a outra, então as duas entram no índice.

As chaves por tipo de número:

| Entrada | O que é | Chaves |
|---|---|---|
| `(11) 3856-4605` | fixo, 8 dígitos | `551138564605` |
| `(43) 8856-4605` | celular na grafia antiga | `554388564605`, `5543988564605` |
| `(11) 98765-4321` | celular migrado | `5511987654321`, `551187654321` |
| `(11) 95625-0535` | celular de bloco pós-migração | `5511956250535` |

Fixo não ganha variante com `9` — e isso não é detalhe de implementação: fixos
usam a faixa 2-5 e celulares antigos a faixa 6-9, então prefixar `9` a um fixo
produziria o número de outra pessoa. Ver [DECISIONS.md](DECISIONS.md) §4.3.1.

O detalhe completo está em [DECISIONS.md](DECISIONS.md) §4.

### Testar sem esperar ligarem

A tela tem um simulador: escreva um número em qualquer formato e veja a forma
canônica, as chaves geradas, se bateu com a agenda e o que aconteceria. É o
jeito de conferir um contato específico sem esperar a pessoa ligar.

---

## Estrutura

```
android/app/src/main/java/com/callblockerapp/
├── phone/PhoneNumberKeys.kt       normalização e geração das chaves
├── data/
│   ├── AppSettings.kt             configuração
│   ├── ContactIndex.kt            o HashSet persistido
│   └── CallLogStore.kt            histórico das decisões
├── contacts/
│   ├── ContactsIndexer.kt         varredura da agenda
│   ├── ContactsIndexWorker.kt     varredura em background
│   └── IndexScheduler.kt          quando varrer
├── screening/
│   ├── CallBlockerScreeningService.kt   entrada do sistema
│   ├── ScreeningPolicy.kt               a regra, sem Android, testável
│   └── CallRejectionScheduler.kt        recusa com atraso
├── notify/Notifier.kt
├── system/BootReceiver.kt
└── bridge/CallBlockerModule.kt    ponte para o React Native

native/call-blocker.ts             tipagem da ponte
hooks/use-call-blocker.ts          estado da tela
components/                        seções da tela
```

A decisão toda mora em Kotlin. O `CallScreeningService` é acordado pelo sistema
com o app fechado — não há JavaScript rodando nesse momento. O React Native
cuida só da tela de configuração.

---

## Testes

```bash
cd android && ./gradlew :app:testDebugUnitTest
```

18 casos sobre `PhoneNumberKeys`, na JVM. Cobrem as 12 grafias do mesmo número,
o nono dígito, DDD 55 versus DDI 55, números estrangeiros, chamador oculto e os
casos que **não** devem casar.

É onde mora a lógica que erra em silêncio: um número que não casa não gera erro
nenhum, só uma ligação de telemarketing que toca.

---

## Limitações

- Só Android. iOS usa `CallKit`, modelo diferente, nada deste código se aproveita.
- Um app de filtragem por aparelho — conceder a este tira a role de outro.
- O atraso da recusa é melhor esforço: se o sistema matar o processo durante a
  espera, a chamada segue tocando em silêncio. O histórico registra o que de
  fato aconteceu.
- Contato de outro DDD salvo sem DDD não é reconhecido (ver DECISIONS.md §4.5).

As decisões de projeto, com as alternativas descartadas e o motivo, estão em
[DECISIONS.md](DECISIONS.md).
