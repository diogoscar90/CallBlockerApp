import { createContext, useCallback, useContext, useEffect, useState } from 'react'
import { AppState, PermissionsAndroid, Permission } from 'react-native'
import {
  CallBlocker,
  HistoryEntry,
  Settings,
  Status,
} from '../native/call-blocker'

/**
 * Permissões que o app pede.
 *
 * Só READ_CONTACTS é indispensável: sem a agenda não há como distinguir
 * conhecido de desconhecido. As outras degradam o comportamento sem quebrá-lo,
 * e por isso são pedidas juntas mas tratadas individualmente na tela.
 */
export const REQUIRED_PERMISSIONS: Permission[] = [
  PermissionsAndroid.PERMISSIONS.READ_CONTACTS,
  // Confirmar que a chamada ainda está tocando antes de recusá-la.
  PermissionsAndroid.PERMISSIONS.READ_PHONE_STATE,
  // Encerrar a chamada no modo "recusar".
  PermissionsAndroid.PERMISSIONS.ANSWER_PHONE_CALLS,
  // Avisar o que foi silenciado — sem isso o bloqueio é invisível.
  PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS,
]

export function useInitCallBlocker() {
  const [status, setStatus] = useState<Status | null>(null)
  const [history, setHistory] = useState<HistoryEntry[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const run = useCallback(async <T,>(task: () => Promise<T>) => {
    setBusy(true)
    setError(null)
    try {
      return await task()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : String(cause))
      return null
    } finally {
      setBusy(false)
    }
  }, [])

  const reload = useCallback(async () => {
    const [nextStatus, nextHistory] = await Promise.all([
      CallBlocker.getStatus(),
      CallBlocker.getHistory(50),
    ])
    setStatus(nextStatus)
    setHistory(nextHistory)
  }, [])

  // Primeira carga: pede as permissões, instala os gatilhos de indexação e lê o
  // estado. `ensureScheduled` também dispara uma varredura, então vem antes.
  useEffect(() => {
    run(async () => {
      await PermissionsAndroid.requestMultiple(REQUIRED_PERMISSIONS)
      await CallBlocker.ensureScheduled()
      await reload()
    })
  }, [run, reload])

  // A role de filtragem e as permissões são concedidas fora do app, em telas do
  // sistema. Voltar para o primeiro plano é o único momento em que dá para
  // perceber que elas mudaram.
  useEffect(() => {
    const subscription = AppState.addEventListener('change', state => {
      if (state === 'active') {
        reload().catch(() => {})
      }
    })
    return () => subscription.remove()
  }, [reload])

  const updateSettings = useCallback(
    (patch: Partial<Settings>) =>
      run(async () => {
        await CallBlocker.updateSettings(patch)
        await reload()
      }),
    [run, reload],
  )

  const requestScreeningRole = useCallback(
    () =>
      run(async () => {
        await CallBlocker.requestScreeningRole()
        await reload()
      }),
    [run, reload],
  )

  const requestPermissions = useCallback(
    () =>
      run(async () => {
        await PermissionsAndroid.requestMultiple(REQUIRED_PERMISSIONS)
        await reload()
      }),
    [run, reload],
  )

  const refreshIndex = useCallback(
    () =>
      run(async () => {
        const result = await CallBlocker.refreshIndex()
        await reload()
        return result
      }),
    [run, reload],
  )

  const clearHistory = useCallback(
    () =>
      run(async () => {
        await CallBlocker.clearHistory()
        await reload()
      }),
    [run, reload],
  )

  return {
    status,
    settings: status?.settings ?? null,
    history,
    busy,
    error,
    reload,
    updateSettings,
    requestScreeningRole,
    requestPermissions,
    refreshIndex,
    clearHistory,
  }
}

export type CallBlockerState = ReturnType<typeof useInitCallBlocker>

export const CallBlockerContext = createContext<CallBlockerState | null>(null)

export function useCallBlocker() {
  const value = useContext(CallBlockerContext)
  if (!value) {
    throw new Error('useCallBlocker precisa estar dentro de <CallBlockerProvider>')
  }
  return value
}
