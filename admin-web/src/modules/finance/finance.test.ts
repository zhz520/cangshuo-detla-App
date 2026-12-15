import test from 'node:test'
import assert from 'node:assert/strict'
import {createHash} from 'node:crypto'
import {privateCopy} from './privateFile.ts'
import {allowed} from './allowlist.ts'
import {asYuan,summaryLine,summaryCsv} from './summary.ts'

test('financial browser routes are typed, anchored, and do not proxy legacy lab actions',()=>{
  assert.deepEqual(allowed('POST','/ops/finance/fees/0'),[])
  assert.deepEqual(allowed('GET','/ops/finance/payments/2'),['page'])
  assert.deepEqual(allowed('POST','/ops/finance/payments/2/3/review'),[])
  assert.equal(allowed('GET','/ops/finance/payments/2/3/review'),undefined)
  assert.equal(allowed('POST','/ops/finance/payments/2/3/activate'),undefined)
  assert.equal(allowed('POST','/ops/finance/payments/2/3/review?enable=1'),undefined)
  assert.deepEqual(allowed('GET','/ops/finance/tickets/2'),['page'])
  assert.deepEqual(allowed('POST','/ops/finance/tickets/2/100/review'),[])
  assert.deepEqual(allowed('GET','/ops/finance/summary/2'),['date'])
  for (const path of ['/ops/finance/tickets/1/2','/ops/finance/tickets/0','/ops/finance/exceptions/2/propose',
    '/ops/finance/reconcile/0','/ops/finance/fees/03','/ops/finance/fees/3?target=2','/ops/finance/summary/2'])
    assert.equal(allowed('POST',path),undefined,path)
})
test('summary stays exact beyond signed long totals; arbitrary labels never enter CSV',()=>{
  const row={leg:'PAY',accountType:'WX_FUNDS',entryCount:'3',positiveCents:'92233720368547758090',
    negativeCents:'-9007199254740991',netCents:'92224713169293017099'}
  assert.equal(asYuan(row.positiveCents),'922337203685477580.90')
  assert.match(summaryCsv('2','2026-12-14',[summaryLine(row)]),/92233720368547758090,-9007199254740991/)
  assert.throws(()=>summaryLine({...row,netCents:'0'}))
  for (const leg of ['=1+1','PAY\r\n','-PAY','@TRANSFER','PAY,123'])assert.throws(()=>summaryLine({...row,leg}))
})
test('invoice PDF copies are scoped to attachment-only, exact hashed bytes',async()=>{
  const pdf=Buffer.from('%PDF-1.4\n'+'.'.repeat(120)+'\n%%EOF\n')
  const v={file:pdf.toString('base64'),digest:createHash('sha256').update(pdf).digest('hex'),
    mime:'application/pdf',filename:'invoice.pdf'}
  const blob=await privateCopy(v,true)
  assert.equal(blob.type,'application/octet-stream')
  assert.deepEqual(Buffer.from(await blob.arrayBuffer()),pdf)
  await assert.rejects(()=>privateCopy(v))
  await assert.rejects(()=>privateCopy({...v,filename:'untrusted.pdf'},true))
  await assert.rejects(()=>privateCopy({...v,digest:'0'.repeat(64)},true))
})
