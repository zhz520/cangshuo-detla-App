import assert from 'node:assert/strict'
import test from 'node:test'
import { dashboard, dispatch, dispatchDraft, finishedDays, inviteDraft, inviteRoute, paymentHealth, rebateBalance, validateRange } from './contracts.ts'
import { inviteMatrix, inviteSvgPath } from './inviteQr.ts'
import { allowed, validateRoutes } from '../../core/routes.ts'
import { m1Routes } from './routes.ts'

test('M1 routes disclose only approved route intents and capabilities', () => {
  assert.deepEqual(m1Routes.map(r => [r.id, r.access.allOf ?? []]), [
    ['m1.home', []], ['m1.reports', ['finance.read']], ['m1.invites', ['catalog.read']],
    ['m1.dispatch', ['dispatch.write']], ['m1.store', ['catalog.read']],
  ])
  validateRoutes(m1Routes)
  assert.equal(new Set(m1Routes.map(r => r.path)).size, m1Routes.length)
  assert.equal(m1Routes.every(r => !allowed(r.access, null)), true)
  const cashier = {owner: false, official: false, permissions: ['finance.read']}
  assert.deepEqual(m1Routes.filter(r => allowed(r.access, cashier)).map(r => r.id), ['m1.home', 'm1.reports'])
  const editor = {owner: false, official: false, permissions: ['catalog.read']}
  assert.deepEqual(m1Routes.filter(r => allowed(r.access, editor)).map(r => r.id), ['m1.home', 'm1.invites', 'm1.store'])
  const demo = {owner: true, official: true, permissions: ['finance.read', 'catalog.read', 'dispatch.write']}
  assert.deepEqual(m1Routes.filter(r => allowed(r.access, demo)).map(r => r.id), ['m1.home', 'm1.dispatch', 'm1.store'])
})

test('business dates use Shanghai midnight and never query the current open day', () => {
  const edge = new Date('2026-12-13T16:00:00.000Z')
  assert.deepEqual(finishedDays(edge), { from: '2026-12-07', to: '2026-12-13' })
  assert.equal(validateRange('2026-11-13', '2026-12-13', edge).to, '2026-12-13')
  assert.throws(() => validateRange('2026-11-12', '2026-12-13', edge))
  assert.throws(() => validateRange('2026-12-07', '2026-12-14', edge))
  assert.throws(() => validateRange('2026-11-31', '2026-12-13', edge))
})

test('dashboard never rounds BIGINT financial response or turns missing data into zero', () => {
  const row = { onDuty: 3, pending: 1, chats: 0, days: [{ dayLabel: '12-13', paid: 1, netCents: '9007199254740993' }] }
  assert.equal(dashboard(row).days[0]?.netCents, '9007199254740993')
  assert.throws(() => dashboard({ ...row, days: [{ ...row.days[0], netCents: null }] }))
  assert.throws(() => dashboard({ ...row, days: [{ ...row.days[0], netCents: 9007199254740992 }] }))
})

test('invite normalization and upper bounds agree with backend and mobile scanner', () => {
  const draft = inviteDraft(' ｃｓ　88 ', 'CUSTOMER', '海报', '0', '3650', true)
  assert.deepEqual(draft, { code: 'CS88', target: 'CUSTOMER', channel: '海报', maxUses: 0, validDays: 3650, active: true })
  assert.equal(inviteRoute('CS88', 'BOOSTER'), '/s/CS88/recruit')
  assert.throws(() => inviteDraft('https://other.invalid/a', 'CUSTOMER', 'x', '0', '3', true))
  assert.throws(() => inviteDraft('甲乙', 'CUSTOMER', 'x', '1000001', '3', true))
})

test('dispatch thresholds and stored tier JSON never coerce large identifiers into JS Number', () => {
  const draft = dispatchDraft('TIERED_PRIORITY', '60', '90071992547409.93', true, false, '新单', '9007199254740993, 2')
  assert.equal(draft.highValueCents, '9007199254740993')
  assert.deepEqual(draft.tiers, ['9007199254740993', '2'])
  assert.deepEqual(dispatch({ ...draft, tiers: '[9007199254740993, 2]' }).tiers, draft.tiers)
  assert.throws(() => dispatch({ ...draft, tiers: [9007199254740992] }))
  assert.throws(() => dispatchDraft('TIERED_PRIORITY', '60', '1', true, false, '新单', '1，1'))
})

test('rebate balance keeps exact cents and unknown channel evidence does not imply health', () => {
  assert.equal(rebateBalance({ account: { availableCents: '9007199254740993', reservedCents: '0' } }).availableCents, '9007199254740993')
  assert.deepEqual(paymentHealth({ status: 'UNKNOWN' }), { observedLocally: false, maximumBps: null })
  assert.throws(() => paymentHealth({ status: 'HEALTHY' }))
})

// Decode sampled modules rather than reading the encoder's payload. Independently
// validate the format and compute every RS syndrome using GF logarithms.
function readModules(modules: boolean[][]): string {
  assert.equal(modules.length, 33)
  assert.equal(modules.every(row => row.length === 33), true)
  function reserved(x: number, y: number) {
    return x === 6 || y === 6
      || (y < 9 && (x < 9 || x >= 25))
      || (x < 9 && y >= 25)
      || (x >= 24 && x <= 28 && y >= 24 && y <= 28)
  }
  let fmt = 0
  const positions = [[8,0],[8,1],[8,2],[8,3],[8,4],[8,5],[8,7],[8,8],[7,8],[5,8],[4,8],[3,8],[2,8],[1,8],[0,8]]
  positions.forEach(([x,y], i) => { if (modules[y!]![x!]) fmt += 2 ** i })
  assert.equal(fmt, 0x77c4)
  const bits: number[] = []
  const pairs = Array.from({ length: 16 }, (_, i) => 32 - i * 2 - (i >= 13 ? 1 : 0))
  pairs.forEach((right, pair) => {
    for (let line = 0; line < 33; line++) {
      const y = pair % 2 === 0 ? 32 - line : line
      for (const x of [right, right - 1]) if (!reserved(x, y))
        bits.push(Number(modules[y]![x] !== ((x + y) % 2 === 0)))
    }
  })
  assert.equal(bits.length, 807)
  assert.deepEqual(bits.slice(800), [0, 0, 0, 0, 0, 0, 0])
  const codewords = Array.from({length:100}, (_, i) => parseInt(bits.slice(i * 8, (i + 1) * 8).join(''), 2))
  const exp: number[] = [], log: number[] = []
  let g = 1
  for (let i = 0; i < 255; i++) { exp[i] = g; log[g] = i; g = (g & 128 ? ((g << 1) ^ 285) : (g << 1)) }
  for (let i = 0; i < 20; i++) {
    let value = 0
    for (const word of codewords) value = word ^ (value === 0 ? 0 : exp[(log[value]! + i) % 255]!)
    assert.equal(value, 0, 'RS check ' + i)
  }
  let offset = 0
  const view = (n: number) => { const value = parseInt(bits.slice(offset, offset + n).join(''), 2); offset += n; return value }
  assert.equal(view(4), 7)
  assert.equal(view(8), 26)
  assert.equal(view(4), 4)
  const size = view(8)
  return new TextDecoder('utf-8', { fatal: true }).decode(Uint8Array.from({ length: size }, () => view(8)))
}

test('customer QR independently decodes UTF-8 /s/ payload, with RS parity and no invented hostname', () => {
  for (const code of ['CS88', '苍烁电竞88', '甲乙丙丁戊己庚辛壬癸春夏秋冬东西']) {
    assert.equal(readModules(inviteMatrix(code)), '/s/' + code)
    assert.match(inviteSvgPath(code), /^(?:M[0-9]+ [0-9]+h1v1h-1z)+$/)
  }
})
