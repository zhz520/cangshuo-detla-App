type Decoder<T> = (source: unknown) => T
const invalid = (): never => { throw new Error('服务端响应不符合接口契约') }
export const decode = <T extends Record<string, Decoder<unknown>>>(spec: T) => (source: unknown):
  { [K in keyof T]: ReturnType<T[K]> } => {
    if (!source || typeof source !== 'object' || Array.isArray(source)) return invalid()
    const row = source as Record<string, unknown>
    return Object.fromEntries(Object.entries(spec).map(([k, read]) => [k, read(row[k])])) as
      { [K in keyof T]: ReturnType<T[K]> }
  }
export const str: Decoder<string> = v => typeof v === 'string' ? v : invalid()
export const flag: Decoder<boolean> = v => v === true || v === 1 || v === '1' ? true :
  v === false || v === 0 || v === '0' ? false : invalid()
export const list = <T>(read: Decoder<T>): Decoder<T[]> => v => Array.isArray(v) ? v.map(read) : invalid()
const optional = <T>(read: Decoder<T>): Decoder<T | null> => v => v == null ? null : read(v)
export const oneOf = <T extends string>(...allowed: T[]): Decoder<T> => v =>
  typeof v === 'string' && (allowed as string[]).includes(v) ? v as T : invalid()
const count: Decoder<number> = v => typeof v === 'number' && Number.isSafeInteger(v) && v >= 0 ? v : invalid()
const bps: Decoder<number> = v => count(v) <= 10000 ? count(v) : invalid()
export const money: Decoder<string> = v => typeof v === 'string' && /^(?:0|-?[1-9][0-9]{0,18})$/.test(v)
  && BigInt(v) >= -9223372036854775808n && BigInt(v) <= 9223372036854775807n ? v : invalid()
export const id: Decoder<string> = v => {
  const s = money(v)
  return s !== '0' && !s.startsWith('-') ? s : invalid()
}
const seq: Decoder<string> = v => {
  const s = money(v)
  return !s.startsWith('-') ? s : invalid()
}
export function positive(value: string) { try { return id(value) } catch { return null } }
const strings = list(str)
export const page = <T>(item: Decoder<T>) => decode({ items: list(item), page: count, hasMore: flag })
export const ack = decode({})
export const fileAck = decode({ mediaId: id })

export const finance = decode({
  account: decode({ availableCents: money, reservedCents: money }),
  ledger: list(decode({ seq, kind: str, deltaCents: money, balanceCents: money, heldCents: money, createdAt: str })),
  splits: list(decode({ orderId: id, maskedMerchant: optional(str), status: str, paidCents: money, rebateCents: money, returnedCents: money, restoredCents: money })),
  debts: list(decode({ orderId: id, name: str, dueCents: money, recoveredCents: money })),
})
export const recovery = page(decode({ postingId: id, orderId: id, playerId: id, name: str, chargedCents: money,
  recoveredCents: money, currentDueCents: money, postedAt: str }))
export const invoices = page(decode({ requestId: id, period: str, grossCents: money, discountCents: money, amountCents: money,
  submittedAt: str, state: oneOf('PENDING','PENDING_FINAL','REJECTED','AWAITING_TAX_PROVIDER','OFFLINE_DOCUMENT_REGISTERED') }))
export const health = (source: unknown): { status: 'UNKNOWN' } | { status: 'LOCAL_OBSERVED'; maxSharingBps: number; observedAt: string } => {
  const {status} = decode({status:oneOf('UNKNOWN','LOCAL_OBSERVED')})(source)
  return status === 'UNKNOWN' ? { status } :
    decode({status:oneOf('LOCAL_OBSERVED'),maxSharingBps:bps,observedAt:str})(source)
}
export const changes = page(decode({ requestId: id, category: oneOf('SUBJECT','SETTLEMENT','AUTHORIZATION'),
  reasonCode: oneOf('REGISTRATION_CHANGED','BANK_CHANGED','GRANT_EXPIRING','SUSPENDED'),
  status: oneOf('OPEN','REFERRED','DECLINED'), openedAt: str, handledAt: optional(str) }))
export const closure = decode({ state: str, blockers: strings })

export const withdrawal = decode({
  withdrawId:id, playerId:id, amountCents:money, status:str, method:str, evidenceId:optional(id),
  claimedAt:optional(str), claimStaffId:optional(id), reviewStaffId:optional(id),
  maskedAccount:optional(str), canUpload:flag, canVerify:flag,
})
export const withdrawals = list(withdrawal)
export function withdrawActions(row: Pick<ReturnType<typeof withdrawal>,'status'|'method'|'canUpload'|'canVerify'|'evidenceId'>) {
  const pending = row.status === 'PENDING_AUDIT'
  const claimed = row.status === 'MANUAL_CLAIMED'
  const proof = row.evidenceId !== null
  return {
    auto: pending && !proof && row.method === 'AUTO',
    claim: pending && !proof && row.method === 'MANUAL',
    reject: pending && !proof && (row.method === 'AUTO' || row.method === 'MANUAL'),
    upload: claimed && row.method === 'MANUAL' && row.canUpload && !proof,
    view: claimed && row.method === 'MANUAL' && proof,
    verify: claimed && row.method === 'MANUAL' && proof && row.canVerify,
  }
}
export const role = decode({ roleId:id,name:str,permissions:strings,pushEvents:strings,preset:flag,
  owner:flag,assignable:flag,editable:flag })
export const staff = decode({ staffId:id,name:str,status:str,dutyStatus:str,roleIds:list(id),owner:flag,self:flag,editable:flag })
export const editor = decode({ clubId:id,revision:str,grantable:strings,roles:list(role),staff:list(staff),
  catalog:list(decode({domain:str,code:str,label:str})),events:list(decode({code:str,label:str,needs:strings})) })
export const shifts = list(decode({ staffId:id,name:str,state:str,startAt:str,endAt:str }))
export const assignableRole = (r: Pick<ReturnType<typeof role>,'owner'|'assignable'>) => !r.owner && r.assignable
export const editableRole = (r: ReturnType<typeof role>) => assignableRole(r) && r.editable && !r.preset
export const editableStaff = (r: Pick<ReturnType<typeof staff>,'owner'|'self'|'status'|'editable'>) =>
  !r.owner && !r.self && r.editable && r.status === 'ACTIVE'
export function shift(start: string, end: string, now=Date.now()): {start:string;end:string} | null {
  const local = (v: string) => /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2})?$/.test(v) ?
    (v.length===16 ? v+':00' : v) : null
  const a=local(start),b=local(end)
  if (!a || !b) return null
  const first=Date.parse(a+'+08:00'),last=Date.parse(b+'+08:00')
  return Number.isFinite(first)&&Number.isFinite(last)&&first>now&&last>first&&last-first<=86400000 ?
    {start:a,end:b}:null
}

export const promotion = decode({
  promoterId:id, linkedClubId:id, code:str, entityType:str, status:str, levelName:str, lifetime:flag, shareBps:bps,
  clubs:list(decode({ sourceClubId:id,name:str,lifetime:flag,expiresAt:optional(str),earnedCents:money,
    monthCents:money,heldCents:money,settledCents:money,payableCents:money,frozenCents:money,recoveryCents:money })),
  statements:list(decode({sourceClubId:id,name:str,settleMonth:str,earnedCents:money,refundCents:money,
    penaltyCents:money,releaseCents:money,netCents:money})),
  requests:list(decode({requestId:id,sourceClubId:id,kind:str,state:str,amountCents:money,taxCents:money,
    settleMonth:optional(str),createdAt:str})),
})
export const alert = oneOf('VOICE_TTS','SOUND_VIBRATE','SILENT_BANNER','OFF')
const alertMap: Decoder<Record<string,ReturnType<typeof alert>>> = v => {
  if (!v || typeof v!=='object'||Array.isArray(v)) return invalid()
  return Object.fromEntries(Object.entries(v).map(([k,value])=>[k,alert(value)]))
}
const hm: Decoder<string> = v => /^(?:[01][0-9]|2[0-3]):[0-5][0-9](?::00)?$/.test(str(v)) ? str(v).slice(0,5) : invalid()
export const preferences = decode({ enabled:flag,dnd:flag,start:hm,end:hm,voice:flag,minCents:seq,
  games:strings,critical:flag,categories:alertMap })

const labels: Record<string,string> = {
  ACTIVE:'有效',SUSPENDED:'停职',INACTIVE:'已离职',ON_DUTY:'在岗',OFF_DUTY:'下班',OPEN:'待受理',
  REFERRED:'已转交平台',DECLINED:'未受理',SUBJECT:'主体变更',SETTLEMENT:'结算资料变更',
  AUTHORIZATION:'分账授权',REGISTRATION_CHANGED:'登记资料变更',BANK_CHANGED:'结算银行变更',GRANT_EXPIRING:'授权将到期',
  PLANNED:'待执行',STARTED:'执行中',PENDING:'待经办',PENDING_FINAL:'待复核',REJECTED:'未通过',
  AWAITING_TAX_PROVIDER:'待外部开票',OFFLINE_DOCUMENT_REGISTERED:'已登记开票文件（未核验税务渠道）',PENDING_AUDIT:'待审核',AUTO:'渠道自动',MANUAL:'人工凭证',
  MANUAL_CLAIMED:'已锁定处理人',AUTO_PENDING:'渠道待受理',AUTO_UNKNOWN:'渠道结果待确认',MANUAL_PAID:'凭证已复核',
  PENDING_TAX:'待平台审核',PENDING_INVOICE:'待凭证审核',REVIEWED:'已审核',CONVERTED:'已转抵扣金',
  REBATE:'转商业折扣抵扣金',BANK_INVOICE:'企业凭票申请',WITHHOLD:'个税代扣申请',SETTLING:'清退核验中',
  PROMO_CONVERSION:'推广佣金转抵扣金',SUCCESS:'已完成',
}
export const label = (key: string) => Object.hasOwn(labels,key) ? labels[key] : key
