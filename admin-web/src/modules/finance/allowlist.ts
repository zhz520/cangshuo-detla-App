const id='[1-9][0-9]{0,18}'
const pattern=(rest:string)=>new RegExp('^/ops/finance/'+rest+'$')
const summary=pattern('summary/'+id)
const tickets=pattern('tickets/'+id)
const files=pattern('files/'+id)
const payments=pattern('payments/'+id)
const paymentReview=pattern('payments/'+id+'/'+id+'/review')
const invoices=pattern('invoices/'+id+'/(?:review|register)')
const referralRead=pattern('claims/'+id+'/(?:invoice|files/(?:TRANSFER|TAX))')
const referralWrite=pattern('(?:levels/(?:0|'+id+')|(?:admissions|partners)/'+id+'|periods/'+id+'/'+id+'|claims/'+id+'/(?:review|proof|settle))')
const mutations=pattern('(?:fees/(?:0|'+id+')|(?:sharing|reconcile)/'+id+'|tickets/'+id+'(?:/'+id+'/review)?)')

export function allowed(method:'GET'|'POST',path:string): readonly string[] | undefined {
  if(method==='POST')return paymentReview.test(path)||mutations.test(path)||invoices.test(path)||referralWrite.test(path)?[]:undefined
  if(files.test(path)||referralRead.test(path))return []
  if(path==='/ops/finance/periods')return ['page']
  if(summary.test(path))return ['date']
  if(payments.test(path)||tickets.test(path))return ['page']
  return undefined
}
