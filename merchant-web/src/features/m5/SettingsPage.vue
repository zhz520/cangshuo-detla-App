<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useMerchant } from '../../core/context'
import { settingsSections } from '../../core/storeSignals.ts'
import { ack, closure, label, preferences } from './contracts'
import { useAction, usePanel } from './useM5'
import ActionFeedback from './ActionFeedback.vue'
import MerchantClosureConsent from './MerchantClosureConsent.vue'
import PanelFeedback from './PanelFeedback.vue'

const merchant=useMerchant()
const sections=computed(()=>settingsSections(merchant.session.value))
const canPush=computed(()=>sections.value.push)
const canPreview=computed(()=>sections.value.preview)
const canConsent=computed(()=>sections.value.consent)
const pref=usePanel(signal=>merchant.api.get('/push-preferences',{decode:preferences,signal}))
const closing=usePanel(signal=>merchant.api.get('/web/closure-preview',{decode:closure,signal}))
const action=useAction()
const enabled=ref(false),dnd=ref(false),start=ref(''),end=ref('')
type Settings=ReturnType<typeof preferences>
const chat=ref<Settings['categories'][string]|''>(''), dispatch=ref<Settings['categories'][string]|''>('')
const changed=computed(()=>{
  const p=pref.data.value
  return p && (p.enabled!==enabled.value || p.dnd!==dnd.value || p.start!==start.value || p.end!==end.value ||
    (p.categories.chat??'')!==chat.value || (p.categories.dispatch??'')!==dispatch.value)
})
const ready=()=>canPush.value&&pref.state.value==='ready'
async function refreshPref(){
  await pref.load()
  const result=pref.data.value
  if(!result)return
  enabled.value=result.enabled;dnd.value=result.dnd;start.value=result.start;end.value=result.end
  chat.value=result.categories.chat??'';dispatch.value=result.categories.dispatch??''
}
function save(){
  const from=pref.data.value
  if(!from||!action.beforeSubmit(ready()))return
  if(![start.value,end.value].every(x=>/^(?:[01][0-9]|2[0-3]):[0-5][0-9]$/.test(x)))return action.reject('请填写完整的北京时间。')
  const categories={...from.categories}
  if(merchant.can('cs.lock')) {if(chat.value)categories.chat=chat.value;else delete categories.chat}
  if(merchant.can('dispatch.write')) {if(dispatch.value)categories.dispatch=dispatch.value;else delete categories.dispatch}
  action.submit('PUT','/push-preferences',{decode:ack,body:{...from,categories,enabled:enabled.value,dnd:dnd.value,start:start.value,end:end.value}},
    ()=>void refreshPref(),'已保存本人门店推送偏好，不代表终端推送已送达。')
}
const liveLabel:Record<string,string>={
  orders:'未完结订单',originalRefundWindow:'原路退款窗口未结束',refunds:'未结退款',splits:'分账在途',
  paymentEvidence:'支付证据待补',outstanding:'存在待处理资金事项',complaints:'未结投诉',replacements:'换人协同未完结',
  assignments:'待交接订单',activeSupport:'在办客服会话',sending:'渠道发送待确认',withdrawals:'提现待处理',deposits:'押金未清',
  recovery:'存在追偿',promotion:'推广清算未完成',reserved:'抵扣金未释放',billConflict:'渠道账单冲突',
  openDispute:'未决争议',missingBill:'缺渠道账单',reconciliation:'三方对账未通过',financialAudit:'财务巡检未通过',
}
const alerts=[
  {value:'',name:'系统默认'},{value:'SOUND_VIBRATE',name:'声音与振动'},{value:'SILENT_BANNER',name:'静默通知'},
  {value:'OFF',name:'关闭'},{value:'VOICE_TTS',name:'语音提醒'},
] as const
onMounted(()=>{
  if(canPush.value)void refreshPref()
  if(canPreview.value)void closing.load()
})
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><h1>门店设置</h1></header>
    <ActionFeedback v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <article v-if="canPush" class="ui-panel">
      <div class="ui-toolbar"><h2>本人推送偏好</h2><button type="button" class="ui-btn" @click="refreshPref">刷新</button></div>
      <PanelFeedback :state="pref.state.value" :error="pref.error.value" @reload="refreshPref"/>
      <form v-if="pref.data.value" @submit.prevent="save">
        <fieldset><legend>通知</legend>
          <label><input v-model="enabled" type="checkbox" role="switch"> 接收通知</label>
          <label><input v-model="dnd" type="checkbox" role="switch"> 免打扰</label>
          <div class="ui-toolbar">
            <label>开始（北京时间） <input class="ui-input" v-model="start" type="time" required></label>
            <label>结束（北京时间） <input class="ui-input" v-model="end" type="time" required></label>
          </div>
        </fieldset>
        <div class="ui-toolbar">
          <label v-if="merchant.can('cs.lock')">客服消息
            <select class="ui-input" v-model="chat"><option v-for="item in alerts" :key="item.value" :value="item.value">{{item.name}}</option></select>
          </label>
          <label v-if="merchant.can('dispatch.write')">调度告警
            <select class="ui-input" v-model="dispatch"><option v-for="item in alerts" :key="item.value" :value="item.value">{{item.name}}</option></select>
          </label>
        </div>
        <div class="ui-toolbar">
          <button class="ui-btn ui-btn--primary" :disabled="!changed || !action.beforeSubmit(ready())">保存偏好</button>
          <span v-if="changed" class="ui-caption">更改尚未保存</span>
        </div>
      </form>
    </article>
    <MerchantClosureConsent v-if="canConsent"/>
    <article v-if="canPreview" class="ui-panel">
      <div class="ui-toolbar"><h2>闭店清退预检</h2><button class="ui-btn" type="button" @click="closing.load()">重新预检</button></div>
      <p v-if="closing.state.value==='loading'" role="status">正在核对</p>
      <template v-else-if="closing.data.value">
        <p class="ui-status">{{label(closing.data.value.state)}} · 本地只读核验</p>
        <ul v-if="closing.data.value.blockers.length">
          <li v-for="name in closing.data.value.blockers" :key="name">{{liveLabel[name]??'有事项尚待核验'}}</li>
        </ul>
        <p v-else>本次预检未列出阻塞。这不是最终清算或闭店审批。</p>
      </template>
      <p v-else class="ui-empty">当前无法核验清退状态。</p>
      <p>此页面只读，不会暂停接单或提交闭店。</p>
    </article>
  </section>
</template>
<style scoped>
form { display:grid; gap:14px; }
fieldset .ui-toolbar { margin-top:12px; }
fieldset { border:0; padding: .5rem 0; }
fieldset > label { margin-inline-end:1rem; }
</style>
