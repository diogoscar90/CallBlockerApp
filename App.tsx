import {
  ActivityIndicator,
  ScrollView,
  StatusBar,
  StyleSheet,
  Text,
  View,
} from 'react-native'
import { ActionSection } from './components/action-section'
import { HistorySection } from './components/history-section'
import { IndexSection } from './components/index-section'
import { SetupSection } from './components/setup-section'
import { TestSection } from './components/test-section'
import { useTheme } from './components/ui'
import {
  CallBlockerContext,
  useCallBlocker,
  useInitCallBlocker,
} from './hooks/use-call-blocker'

/**
 * Tela única de configuração.
 *
 * O app não "roda" aqui: quem filtra as chamadas é o CallScreeningService em
 * Kotlin, acordado pelo sistema mesmo com o app fechado. Esta tela só configura
 * esse serviço e mostra o que ele vem fazendo.
 */
export default function App() {
  const state = useInitCallBlocker()

  return (
    <CallBlockerContext value={state}>
      <Screen />
    </CallBlockerContext>
  )
}

function Screen() {
  const { status, busy, error } = useCallBlocker()
  const theme = useTheme()

  return (
    <View style={[styles.container, { backgroundColor: theme.background }]}>
      <StatusBar barStyle={theme.dark ? 'light-content' : 'dark-content'} />

      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <View style={styles.header}>
          <Text style={[styles.title, { color: theme.text }]}>Bloqueio de chamadas</Text>
          <Text style={[styles.subtitle, { color: theme.muted }]}>
            Quem não está na sua agenda toca em silêncio.
          </Text>
        </View>

        {error ? (
          <View style={[styles.error, { borderColor: theme.danger }]}>
            <Text style={{ color: theme.danger }}>{error}</Text>
          </View>
        ) : null}

        {!status ? (
          <ActivityIndicator style={styles.loading} />
        ) : (
          <>
            <SetupSection />
            <ActionSection />
            <IndexSection />
            <TestSection />
            <HistorySection />
          </>
        )}
      </ScrollView>

      {busy && status ? (
        <View style={styles.busy} pointerEvents="none">
          <ActivityIndicator />
        </View>
      ) : null}
    </View>
  )
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
  },
  content: {
    padding: 16,
    paddingTop: 48,
    paddingBottom: 48,
  },
  header: {
    marginBottom: 20,
    gap: 4,
  },
  title: {
    fontSize: 24,
    fontWeight: '700',
  },
  subtitle: {
    fontSize: 14,
  },
  error: {
    borderWidth: 1,
    borderRadius: 10,
    padding: 12,
    marginBottom: 12,
  },
  loading: {
    marginTop: 48,
  },
  busy: {
    position: 'absolute',
    top: 16,
    right: 16,
  },
})
