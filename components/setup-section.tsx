import { View, StyleSheet } from 'react-native'
import { useCallBlocker } from '../hooks/use-call-blocker'
import { Button, Hint, Section, StatusPill } from './ui'

/**
 * Pré-requisitos do bloqueio.
 *
 * A role de filtragem de chamadas é o único item sem o qual nada funciona: o
 * Android só chama o serviço de screening se o app a detiver. Os demais itens
 * degradam o comportamento em vez de impedi-lo, e por isso aparecem como aviso
 * e não como bloqueio.
 */
export function SetupSection() {
  const { status, busy, requestScreeningRole, requestPermissions } = useCallBlocker()
  if (!status) return null

  const { hasScreeningRole, hasContactsPermission, canEndCalls } = status
  const needsReject = status.settings.action === 'REJECT'

  return (
    <Section
      title="Pré-requisitos"
      subtitle="O Android só entrega as chamadas ao app depois que você concede a filtragem.">
      <View style={styles.pills}>
        <StatusPill ok={hasScreeningRole} label="Filtragem de chamadas" />
        <StatusPill ok={hasContactsPermission} label="Acesso à agenda" />
        {needsReject ? <StatusPill ok={canEndCalls} label="Encerrar chamadas" /> : null}
      </View>

      <View style={styles.actions}>
        {!hasScreeningRole ? (
          <Button
            title="Conceder filtragem de chamadas"
            tone="primary"
            disabled={busy}
            onPress={requestScreeningRole}
          />
        ) : null}
        {!hasContactsPermission || (needsReject && !canEndCalls) ? (
          <Button title="Conceder permissões" disabled={busy} onPress={requestPermissions} />
        ) : null}
      </View>

      {!hasScreeningRole ? (
        <Hint>
          Sem essa permissão o app não é avisado das chamadas e nada é
          silenciado. O Android pede para escolher um único app de filtragem.
        </Hint>
      ) : null}
      {!hasContactsPermission ? (
        <Hint>
          Sem acesso à agenda não há como saber quem é conhecido, então todas
          as chamadas tocam normalmente até você conceder.
        </Hint>
      ) : null}
      {needsReject && !canEndCalls ? (
        <Hint>
          Falta a permissão para encerrar chamadas. No modo "recusar" a ligação
          vai apenas tocar em silêncio, sem ser derrubada.
        </Hint>
      ) : null}
    </Section>
  )
}

const styles = StyleSheet.create({
  pills: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 8,
    marginBottom: 12,
  },
  actions: {
    gap: 8,
  },
})
