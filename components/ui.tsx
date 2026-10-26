import { PropsWithChildren, ReactNode } from 'react'
import {
  Pressable,
  StyleSheet,
  Switch,
  Text,
  useColorScheme,
  View,
} from 'react-native'

/**
 * Peças visuais compartilhadas pelas seções da tela de configuração.
 *
 * O app tem uma tela só, então não há sistema de design: o objetivo aqui é
 * apenas evitar repetir estilo de cartão e de linha em seis arquivos.
 */

export function useTheme() {
  const dark = useColorScheme() === 'dark'
  return {
    dark,
    background: dark ? '#111315' : '#f2f3f5',
    card: dark ? '#1c1f22' : '#ffffff',
    text: dark ? '#f5f6f7' : '#16181a',
    muted: dark ? '#9aa1a8' : '#636b73',
    border: dark ? '#2a2e33' : '#e2e5e9',
    accent: '#2f6feb',
    danger: '#d2453c',
    success: '#2a9d59',
  }
}

export type Theme = ReturnType<typeof useTheme>

export function Section({
  title,
  subtitle,
  children,
}: PropsWithChildren<{ title: string; subtitle?: string }>) {
  const theme = useTheme()
  return (
    <View style={[styles.section, { backgroundColor: theme.card, borderColor: theme.border }]}>
      <Text style={[styles.sectionTitle, { color: theme.text }]}>{title}</Text>
      {subtitle ? (
        <Text style={[styles.sectionSubtitle, { color: theme.muted }]}>{subtitle}</Text>
      ) : null}
      {children}
    </View>
  )
}

export function Row({
  label,
  description,
  control,
}: {
  label: string
  description?: string
  control: ReactNode
}) {
  const theme = useTheme()
  return (
    <View style={styles.row}>
      <View style={styles.rowText}>
        <Text style={[styles.rowLabel, { color: theme.text }]}>{label}</Text>
        {description ? (
          <Text style={[styles.rowDescription, { color: theme.muted }]}>{description}</Text>
        ) : null}
      </View>
      <View style={styles.rowControl}>{control}</View>
    </View>
  )
}

export function ToggleRow({
  label,
  description,
  value,
  onChange,
  disabled,
}: {
  label: string
  description?: string
  value: boolean
  onChange: (next: boolean) => void
  disabled?: boolean
}) {
  return (
    <Row
      label={label}
      description={description}
      control={<Switch value={value} onValueChange={onChange} disabled={disabled} />}
    />
  )
}

export function Button({
  title,
  onPress,
  disabled,
  tone = 'default',
}: {
  title: string
  onPress: () => void
  disabled?: boolean
  tone?: 'default' | 'primary' | 'danger'
}) {
  const theme = useTheme()
  const background =
    tone === 'primary' ? theme.accent : tone === 'danger' ? theme.danger : 'transparent'
  const color = tone === 'default' ? theme.accent : '#ffffff'

  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      style={({ pressed }) => [
        styles.button,
        {
          backgroundColor: background,
          borderColor: tone === 'default' ? theme.border : background,
          opacity: disabled ? 0.4 : pressed ? 0.7 : 1,
        },
      ]}>
      <Text style={[styles.buttonText, { color }]}>{title}</Text>
    </Pressable>
  )
}

/** Indicador de pré-requisito atendido ou pendente. */
export function StatusPill({ ok, label }: { ok: boolean; label: string }) {
  const theme = useTheme()
  const color = ok ? theme.success : theme.danger
  return (
    <View style={[styles.pill, { borderColor: color }]}>
      <Text style={[styles.pillText, { color }]}>
        {ok ? '✓' : '!'} {label}
      </Text>
    </View>
  )
}

export function Hint({ children }: PropsWithChildren) {
  const theme = useTheme()
  return <Text style={[styles.hint, { color: theme.muted }]}>{children}</Text>
}

const styles = StyleSheet.create({
  section: {
    borderRadius: 12,
    borderWidth: StyleSheet.hairlineWidth,
    padding: 16,
    marginBottom: 12,
    gap: 4,
  },
  sectionTitle: {
    fontSize: 16,
    fontWeight: '700',
  },
  sectionSubtitle: {
    fontSize: 13,
    lineHeight: 18,
    marginBottom: 8,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingVertical: 10,
    gap: 12,
  },
  rowText: {
    flex: 1,
    gap: 2,
  },
  rowLabel: {
    fontSize: 15,
  },
  rowDescription: {
    fontSize: 12,
    lineHeight: 16,
  },
  rowControl: {
    alignItems: 'flex-end',
  },
  button: {
    borderRadius: 8,
    borderWidth: StyleSheet.hairlineWidth,
    paddingVertical: 10,
    paddingHorizontal: 16,
    alignItems: 'center',
  },
  buttonText: {
    fontSize: 14,
    fontWeight: '600',
  },
  pill: {
    alignSelf: 'flex-start',
    borderRadius: 999,
    borderWidth: 1,
    paddingVertical: 3,
    paddingHorizontal: 10,
  },
  pillText: {
    fontSize: 12,
    fontWeight: '600',
  },
  hint: {
    fontSize: 12,
    lineHeight: 17,
    marginTop: 8,
  },
})
