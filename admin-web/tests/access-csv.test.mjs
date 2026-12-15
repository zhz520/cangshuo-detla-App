import test from 'node:test'
import assert from 'node:assert/strict'
import { csvLine } from '../src/features/compliance/accessCsv.ts'

test('audit CSV treats formulas, control prefixes, and long actor IDs as literal cells',()=>{
  for(const raw of ['=1+1','+23','-9','@name',' \t=1','\rname','\nvalue','\ttext','9223372036854775807'])
    assert.equal(csvLine([raw]),'"'+"'"+raw+'"')
})

test('audit CSV escapes quotes and commas without generating extra cells or adding a BOM',()=>{
  assert.equal(csvLine(['a"b','c,d','行\n内','A12.read','']),'"a""b","c,d","行\n内","A12.read",""')
  assert.equal(csvLine(['"=1","next"']), '"""=1"",""next"""')
})
