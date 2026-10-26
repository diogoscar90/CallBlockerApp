import { useState } from 'react'
import { StyleSheet, Text, TextInput, View } from 'react-native'
import { useCallBlocker } from '../hooks/use-call-blocker'
import { CallBlocker, Inspection } from '../native/call-blocker'
import { Button, Hint, Section, useTheme } from './ui'

const OUTCOME_LABEL: Record<Inspection['outcome'], string> = {
  ALLOWED: 'Tocaria normalmente',
  SILENCED: 'Tocaria em silêncio',
  REJECTED: 'Seria recusada',
}

/**
 * Simulador.
 *
 * Existe porque a única alternativa para conferir se um contato é reconhecido
 * seria esperar a pessoa ligar. Mostra também as chaves geradas, que é o que
 * de fato entra e é procurado no índice — útil quando um número insiste em não
 * casar.
 */
export function TestSection() {
  const { busy } = useCallBlocker()
  const theme = useTheme()
  const [input, setInput] = useState('')
  const [result, setResult] = useState<Inspection | null>(null)
  const [error, setError] = useState<string | null>(null)

  async function inspect() {
    setError(null)
    try {
      setResult(await CallBlocker.inspectNumber(input))
    } catch (cause) {
      setResult(null)
      setError(cause instanceof Error ? cause.message : String(cause))
    }
  }

  return (
    <Section
      title="Testar um número"
      subtitle="Escreva em qualquer formato: (11) 95625-0535, +5511956250535, 011956250535...">
      <TextInput
        value={input}
        onChangeText={setInput}
        placeholder="(11) 95625-0535"
        placeholderTextColor={theme.muted}
        keyboardType="phone-pad"
        editable={!busy}
        style={[styles.input, { color: theme.text, borderColor: theme.border }]}
      />

      <Button title="Simular chamada" disabled={busy || !input.trim()} onPress={inspect} />

      {error ? <Text style={[styles.error, { color: theme.danger }]}>{error}</Text> : null}

      {result ? (
        <View style={[styles.result, { borderColor: theme.border }]}>
          <Text
            style={[
              styles.outcome,
              { color: result.outcome === 'ALLOWED' ? theme.success : theme.danger },
            ]}>
            {OUTCOME_LABEL[result.outcome]}
            {result.outcome === 'REJECTED' && result.rejectDelaySeconds > 0
              ? ` após ${result.rejectDelaySeconds}s`
              : ''}
          </Text>
          <Text style={[styles.reason, { color: theme.muted }]}>{result.reason}</Text>

          <Field label="Forma canônica" value={result.canonical || '—'} />
          <Field label="Tipo" value={result.kind} />
          <Field label="Na agenda" value={result.isKnown ? 'sim' : 'não'} />
          <Field label="Chaves de índice" value={result.keys.join('\n') || '—'} />
        </View>
      ) : null}

      <Hint>
        Todas as grafias da mesma linha devem produzir a mesma forma canônica.
        Se duas não produzem, é aí que o bloqueio falharia.
      </Hint>
    </Section>
  )
}

function Field({ label, value }: { label: string; value: string }) {
  const theme = useTheme()
  return (
    <View style={styles.field}>
      <Text style={[styles.fieldLabel, { color: theme.muted }]}>{label}</Text>
      <Text style={[styles.fieldValue, { color: theme.text }]}>{value}</Text>
    </View>
  )
}

const styles = StyleSheet.create({
  input: {
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: 8,
    paddingVertical: 10,
    paddingHorizontal: 12,
    fontSize: 16,
    marginVertical: 8,
  },
  result: {
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: 10,
    padding: 12,
    marginTop: 12,
    gap: 2,
  },
  outcome: {
    fontSize: 15,
    fontWeight: '700',
  },
  reason: {
    fontSize: 12,
    marginBottom: 8,
  },
  field: {
    flexDirection: 'row',
    gap: 8,
    paddingVertical: 3,
  },
  fieldLabel: {
    fontSize: 12,
    width: 120,
  },
  fieldValue: {
    fontSize: 12,
    flex: 1,
    fontFamily: 'monospace',
  },
  error: {
    fontSize: 12,
    marginTop: 8,
  },
})
