import { PermissionsAndroid } from 'react-native'
import ReactTestRenderer from 'react-test-renderer'
import type { Status } from '../native/call-blocker'

// A primeira execução transforma o React Native inteiro e passa fácil dos 5s
// padrão; o teste em si leva milissegundos.
jest.setTimeout(30_000)

/**
 * A ponte nativa não existe no Jest — o módulo real lança no import, de
 * propósito, para avisar quem rodar só o Metro. Aqui ela é trocada por um
 * dublê que devolve um estado plausível, e o teste confere que a tela se monta
 * a partir dele.
 */
const mockStatus: Status = {
  hasScreeningRole: false,
  hasContactsPermission: true,
  canEndCalls: false,
  indexedNumbers: 120,
  indexedKeys: 180,
  lastIndexedAt: 0,
  effectiveAreaCode: '11',
  inferredAreaCode: '11',
  settings: {
    enabled: true,
    action: 'SILENCE',
    rejectDelaySeconds: 2,
    areaCodeOverride: '',
    blockAnonymous: true,
    allowShortNumbers: true,
    usePhoneLookupFallback: true,
    notifyOnAction: true,
  },
}

jest.mock('../native/call-blocker', () => ({
  CallBlocker: {
    getStatus: jest.fn(async () => mockStatus),
    getHistory: jest.fn(async () => []),
    ensureScheduled: jest.fn(async () => true),
    updateSettings: jest.fn(async () => mockStatus.settings),
    requestScreeningRole: jest.fn(async () => true),
    refreshIndex: jest.fn(),
    inspectNumber: jest.fn(),
    clearHistory: jest.fn(async () => true),
  },
  MAX_REJECT_DELAY_SECONDS: 60,
  DEFAULT_REJECT_DELAY_SECONDS: 2,
}))

// O Jest roda como iOS, onde PermissionsAndroid só avisa e devolve vazio.
jest
  .spyOn(PermissionsAndroid, 'requestMultiple')
  .mockResolvedValue({} as Awaited<ReturnType<typeof PermissionsAndroid.requestMultiple>>)

// Importado depois do mock para que a tela já enxergue o dublê.
const App = require('../App').default

/** Todo o texto visível na árvore, num string só — basta para `toContain`. */
function allText(tree: ReactTestRenderer.ReactTestRenderer) {
  return JSON.stringify(tree.toJSON())
}

test('monta a tela com o estado vindo da ponte nativa', async () => {
  let tree!: ReactTestRenderer.ReactTestRenderer
  await ReactTestRenderer.act(async () => {
    tree = ReactTestRenderer.create(<App />)
  })

  const text = allText(tree)
  expect(text).toContain('Pré-requisitos')
  expect(text).toContain('Conceder filtragem de chamadas')
  expect(text).toContain('180')
})
