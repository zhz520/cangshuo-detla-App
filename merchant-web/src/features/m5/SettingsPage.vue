<script setup lang="ts">
import ArtDateField from '../../ui/art/ArtDateField.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import ArtLoading from '../../ui/art/ArtLoading.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElSwitch } from 'element-plus/es/components/switch/index'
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
    <header class="art-card-header ui-page-head"><h1>门店设置</h1></header>
    <ActionFeedback v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <article v-if="canPush" class="art-card ui-panel">
      <div class="ui-toolbar"><h2>本人推送偏好</h2><ArtButton class="ui-btn" @click="refreshPref">刷新</ArtButton></div>
      <PanelFeedback :state="pref.state.value" :error="pref.error.value" @reload="refreshPref"/>
      <ArtForm v-if="pref.data.value" @submit.prevent="save">
        <fieldset><legend>通知</legend>
          <label><ElSwitch v-model="enabled"/> 接收通知</label>
          <label><ElSwitch v-model="dnd"/> 免打扰</label>
          <div class="ui-toolbar">
            <ArtDateField label="开始（北京时间）" v-model="start" type="time" required/>
            <ArtDateField label="结束（北京时间）" v-model="end" type="time" required/>
          </div>
        </fieldset>
        <div class="ui-toolbar">
          <label v-if="merchant.can('cs.lock')">客服消息
            <ElSelect class="art-select" v-model="chat" :empty-values="[null,undefined]"><ElOption v-for="item in alerts" :key="item.value" :value="item.value" :label="item.name"/></ElSelect>
          </label>
          <label v-if="merchant.can('dispatch.write')">调度告警
            <ElSelect class="art-select" v-model="dispatch" :empty-values="[null,undefined]"><ElOption v-for="item in alerts" :key="item.value" :value="item.value" :label="item.name"/></ElSelect>
          </label>
        </div>
        <div class="ui-toolbar">
          <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="!changed || !action.beforeSubmit(ready())" :loading="action.busy.value">保存偏好</ArtButton>
          <span v-if="changed" class="ui-caption">更改尚未保存</span>
        </div>
      </ArtForm>
    </article>
    <MerchantClosureConsent v-if="canConsent"/>
    <article v-if="canPreview" class="art-card ui-panel">
      <div class="ui-toolbar"><h2>闭店清退预检</h2><ArtButton class="ui-btn" @click="closing.load()">重新预检</ArtButton></div>
      <ArtLoading v-if="closing.state.value==='loading'"/>
      <template v-else-if="closing.data.value">
        <p class="ui-status">{{label(closing.data.value.state)}} · 仅供核对</p>
        <ul v-if="closing.data.value.blockers.length">
          <li v-for="name in closing.data.value.blockers" :key="name">{{liveLabel[name]??'有事项尚待核验'}}</li>
        </ul>
        <p v-else>本次预检未列出阻塞。这不是最终清算或闭店审批。</p>
      </template>
      <ArtEmpty v-else>当前无法核验清退状态。</ArtEmpty>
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
