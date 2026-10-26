import { StyleSheet, Text, View } from 'react-native'
import { useCallBlocker } from '../hooks/use-call-blocker'
import { CallOutcome, HistoryEntry } from '../native/call-blocker'
import { Button, Hint, Section, useTheme } from './ui'

const OUTCOME_LABEL: Record<CallOutcome, string> = {
  ALLOWED: 'tocou',
  SILENCED: 'silenciada',
  REJECTED: 'recusada',
}

/**
 * Histórico das decisões.
 *
 * Uma chamada silenciada não produz sinal nenhum — é o objetivo dela —, então
 * sem este registro o usuário não tem como flagrar um falso positivo. As
 * chamadas liberadas também aparecem, senão só se vê metade da história.
 */
export function HistorySection() {
  const { history, busy, clearHistory } = useCallBlocker()

  return (
    <Section title="Últimas chamadas" subtitle={`${history.length} registro(s).`}>
      {history.length === 0 ? (
        <Hint>Nenhuma chamada filtrada ainda.</Hint>
      ) : (
        <View style={styles.list}>
          {history.map(entry => (
            <Entry key={`${entry.timestamp}-${entry.rawNumber}`} entry={entry} />
          ))}
        </View>
      )}

      {history.length > 0 ? (
        <Button title="Limpar histórico" tone="danger" disabled={busy} onPress={clearHistory} />
      ) : null}

      <Hint>
        Se alguém conhecido aparecer como silenciado, use "Testar um número" com
        o número exato da agenda para ver qual grafia não casou.
      </Hint>
    </Section>
  )
}

function Entry({ entry }: { entry: HistoryEntry }) {
  const theme = useTheme()
  const color = entry.outcome === 'ALLOWED' ? theme.success : theme.danger

  return (
    <View style={[styles.entry, { borderColor: theme.border }]}>
      <View style={styles.entryHeader}>
        <Text style={[styles.number, { color: theme.text }]}>
          {entry.canonicalNumber || entry.rawNumber || 'sem identificação'}
        </Text>
        <Text style={[styles.outcome, { color }]}>{OUTCOME_LABEL[entry.outcome]}</Text>
      </View>
      <Text style={[styles.meta, { color: theme.muted }]}>
        {new Date(entry.timestamp).toLocaleString('pt-BR')} · {entry.reason}
      </Text>
    </View>
  )
}

const styles = StyleSheet.create({
  list: {
    gap: 6,
    marginBottom: 12,
  },
  entry: {
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: 8,
    padding: 10,
    gap: 2,
  },
  entryHeader: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    gap: 8,
  },
  number: {
    fontSize: 14,
    fontWeight: '600',
    flexShrink: 1,
  },
  outcome: {
    fontSize: 11,
    fontWeight: '700',
    textTransform: 'uppercase',
  },
  meta: {
    fontSize: 11,
    lineHeight: 15,
  },
})
