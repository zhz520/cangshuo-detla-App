<script setup lang="ts">
import { onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { failureText } from './useM5'
const merchant=useMerchant(),busy=ref(false),error=ref(''),notice=ref('')
const password=ref(''),confirm=ref(false),choice=ref<'ACCEPT'|'DECLINE'|null>(null)
let active:AbortController|undefined
const statuses=['NONE','PENDING_OWNER','PENDING_VERIFIED_OWNER','DECLINED','EXPIRED','NOT_VERIFIABLE','SETTLING','NEW_ORDERS_PAUSED'] as const
type Status=typeof statuses[number]
const statusText:Record<Status,string>={
  NONE:'暂无平台清偿工单。',PENDING_OWNER:'平台已登记，等待本人决定。门店仍可正常营业。',
  PENDING_VERIFIED_OWNER:'已记录店主同意，待可信后端确认。门店仍正常接单，尚未进入清偿。',
  DECLINED:'您已拒绝本次工单。未停止下单。',EXPIRED:'工单已失效，未停止下单。',
  NEW_ORDERS_PAUSED:'已停止新订单。历史订单及售后仍可处理，尚未进入正式清偿或关店。',
  NOT_VERIFIABLE:'工单当前无法安全核验，未开放确认。',SETTLING:'已停止新增交易，正在清偿。历史订单和售后仍保留，尚未关店。',
}
function decode(value:unknown){
  if(!value||typeof value!=='object'||Array.isArray(value))throw new Error('工单内容异常')
  const v=value as Record<string,unknown>,status=v.status as Status
  if(!statuses.includes(status))throw new Error('工单状态异常')
  if(status!=='PENDING_OWNER')return {status,revision:'',ticketId:'',reason:''}
  if(typeof v.ticketId!=='string'||!(/^[1-9][0-9]{0,18}$/.test(v.ticketId))
    ||typeof v.revision!=='string'||!(/^[a-f0-9]{64}$/.test(v.revision))
    ||typeof v.reason!=='string'||v.reason.length>180)throw new Error('工单核验失败')
  return {status,revision:v.revision,ticketId:v.ticketId,reason:v.reason}
}
const data=shallowRef<ReturnType<typeof decode>>()
function allowed(){const s=merchant.session.value;return s?.owner===true&&!s.official&&merchant.can('rbac.manage')}
function reset(){password.value='';confirm.value=false;choice.value=null}
function clear(){active?.abort();active=undefined;data.value=undefined;busy.value=false;reset()}
async function load(){
  clear();error.value='';if(!allowed())return
  const controller=active=new AbortController();busy.value=true
  try{
    const result=await merchant.api.get('/web/closure-ticket',{decode,signal:controller.signal})
    if(!controller.signal.aborted){data.value=result;notice.value=''}
  }catch(e){if(!controller.signal.aborted)error.value=failureText(e)}
  finally{if(active===controller)busy.value=false}
}
watch(()=>merchant.session.value?.epoch,()=>{notice.value='';void load()},{immediate:true})
onBeforeUnmount(clear)
function choose(action:'ACCEPT'|'DECLINE'){reset();choice.value=action;error.value='';notice.value=''}
async function send(){
  const current=data.value, action=choice.value
  if(!allowed()||!current||current.status!=='PENDING_OWNER'||!action||busy.value||!confirm.value||!password.value)return
  active?.abort()
  const controller=active=new AbortController()
  error.value='';notice.value='';busy.value=true
  try{
    // No saved mutation, retry callback, localStorage or password in an auditable result.
    const pending=merchant.api.prepareWrite('POST','/web/closure-ticket/decision',{
      body:{action,stopNewOrders:action==='ACCEPT',revision:current.revision,currentPassword:password.value},
      decode:(raw)=>{
        if(!raw||typeof raw!=='object'||!('status' in raw)||!('ticketId' in raw)
          ||!(action==='ACCEPT'?raw.status==='PENDING_VERIFIED_OWNER'||raw.status==='SETTLING':raw.status==='DECLINED')
          ||raw.ticketId!==current.ticketId)
          throw new Error('凭证不匹配')
        return raw.status as 'PENDING_VERIFIED_OWNER'|'SETTLING'|'DECLINED'
      },
    })
    reset()
    const result=await pending.run(controller.signal)
    if(!controller.signal.aborted){notice.value=statusText[result];void load()}
  }catch(e){
    if(!controller.signal.aborted)error.value=failureText(e)+' 请先刷新工单确认状态。'
  }finally{if(active===controller){busy.value=false;reset()}}
}
</script>

<template>
  <article class="ui-panel">
    <header class="ui-page-head"><div><h2>平台清偿工单</h2><p>仅店主能确认。确认停单不等于关店。</p></div>
      <button class="ui-btn" :disabled="busy" type="button" @click="load">刷新</button></header>
    <p v-if="busy" class="ui-status" role="status">核验中…</p>
    <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
    <p v-if="data">{{statusText[data.status]}}</p>
    <template v-if="data?.status==='PENDING_OWNER'">
      <p>工单 {{data.ticketId}} · {{data.reason}}</p>
      <div v-if="!choice" class="ui-toolbar">
        <button class="ui-btn" type="button" :disabled="busy" @click="choose('DECLINE')">拒绝本次工单</button>
        <button class="ui-btn ui-btn--primary" type="button" :disabled="busy" @click="choose('ACCEPT')">同意停止新订单</button>
      </div>
      <form v-else class="closure-confirm" @submit.prevent="send">
        <p>{{choice==='ACCEPT'
          ?'确认会登记本人同意，只有可信后端核准后才会停止新订单。旧订单、退款和售后仍可处理，关店另需平台异人复核。'
          :'拒绝只处理本次工单，不会停止下单或变更资金。'}}</p>
        <label>当前店主账号密码 <input class="ui-input" v-model="password" type="password" autocomplete="current-password"
          required maxlength="72"/></label>
        <label><input v-model="confirm" type="checkbox" required/> 我已核实工单并确认上述操作</label>
        <div class="ui-toolbar">
          <button class="ui-btn" type="button" @click="reset">取消</button>
          <button class="ui-btn ui-btn--primary" :disabled="busy||!confirm||!password">确认{{choice==='ACCEPT'?'登记同意':'拒绝'}}</button>
        </div>
      </form>
    </template>
  </article>
</template>
<style scoped>
.closure-confirm{display:grid;gap:.75rem;margin-top:1rem;max-width:42rem}
.closure-confirm p{margin:0}
</style>
