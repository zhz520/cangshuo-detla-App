import assert from 'node:assert/strict'
import { test } from 'node:test'
import { combinesStatusAndReset, isOrdinaryStatus } from '../src/modules/manage/accountEdit.ts'

test('regular user editing does not present A3-B suspension or ban as ordinary active or frozen state', () => {
  for (const state of ['ACTIVE', 'FROZEN'])
    assert.equal(isOrdinaryStatus(state), true)
  for (const state of ['PLAT_PAUSED', 'PLAT_BANNED', 'DELETED', 'UNKNOWN'])
    assert.equal(isOrdinaryStatus(state), false)
})

test('existing user status changes and ordinary credential resets are separate operations', () => {
  for (const [before, after] of [['ACTIVE', 'FROZEN'], ['FROZEN', 'ACTIVE']]) {
    assert.equal(combinesStatusAndReset(true, before, after, true), true)
    assert.equal(combinesStatusAndReset(true, before, after, false), false)
    assert.equal(combinesStatusAndReset(true, before, before, true), false)
  }
  assert.equal(combinesStatusAndReset(false, 'ACTIVE', 'FROZEN', true), false)
})
