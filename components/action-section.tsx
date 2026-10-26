import { Pressable, StyleSheet, Text, TextInput, View } from 'react-native'
import { useCallBlocker } from '../hooks/use-call-blocker'
import {
  BlockAction,
  MAX_REJECT_DELAY_SECONDS,
} from '../native/call-blocker'
import { Hint, Row, Section, ToggleRow, useTheme } from './ui'

const OPTIONS: { value: BlockAction; label: string; description: string }[] = [
  {
    value: 'SILENCE',
    label: 'Tocar em silêncio',
    description: 'A chamada aparece na tela e fica no registro, mas sem som e sem vibração.',
  },
  {
    value: 'REJECT',
    label: 'Recusar',
    description: 'Toca em silêncio pelos segundos escolhidos e então derruba a ligação.',
  },
]

/** O que fazer com quem não está na agenda. */
export function ActionSection() {
  const { settings, busy, updateSettings } = useCallBlocker()
  const theme = useTheme()
  if (!settings) return null

  return (
    <Section title="O que fazer com números fora da agenda">
      <ToggleRow
        label="Bloqueio ligado"
        description="Desligado, todas as chamadas tocam normalmente."
        value={settings.enabled}
        disabled={busy}
        onChange={enabled => updateSettings({ enabled })}
      />

      <View style={styles.options}>
        {OPTIONS.map(option => {
          const selected = settings.action === option.value
          // O tema é resolvido em tempo de execução (claro/escuro), então a cor
          // não cabe no StyleSheet estático.
          const optionStyle = {
            borderColor: selected ? theme.accent : theme.border,
            backgroundColor: selected ? `${theme.accent}14` : 'transparent',
            opacity: settings.enabled ? 1 : 0.5,
          }
          return (
            <Pressable
              key={option.value}
              disabled={busy || !settings.enabled}
              onPress={() => updateSettings({ action: option.value })}
              style={[styles.option, optionStyle]}>
              <Text style={[styles.optionLabel, { color: theme.text }]}>
                {selected ? '◉' : '○'}  {option.label}
              </Text>
              <Text style={[styles.optionDescription, { color: theme.muted }]}>
                {option.description}
              </Text>
            </Pressable>
          )
        })}
      </View>

      {settings.action === 'REJECT' ? (
        <>
          <Row
            label="Segundos antes de recusar"
            description={`0 recusa na hora. Máximo ${MAX_REJECT_DELAY_SECONDS}.`}
            control={
              <TextInput
                keyboardType="number-pad"
                defaultValue={String(settings.rejectDelaySeconds)}
                editable={!busy}
                maxLength={2}
                onEndEditing={event => {
                  const parsed = Number.parseInt(event.nativeEvent.text, 10)
                  updateSettings({
                    rejectDelaySeconds: Number.isNaN(parsed) ? 0 : parsed,
                  })
                }}
                style={[
                  styles.input,
                  { color: theme.text, borderColor: theme.border },
                ]}
              />
            }
          />
          <Hint>
            A espera depende do app continuar vivo durante a chamada, por isso o
            limite. Se você atender dentro da janela, a ligação não é derrubada.
          </Hint>
        </>
      ) : null}
    </Section>
  )
}

const styles = StyleSheet.create({
  options: {
    gap: 8,
    marginTop: 8,
    marginBottom: 4,
  },
  option: {
    borderRadius: 10,
    borderWidth: 1,
    padding: 12,
    gap: 4,
  },
  optionLabel: {
    fontSize: 15,
    fontWeight: '600',
  },
  optionDescription: {
    fontSize: 12,
    lineHeight: 17,
  },
  input: {
    borderWidth: StyleSheet.hairlineWidth,
    borderRadius: 8,
    paddingVertical: 8,
    paddingHorizontal: 12,
    minWidth: 64,
    textAlign: 'center',
    fontSize: 16,
  },
})
