<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {formatCents} from '../../core/decimal.ts'
import {handoff,recorded,settlement,stateName,type Claim} from '../a13/partner.ts'
import {useRead} from '../a13/useRead.ts'
const {can,session}=useAdmin()
const {page,data,busy,error,go,load}=useRead('A15.read','/ops/settlements',settlement)
const view=ref<'months'|'claims'>('months')
const selected=ref<Claim|null>(null)
const feedback=ref('')
const policy=computed(()=>({maker:can('A15.write'),checker:can('A15.approve')}))
const visible=computed(()=>data.value?.[view.value])
function kindLabel(value:string):string{
  return ({BANK_INVOICE:'企业发票 / 对公',WITHHOLD:'个税代扣',REBATE:'抵扣金'} as Record<string,string>)[value]??value
}
function setView(v:'months'|'claims'):void{
  if(view.value!==v){view.value=v;selected.value=null;feedback.value='';if(page.value!==1)go(1)}
}
function handoffTitle(row:Claim):'初审'|'独立复核'|null{return handoff(row,policy.value)}
function show(r:Claim):void{
  if(data.value?.claims.items.includes(r)&&handoffTitle(r)){selected.value=r;feedback.value=''}
}
const summary=computed(()=>{
  const r=selected.value,actor=session.value?.actorId
  if(!r||!actor||!data.value?.claims.items.includes(r))return ''
  const stage=handoffTitle(r)
  if(!stage)return ''
  return ['推广结算移交（查询摘要，非付款指令）','当前协同管理员编号：'+actor,'工单：'+r.requestId+' / 阶段：'+stage,
    '俱乐部：'+r.clubId+' / 推广员：'+r.promoterId+' / 账期：'+r.period,'类型：'+kindLabel(r.kind),
    '金额（分）：'+r.amountCents+' / 税额（分）：'+r.taxCents,'状态：'+stateName(r.state),
    '请在已授权的独立审核端重新核对原始证据；不在此处签发、转账或改账。'].join('\n')
})
async function copy():Promise<void>{
  const value=summary.value,epoch=session.value?.epoch
  if(!value||epoch===undefined)return
  try{
    await navigator.clipboard.writeText(value)
    if(session.value?.epoch===epoch&&summary.value===value)feedback.value='已复制移交摘要。'
  }catch{if(session.value?.epoch===epoch&&summary.value===value)feedback.value='无法访问剪贴板，可选中摘要手动复制。'}
}
watch([()=>session.value?.epoch,()=>can('A15.write'),()=>can('A15.approve'),data],()=>{
  selected.value=null;feedback.value=''
},{flush:'sync'})
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><h1>推广月结与凭证</h1><button class="ui-btn" type="button" :disabled="busy" @click="load">刷新</button></header>
    <p class="ui-status">这里只读账务和独立核验结果，不办理转账、不上传付款凭证。</p>
    <nav class="ui-toolbar" aria-label="结算视图">
      <button class="ui-btn" type="button" :aria-pressed="view==='months'" @click="setView('months')">月度核算</button>
      <button class="ui-btn" type="button" :aria-pressed="view==='claims'" @click="setView('claims')">结算工单</button>
    </nav>
    <section class="ui-panel">
      <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
      <p v-if="busy" role="status" class="ui-status">正在读取…</p>
      <p v-else-if="visible && !visible.items.length" class="ui-empty">没有相关记录</p>
      <div v-else-if="data && view==='months'" class="ui-table-wrap">
        <table class="ui-table"><thead><tr><th scope="col">账期</th><th scope="col">俱乐部 / 推广员</th><th scope="col">收益（元）</th><th scope="col">退款（元）</th><th scope="col">扣罚（元）</th><th scope="col">释放（元）</th><th scope="col">净额（元）</th></tr></thead>
          <tbody><tr v-for="r in data.months.items" :key="[r.period,r.clubId,r.promoterId].join(':')">
            <td>{{ r.period }}</td><td>{{ r.clubId }} / {{ r.promoterId }}</td><td>{{ formatCents(r.earnedCents) }}</td><td>{{ formatCents(r.refundCents) }}</td>
            <td>{{ formatCents(r.penaltyCents) }}</td><td>{{ formatCents(r.releaseCents) }}</td><td>{{ formatCents(r.netCents) }}</td>
          </tr></tbody>
        </table>
      </div>
      <div v-else-if="data && view==='claims'" class="ui-table-wrap">
        <table class="ui-table"><thead><tr><th scope="col">工单 / 账期</th><th scope="col">俱乐部 / 推广员</th><th scope="col">类型 / 金额</th><th scope="col">状态</th><th scope="col">付款凭证</th><th scope="col">移交</th></tr></thead>
          <tbody><tr v-for="r in data.claims.items" :key="r.requestId">
            <td>{{ r.requestId }}<br>{{ r.period??'未记录账期' }}</td><td>{{ r.clubId }} / {{ r.promoterId }}</td>
            <td>{{ kindLabel(r.kind) }}<br>金额 ¥{{ formatCents(r.amountCents) }}<br>税 ¥{{ formatCents(r.taxCents) }}
              <small v-if="r.invoiceAttached"><br>已有发票索引</small></td>
            <td>{{ stateName(r.state) }}</td>
            <td v-if="recorded(r)"><strong>独立凭证已核验</strong><br>
              <small>{{ r.paymentRecordedAt }}</small><br><code class="partner-digest">{{ r.paymentEvidence }}</code>
            </td>
            <td v-else>{{ r.state==='PAID'?'凭证未核验，不确认到账':'—' }}</td>
            <td><button v-if="handoffTitle(r)" class="ui-btn" type="button" @click="show(r)">查看移交摘要</button><span v-else>—</span></td>
          </tr></tbody>
        </table>
      </div>
      <footer class="ui-toolbar partner-footer">
        <button type="button" class="ui-btn" :disabled="page<=1 || busy" @click="go(page-1)">上一页</button><span>第 {{ page }} 页</span>
        <button type="button" class="ui-btn" :disabled="!visible?.hasMore || busy" @click="go(page+1)">下一页</button>
      </footer>
    </section>
    <section v-if="summary" class="ui-panel" aria-label="独立审核移交摘要"><h2>独立审核移交</h2>
      <pre class="partner-summary">{{ summary }}</pre>
      <div class="ui-toolbar">
        <button class="ui-btn" type="button" @click="copy">复制摘要</button>
        <button class="ui-btn" type="button" @click="selected=null;feedback=''">关闭</button>
      </div>
      <p v-if="feedback" class="ui-status" role="status">{{ feedback }}</p>
    </section>
  </section>
</template>
<style scoped>
.partner-footer{margin-top:12px}
.partner-summary{font-family:inherit;white-space:pre-wrap;overflow-wrap:anywhere}
.partner-digest{overflow-wrap:anywhere}
h2{font-size:17px}
</style>
