import {cursor} from '../../core/decimal.ts'
export type RestrictionScope='PERSON'|'DEVICE'
type BlockReason='FRAUD'|'HARASSMENT'|'PROHIBITED_CONTENT'
export interface RestrictionChoice {
  readonly target:string
  readonly revision:string
  readonly blocked:boolean
  readonly scope:RestrictionScope
}
function text(v:unknown){
  if(typeof v!=='string')throw new TypeError()
  return v
}
export function restrictionChoice(target:string,revision:string,value:Record<string,unknown>):RestrictionChoice{
  if(!/^BLOCK:[a-f0-9]{12}$/.test(target)||target!=='BLOCK:'+text(value.alias)||cursor(revision)==='0'||
    (value.scope!=='PERSON'&&value.scope!=='DEVICE')||
    (value.blocked!==true&&value.blocked!==false&&value.blocked!==1&&value.blocked!==0))throw new TypeError()
  return {target,revision,scope:value.scope,blocked:value.blocked===true||value.blocked===1}
}
export function restrictionDraft(input:{shortId:string;scope:RestrictionScope;reason:string;selected:RestrictionChoice|null},
  visible:readonly RestrictionChoice[]){
  if(!/^[0-9]{7,8}$/.test(input.shortId)||(input.scope!=='PERSON'&&input.scope!=='DEVICE'))throw new TypeError()
  const selected=input.selected
  if(selected){
    const matches=visible.filter(row=>row.target===selected.target)
    if(matches.length!==1||!matches.some(row=>row.revision===selected.revision&&row.scope===selected.scope&&row.blocked===selected.blocked)
      ||selected.scope!==input.scope)throw new TypeError()
  }
  const blocked=selected?!selected.blocked:true
  const reasons=new Set<string>(['FRAUD','HARASSMENT','PROHIBITED_CONTENT'])
  if(blocked&&!reasons.has(input.reason))throw new TypeError()
  const reason=blocked?input.reason as BlockReason:'REVOKE' as const
  const masked=input.shortId.slice(0,2)+'···'+input.shortId.slice(-2)
  const scopeLabel=input.scope==='PERSON'?'实名关联':'已验证推送登记'
  return {
    expected:selected?.revision??'0',
    target:selected?.target??'NEW',
    value:{targetRef:selected?.target??null,scope:input.scope,bossShortId:input.shortId,blocked,reason},
    label:(blocked?'限制发送':'解除发送限制')+' · '+scopeLabel+' · '+masked+
      (selected?' · '+selected.target+' / v'+selected.revision:' · 新建'),
  }
}
