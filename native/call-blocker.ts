import { NativeModules } from 'react-native'

/**
 * Acesso ao núcleo nativo.
 *
 * A regra de bloqueio não mora aqui: ela roda em Kotlin, porque o
 * CallScreeningService é acordado pelo sistema no instante da chamada, com o app
 * fechado e sem runtime de JavaScript. Este arquivo é só a tipagem da ponte.
 */

export type BlockAction = 'SILENCE' | 'REJECT'

export type CallOutcome = 'ALLOWED' | 'SILENCED' | 'REJECTED'

export type Settings = {
  /** Bloqueio ligado. Desligado, tudo toca normalmente. */
  enabled: boolean
  /** Padrão: SILENCE — a chamada continua, só não toca nem vibra. */
  action: BlockAction
  /** Segundos tocando em silêncio antes de recusar. Só vale com action REJECT. */
  rejectDelaySeconds: number
  /** DDD fixado pelo usuário. Vazio = deduzir da agenda. */
  areaCodeOverride: string
  /** Aplicar a ação também a chamadas sem identificação. */
  blockAnonymous: boolean
  /** Deixar números curtos (190, 1052) tocarem mesmo fora da agenda. */
  allowShortNumbers: boolean
  /** Conferir no PhoneLookup do Android antes de agir. */
  usePhoneLookupFallback: boolean
  /** Notificar cada chamada silenciada ou recusada. */
  notifyOnAction: boolean
}

export type Status = {
  hasScreeningRole: boolean
  hasContactsPermission: boolean
  canEndCalls: boolean
  /** Números lidos da agenda na última varredura. */
  indexedNumbers: number
  /** Chaves geradas a partir deles — é o tamanho real do HashSet. */
  indexedKeys: number
  /** Epoch em ms da última varredura; 0 se nunca houve. */
  lastIndexedAt: number
  effectiveAreaCode: string
  inferredAreaCode: string
  settings: Settings
}

export type HistoryEntry = {
  timestamp: number
  rawNumber: string
  canonicalNumber: string
  outcome: CallOutcome
  reason: string
}

export type RefreshResult = {
  ok: boolean
  numbers: number
  keys: number
  areaCode: string
}

/** Como um número seria interpretado e o que aconteceria com ele. */
export type Inspection = {
  input: string
  /** Forma canônica (E.164 quando possível). */
  canonical: string
  kind: 'NORMAL' | 'SHORT' | 'ANONYMOUS'
  areaCode: string
  isKnown: boolean
  outcome: CallOutcome
  reason: string
  rejectDelaySeconds: number
  /** Chaves de índice geradas — é o que entra/é procurado no HashSet. */
  keys: string[]
}

type CallBlockerNative = {
  getStatus(): Promise<Status>
  getSettings(): Promise<Settings>
  updateSettings(patch: Partial<Settings>): Promise<Settings>
  requestScreeningRole(): Promise<boolean>
  refreshIndex(): Promise<RefreshResult>
  ensureScheduled(): Promise<boolean>
  inspectNumber(rawNumber: string): Promise<Inspection>
  getHistory(limit: number): Promise<HistoryEntry[]>
  clearHistory(): Promise<boolean>
}

const native = NativeModules.CallBlocker as CallBlockerNative | undefined

if (!native) {
  throw new Error(
    'Módulo nativo CallBlocker não encontrado. Recompile o app Android ' +
      '(a UI sozinha, via Metro, não basta — a ponte é código nativo).',
  )
}

export const CallBlocker = native

export const MAX_REJECT_DELAY_SECONDS = 60
export const DEFAULT_REJECT_DELAY_SECONDS = 2
