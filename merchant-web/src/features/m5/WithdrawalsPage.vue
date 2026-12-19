<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { MerchantPath } from '../../core/api'
import { useMerchant } from '../../core/context'
import { ack, label, withdrawActions, withdrawals } from './contracts'
import { centsText, failureText, timeText, useAction, usePanel } from './useM5'
import WorkDialog from '../../ui/WorkDialog.vue'
import PanelFeedback from './PanelFeedback.vue'
import ActionFeedback from './ActionFeedback.vue'

const merchant=useMerchant()
const allowed=()=>merchant.can('withdraw.approve')
const queue=usePanel(signal=>merchant.api.get('/withdraws',{decode:withdrawals,signal}))
const action=useAction()
const keyword=ref(''),state=ref(''),method=ref('')
const visible=computed(()=>queue.data.value?.filter(item=>
  (!state.value||item.status===state.value)&&(!method.value||item.method===method.value)&&
  [item.withdrawId,item.playerId].some(id=>id.includes(keyword.value.trim())))??[])
type Row=ReturnType<typeof withdrawals>[number]
type Intent='auto'|'claim'|'reject'|'verify'
const selected=ref<string|null>(null),intent=ref<Intent|null>(null)
const row=computed(()=>queue.data.value?.find(item=>item.withdrawId===selected.value)??null)
const reason=ref(''), confirmed=ref(false), image=ref<string|null>(null), file=ref<File|null>(null)
let evidence: AbortController|undefined
const opening=ref(false)
function revokeImage(){
  evidence?.abort()
  if(image.value){merchant.releaseBlob(image.value);image.value=null}
  opening.value=false
}
function select(v:Row){
  revokeImage();selected.value=v.withdrawId;confirmed.value=false;reason.value='';intent.value=null;file.value=null
}
function reset(){revokeImage(); selected.value=null;intent.value=null;confirmed.value=false;reason.value='';file.value=null}
function refresh(){reset();void queue.load()}
onMounted(refresh)
onBeforeUnmount(reset)
function upload(e:Event){
  const picked=(e.target as HTMLInputElement).files?.item(0)??null
  if(picked&&(!['image/jpeg','image/png'].includes(picked.type)||picked.size===0||picked.size>2*1024*1024))
    {file.value=null;(e.target as HTMLInputElement).value='';action.reject('请选择不超过 2 MiB 的 PNG 或 JPEG 凭证。');return}
  file.value=picked
}
function submitFile(){
  const v=row.value
  if(!v||!file.value||!withdrawActions(v).upload||!action.beforeSubmit(allowed()))return
  const data=new FormData()
  data.append('file',file.value)
  action.submit('POST',`/withdraws/${v.withdrawId}/evidence`,{body:data,decode:ack},refresh,'凭证已提交，等待其他授权员工复核。')
}
async function showReceipt(){
  const v=row.value
  if(!v||!v.evidenceId||!withdrawActions(v).view||!allowed())return
  revokeImage()
  const request=evidence=new AbortController()
  opening.value=true
  try {
    const blob=await merchant.api.download(`/withdraws/${v.withdrawId}/evidence/${v.evidenceId}`,{
      signal:request.signal,contentTypes:['image/png','image/jpeg'],maxBytes:2*1024*1024,
    })
    if(!request.signal.aborted&&row.value?.withdrawId===v.withdrawId)
      image.value=merchant.leaseBlob(blob)
  } catch(e) {if(!request.signal.aborted)action.reject(failureText(e))}
  finally{if(evidence===request)opening.value=false}
}
function confirm(){
  const v=row.value, op=intent.value
  if(!v||!op||!confirmed.value||!withdrawActions(v)[op]||!action.beforeSubmit(allowed()))return
  const base:MerchantPath=`/withdraws/${v.withdrawId}`
  if (op==='verify') {
    if(!image.value||!v.evidenceId||!reason.value.trim())return action.reject('请先查阅凭证并填写真实的复核说明。')
    action.submit('POST',`${base}/manual-voucher`,{body:{mediaId:v.evidenceId,reason:reason.value.trim()},decode:ack},
      refresh,'既有提现凭证已复核，不会从本页面另发转账。')
  } else if(op==='claim'){
    action.submit('POST',`${base}/claim`,{decode:ack},refresh,'已认领凭证处理，不会从本页面发起转账。')
  } else {
    action.submit('POST',`${base}/approve`,{body:{approve:op==='auto',reason:reason.value.trim()||null},decode:ack},refresh,
      op==='auto'?'已提交渠道处理，到账结果待核验。':'已拒绝该笔提现申请。')
  }
}
const titles:Record<Intent,string>={auto:'提交渠道提现',claim:'认领凭证处理',reject:'拒绝提现',verify:'复核既有提现凭证'}
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><h1>达人提现</h1><button type="button" class="ui-btn" @click="refresh">刷新</button></header>
    <ActionFeedback v-if="!row" v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <PanelFeedback :state="queue.state.value" :error="queue.error.value" @reload="refresh"/>
    <article v-if="queue.data.value?.length" class="ui-panel">
      <div class="ui-toolbar">
        <input class="ui-input" type="search" v-model="keyword" maxlength="19" inputmode="numeric" autocomplete="off" placeholder="提现编号 / 达人 ID" aria-label="按提现编号或达人 ID 搜索">
        <select class="ui-input" v-model="state" aria-label="提现状态"><option value="">全部状态</option>
          <option v-for="s in new Set(queue.data.value.map(v=>v.status))" :key="s" :value="s">{{ label(s) }}</option></select>
        <select class="ui-input" v-model="method" aria-label="提现方式"><option value="">全部方式</option>
          <option v-for="m in new Set(queue.data.value.map(v=>v.method))" :key="m" :value="m">{{ label(m) }}</option></select>
        <button type="button" class="ui-btn ui-btn--quiet" @click="state='';method='';keyword=''">重置</button>
        <span>匹配 {{ visible.length }} / {{ queue.data.value.length }}</span>
      </div>
      <p v-if="!visible.length" class="ui-empty">没有符合条件的提现记录</p>
      <div v-else class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>提现编号</th><th>达人 ID</th><th>申请金额</th><th>方式</th><th>状态</th><th>操作</th></tr></thead>
        <tbody><tr v-for="item in visible" :key="item.withdrawId">
          <td>{{item.withdrawId}}</td><td>{{item.playerId}}</td><td>{{centsText(item.amountCents)}}</td>
          <td>{{label(item.method)}}</td><td>{{label(item.status)}}</td>
          <td><button class="ui-btn" type="button" :aria-pressed="selected===item.withdrawId" @click="select(item)">详情</button></td>
        </tr></tbody>
      </table></div>
    </article><p v-else-if="queue.state.value==='ready'" class="ui-empty">暂无提现记录</p>
    <WorkDialog v-if="row" :label="'提现 '+row.withdrawId" :busy="action.busy.value" @cancel="reset">
      <ActionFeedback v-bind="{error:action.error.value,note:'',canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
      <h3>达人 ID {{ row.playerId }}</h3>
      <p>{{centsText(row.amountCents)}} · {{label(row.method)}} · {{label(row.status)}}</p>
      <p v-if="row.claimStaffId">认领员工 {{row.claimStaffId}} · {{timeText(row.claimedAt)}}</p>
      <p v-if="row.reviewStaffId">复核员工 {{row.reviewStaffId}}</p>
      <p v-if="row.maskedAccount">脱敏收款提示 {{row.maskedAccount}}</p>
      <div class="ui-toolbar">
        <button v-if="withdrawActions(row).auto" class="ui-btn" type="button" @click="intent='auto';confirmed=false">审核提交渠道</button>
        <button v-if="withdrawActions(row).claim" class="ui-btn" type="button" @click="intent='claim';confirmed=false">认领凭证处理</button>
        <button v-if="withdrawActions(row).reject" class="ui-btn" type="button" @click="intent='reject';confirmed=false">拒绝申请</button>
        <button v-if="withdrawActions(row).view" class="ui-btn" type="button" :disabled="opening" @click="showReceipt">查看既有凭证</button>
        <button v-if="image&&withdrawActions(row).verify" class="ui-btn" type="button" @click="intent='verify';confirmed=false">复核凭证</button>
      </div>
      <form v-if="withdrawActions(row).upload" class="ui-toolbar" @submit.prevent="submitFile">
        <label>既有提现凭证 <input type="file" accept="image/png,image/jpeg" class="ui-input" @change="upload"></label>
        <button class="ui-btn" :disabled="!file||!action.beforeSubmit(allowed())">上传待异人复核</button>
      </form>
      <img v-if="image" class="m5-voucher" :src="image" alt="本笔提现凭证">
      <form v-if="intent" class="ui-panel withdraw-decision" @submit.prevent="confirm">
        <h3>{{titles[intent]}} · {{centsText(row.amountCents)}}</h3>
        <p v-if="intent==='claim'">认领后不可换人重付。此操作仅锁定凭证处理人。</p>
        <label v-if="intent!=='claim'">审核说明
          <textarea v-model="reason" class="ui-input" maxlength="255" :required="intent==='verify'"></textarea>
        </label>
        <label><input v-model="confirmed" type="checkbox"> 我已核对此笔提现与金额</label>
        <button class="ui-btn" :disabled="!confirmed||!action.beforeSubmit(allowed())">确认</button>
        <button class="ui-btn" type="button" @click="intent=null">返回</button>
      </form>
    </WorkDialog>
  </section>
</template>
<style scoped>
.withdraw-decision { display:grid; gap:10px; margin-top:14px; }
.ui-toolbar + form { margin-top:14px; }
.m5-voucher { display:block; max-width:min(100%,42rem);max-height:32rem;object-fit:contain; }
</style>
