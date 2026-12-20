<script setup lang="ts">
import ArtRequiredCheck from '../../ui/art/ArtRequiredCheck.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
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
  PENDING_VERIFIED_OWNER:'店主已同意，待核准。门店仍正常接单，尚未进入清偿。',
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
  <article class="art-card ui-panel">
    <header class="art-card-header ui-page-head"><div><h2>平台清偿工单</h2><p>仅店主能确认。确认停单不等于关店。</p></div>
      <ArtButton class="ui-btn" :disabled="busy" @click="load">刷新</ArtButton></header>
    <ArtLoading v-if="busy"/>
    <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <ElAlert v-if="error" class="ui-error" type="error" :closable="false"><template #title>{{error}}</template></ElAlert>
    <p v-if="data">{{statusText[data.status]}}</p>
    <template v-if="data?.status==='PENDING_OWNER'">
      <p>工单 {{data.ticketId}} · {{data.reason}}</p>
      <div v-if="!choice" class="ui-toolbar">
        <ArtButton class="ui-btn" :disabled="busy" @click="choose('DECLINE')">拒绝本次工单</ArtButton>
        <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="busy" @click="choose('ACCEPT')">同意停止新订单</ArtButton>
      </div>
      <ArtForm v-else class="closure-confirm" @submit.prevent="send">
        <p>{{choice==='ACCEPT'
          ?'确认后登记本人同意，核准后才会停止新订单。旧订单、退款和售后仍可处理，关店另需平台异人复核。'
          :'拒绝只处理本次工单，不会停止下单或变更资金。'}}</p>
        <label>当前店主账号密码 <ElInput class="art-input" v-model="password" type="password" autocomplete="current-password"
          required maxlength="72"/></label>
        <ArtRequiredCheck v-model="confirm">我已核实工单并确认上述操作</ArtRequiredCheck>
        <div class="ui-toolbar">
          <ArtButton class="ui-btn" @click="reset">取消</ArtButton>
          <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="busy||!confirm||!password">确认{{choice==='ACCEPT'?'登记同意':'拒绝'}}</ArtButton>
        </div>
      </ArtForm>
    </template>
  </article>
</template>
<style scoped>
.closure-confirm{display:grid;gap:.75rem;margin-top:1rem;max-width:42rem}
.closure-confirm p{margin:0}
</style>
