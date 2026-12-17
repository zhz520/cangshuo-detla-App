import {adminId,cents} from '../../core/decimal.ts'
import {record,text} from '../../features/a4/contracts.ts'

export const ticketTitles={
  PENDING:'待异人复核',INVESTIGATE:'待调查',APPLIED:'已冲正',STALE:'经办权限已变',
  REJECTED:'已驳回',EXPIRED:'已过期',UNCONFIRMED:'需核查'
} as const
const findings=['INVESTIGATE','WRONG_CONTROL_AMOUNT','CHANNEL_CONFLICT'] as const
export type CorrectionExecutor='UNAVAILABLE'|'ISOLATED_FIXTURE'
type ReviewMode='NONE'|'INVESTIGATION_REJECT'|'CORRECTION_REVIEW'

function item(value:unknown){
  const t=record(value),state=text(t.state) as keyof typeof ticketTitles
  const finding=text(t.finding) as typeof findings[number]
  const own=t.ownTicket===true||t.ownTicket===1||t.ownTicket==='1'
  if(!Object.hasOwn(ticketTitles,state)||!findings.includes(finding)
    ||!own&&t.ownTicket!==false&&t.ownTicket!==0&&t.ownTicket!=='0')throw new TypeError()
  const correction=finding==='WRONG_CONTROL_AMOUNT'
  if((state==='PENDING'||state==='APPLIED')&&!correction||state==='INVESTIGATE'&&correction)throw new TypeError()
  return {state,finding,own,ticket:adminId(t.ticketId),action:adminId(t.originalId),
    note:text(t.reason),decision:t.decisionReason===null?'':text(t.decisionReason),day:t.businessDay===null?'':text(t.businessDay),
    posted:t.postedCents===null?null:cents(t.postedCents),bill:t.billCents===null?null:cents(t.billCents),
    red:t.redId===null?'':adminId(t.redId),blue:t.blueId===null?'':adminId(t.blueId)}
}
export type CorrectionTicket=ReturnType<typeof item>
export function ticketPage(value:unknown,expectedPage:number){
  const page=record(value)
  const executor=page.correctionExecutor??'UNAVAILABLE'
  if(page.page!==expectedPage||typeof page.hasMore!=='boolean'||!Array.isArray(page.items)||page.items.length>30
     ||(executor!=='UNAVAILABLE'&&executor!=='ISOLATED_FIXTURE'))throw new TypeError()
  return {more:page.hasMore,items:page.items.map(item),executor:executor as CorrectionExecutor}
}

/** A display gate only. The server revalidates evidence, custody and recusal. */
export function correctionReviewMode(ticket:CorrectionTicket,executor:CorrectionExecutor,canReview:boolean,accredited:boolean):ReviewMode{
  if(!canReview||ticket.own)return 'NONE'
  if(ticket.finding!=='WRONG_CONTROL_AMOUNT')return ticket.state==='INVESTIGATE'?'INVESTIGATION_REJECT':'NONE'
  return ticket.state==='PENDING'&&executor==='ISOLATED_FIXTURE'&&accredited&&ticket.posted!==null&&ticket.bill!==null
    ?'CORRECTION_REVIEW':'NONE'
}
