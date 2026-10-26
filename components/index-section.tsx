import { StyleSheet, Text, TextInput, View } from 'react-native'
import { useCallBlocker } from '../hooks/use-call-blocker'
import { Button, Hint, Row, Section, useTheme } from './ui'

function formatTimestamp(epochMs: number) {
  if (!epochMs) return 'nunca'
  return new Date(epochMs).toLocaleString('pt-BR')
}

/**
 * Estado do índice da agenda.
 *
 * O índice é o que torna a decisão instantânea na hora da chamada: a agenda é
 * varrida aqui, fora do caminho crítico, e cada número vira um punhado de
 * chaves num HashSet. "Chaves" é maior que "números" porque um mesmo contato
 * gera as grafias equivalentes — com e sem o nono dígito, por exemplo.
 */
export function IndexSection() {
  const { status, busy, refreshIndex, updateSettings } = useCallBlocker()
  const theme = useTheme()
  if (!status) return null

  return (
    <Section
      title="Índice da agenda"
      subtitle="Reconstruído sozinho quando a agenda muda, a cada 6 horas e ao ligar o aparelho.">
      <View style={styles.stats}>
        <Stat label="Números" value={String(status.indexedNumbers)} />
        <Stat label="Chaves" value={String(status.indexedKeys)} />
        <Stat label="DDD" value={status.effectiveAreaCode || '—'} />
      </View>

      <Text style={[styles.timestamp, { color: theme.muted }]}>
        Última varredura: {formatTimestamp(status.lastIndexedAt)}
      </Text>

      <Row
        label="Fixar DDD"
        description={
          status.settings.areaCodeOverride
            ? 'Usado para completar números que chegam sem DDD.'
            : `Vazio = deduzir da agenda (deduzido: ${status.inferredAreaCode || 'nenhum'}).`
        }
        control={
          <TextInput
            keyboardType="number-pad"
            defaultValue={status.settings.areaCodeOverride}
            placeholder="auto"
            placeholderTextColor={theme.muted}
            editable={!busy}
            maxLength={2}
            onEndEditing={event =>
              updateSettings({ areaCodeOverride: event.nativeEvent.text.trim() })
            }
            style={[styles.input, { color: theme.text, borderColor: theme.border }]}
          />
        }
      />

      <Button
        title="Atualizar agora"
        disabled={busy || !status.hasContactsPermission}
        onPress={refreshIndex}
      />

      <Hint>
        Operadoras às vezes entregam a chamada sem o DDD. O app completa esses
        números com o DDD acima — por isso mudá-lo refaz o índice inteiro.
      </Hint>
    </Section>
  )
}

function Stat({ label, value }: { label: string; value: string }) {
  const theme = useTheme()
  return (
    <View style={[styles.stat, { borderColor: theme.border }]}>
      <Text style={[styles.statValue, { color: theme.text }]}>{value}</Text>
      <Text style={[styles.statLabel, { color: theme.muted }]}>{label}</Text>
    </View>
  )
}

const styles = StyleSheet.create({
  stats: {
    flexDirection: 'row',
    gap: 8,
    marginBottom: 8,
  },
  stat: {
    flex: 1,
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: 10,
    paddingVertical: 10,
    alignItems: 'center',
    gap: 2,
  },
  statValue: {
    fontSize: 20,
    fontWeight: '700',
  },
  statLabel: {
    fontSize: 11,
    textTransform: 'uppercase',
    letterSpacing: 0.5,
  },
  timestamp: {
    fontSize: 12,
    marginBottom: 4,
  },
  input: {
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: 8,
    paddingVertical: 8,
    paddingHorizontal: 12,
    minWidth: 72,
    textAlign: 'center',
    fontSize: 16,
  },
})
