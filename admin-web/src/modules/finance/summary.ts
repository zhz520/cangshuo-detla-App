import {adminId} from '../../core/decimal.ts'
import {record,text} from '../../features/a4/contracts.ts'
function checked(value:unknown,pattern:RegExp){
  const s=text(value)
  if(!pattern.test(s))throw new TypeError()
  return s
}
const code=/^[A-Z][A-Z0-9_]{0,63}$/
const amount=/^(?:0|-?[1-9][0-9]{0,63})$/
export function asYuan(cents:string){
  const n=BigInt(checked(cents,amount)),v=n<0n?-n:n
  return (n<0n?'-':'')+v/100n+'.'+String(v%100n).padStart(2,'0')
}
export function summaryLine(value:unknown){
  const v=record(value)
  const positiveCents=checked(v.positiveCents,amount),negativeCents=checked(v.negativeCents,amount),netCents=checked(v.netCents,amount)
  if(BigInt(positiveCents)<0n||BigInt(negativeCents)>0n||BigInt(positiveCents)+BigInt(negativeCents)!==BigInt(netCents))throw new TypeError()
  return {leg:checked(v.leg,code),accountType:checked(v.accountType,code),entryCount:checked(v.entryCount,/^[1-9][0-9]{0,19}$/),
    positiveCents,negativeCents,netCents}
}
export function summaryCsv(club:string,day:string,rows:readonly ReturnType<typeof summaryLine>[]){
  const id=adminId(club),date=checked(day,/^\d{4}-\d{2}-\d{2}$/)
  return ['俱乐部编号,账日,业务,科目,笔数,增加分,减少分,净变动分',...rows.map(row=>{
    const r=summaryLine(row)
    return [id,date,r.leg,r.accountType,r.entryCount,r.positiveCents,r.negativeCents,r.netCents].join(',')
  })].join('\r\n')+'\r\n'
}
