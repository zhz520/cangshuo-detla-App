import assert from 'node:assert/strict'
import test from 'node:test'
import { chatImageRoute, compareCursor, mergeMessages, parseChatFrame, scopeLatch, transferBody } from './chat-core.ts'

test('uses exact cursor ordering above IEEE-754 limits and deduplicates history/backfill', () => {
  assert.equal(compareCursor('9007199254740992', '9007199254740993'), -1)
  const ids = ['1', '29', '9007199254740992', '9007199254740993']
  const rows = (s) => s.map(messageId => ({ messageId }))
  assert.deepEqual(mergeMessages(rows(ids.slice(1)), rows([ids[0], ids[2]])), rows(ids))
  assert.throws(() => compareCursor('001', '1'))
  assert.throws(() => mergeMessages([], [{ messageId: '9223372036854775808' }]))
})

test('only accepts bodyless same-room signals and readiness frames', () => {
  assert.deepEqual(parseChatFrame('PONG'), { type: 'PONG' })
  assert.deepEqual(parseChatFrame('{"type":"QUEUE"}'), { type: 'QUEUE' })
  assert.equal(parseChatFrame('{"type":"QUEUE"}', '41'), null)
  const wire = '{"type":"MESSAGE","conversationId":"41","messageId":"9007199254740993"}'
  assert.equal(parseChatFrame(wire, '41')?.type, 'MESSAGE')
  assert.equal(parseChatFrame(wire, '42'), null)
  assert.equal(parseChatFrame(wire.replace('"9007199254740993"', '9007199254740993'), '41'), null)
  assert.equal(parseChatFrame(wire.replace('}', ',"body":"leak"}'), '41'), null)
})

test('rejects foreign tenant, remote, disguised and noncanonical media links', () => {
  const base = '/merchant-api/v1/club/media/'
  assert.equal(chatImageRoute(base+'2/99', '2'), '/club/media/2/99')
  for (const url of [base+'3/99', '//evil.invalid'+base+'2/99', base+'02/99', base+'2/99?x=1', base+'2/%39%39']) {
    assert.equal(chatImageRoute(url, '2'), null)
  }
})

test('invalidating a scope suppresses previously started HTTP and websocket updates', () => {
  const latch = scopeLatch()
  const old = latch.snapshot()
  assert.equal(old(), true)
  latch.invalidate()
  assert.equal(old(), false)
  assert.equal(latch.snapshot()(), true)
})

test('transfer request uses only the unrounded ID from current authorized options, without changing attribution', () => {
  const current = [{ id: '9007199254740993' }]
  assert.deepEqual(transferBody(current[0].id, current), { staffId: '9007199254740993' })
  assert.equal(transferBody('9007199254740992', current), null)
  assert.equal(transferBody(current[0].id, []), null)
})
