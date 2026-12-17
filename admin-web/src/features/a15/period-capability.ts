export function periodExecutor(value:unknown):'ISOLATED_FIXTURE'|'UNAVAILABLE' {
  return value==='ISOLATED_FIXTURE'?'ISOLATED_FIXTURE':'UNAVAILABLE'
}

export function readMarker(value:unknown):boolean|null {
  if(value===true||value===1||value==='1')return true
  if(value===false||value===0||value==='0')return false
  return null
}

interface ClaimState {
  period:string|null; kind:string; state:string; taxCents:string
  periodRecorded:boolean; distinctApplicant:boolean; liveReview:boolean; ownReview:boolean|null
  bank:boolean; tax:boolean
}

// These are affordances, not authority. Writes still recheck actor, source, month and evidence.
export function claimControls(executor:ReturnType<typeof periodExecutor>,r:ClaimState) {
  const scoped=!!r.period&&r.periodRecorded
  const deny=scoped&&r.distinctApplicant&&(
    r.kind==='BANK_INVOICE'&&r.state==='PENDING_INVOICE'||
    ['WITHHOLD','REBATE'].includes(r.kind)&&r.state==='PENDING_TAX')
  const local=scoped&&executor==='ISOLATED_FIXTURE'&&r.kind==='WITHHOLD'
  const reviewed=local&&r.state==='REVIEWED'&&r.liveReview
  const ready=r.bank&&(r.taxCents==='0'||r.tax)
  return {deny,approve:deny&&local,
    proof:reviewed&&r.ownReview===true&&!ready,settle:reviewed&&r.ownReview===false&&ready,
    waiting:reviewed}
}
