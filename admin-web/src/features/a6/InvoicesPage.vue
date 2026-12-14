<script setup lang="ts">
import {computed,onMounted,ref,shallowRef} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeInvoiceProposals,decodeInvoices,expectedReceipt,mayReview,money,stateLabel} from '../a4/contracts.ts'
import {useFinanceRead,useFinanceWrite} from '../a4/useFinance.ts'
import PageControls from '../a4/PageControls.vue'
import WriteStatus from '../a4/WriteStatus.vue'
const {api,can}=useAdmin()
const queuePage=ref(1),proposalPage=ref(1)
const queue=useFinanceRead((page:number,signal)=>api.get('/ops/invoices',{query:{page},signal,decode:value=>{
  const data=decodeInvoices(value)
  if(data.page!==page) throw new TypeError()
  return data
}}))
const proposals=useFinanceRead((page:number,signal)=>api.get('/ops/invoices/proposals',{query:{page},signal,decode:value=>{
  const data=decodeInvoiceProposals(value)
  if(data.page!==page) throw new TypeError()
  return data
}}))
type Invoice=ReturnType<typeof decodeInvoices>['items'][number]
type Proposal=ReturnType<typeof decodeInvoiceProposals>['items'][number]
const selected=shallowRef<Invoice>(),checked=ref(false)
function stopEditing(){selected.value=undefined;checked.value=false}
function loadQueue(page:number) { stopEditing();queuePage.value=page;void queue.load(page) }
function loadProposals(page:number) { proposalPage.value=page;void proposals.load(page) }
function refresh(){loadQueue(queuePage.value);loadProposals(proposalPage.value)}
const write=useFinanceWrite(refresh)
const currentQueue=computed(()=>new Map(queue.result.value?.items.map(row=>[row.requestId,row])))
function quote(row:Invoice) {
  return '申请 #'+row.requestId+'、俱乐部 #'+row.clubId+'、账期 '+row.period+'，分账毛额 '+money(row.grossCents)+
    '、折扣 '+money(row.discountCents)+'、本次申请净额 '+money(row.amountCents)+'。'
}
function edit(row:Invoice) {
  if(write.locked.value||!can('A6.write')||!['PENDING','REJECTED'].includes(row.state)) return
  selected.value=row;checked.value=false
}
function propose() {
  const row=selected.value
  if(!checked.value||!row||currentQueue.value.get(row.requestId)!==row) return
  write.prepare('经办：'+quote(row)+'按已核对折扣提交异人复核，不开具发票。','A6.write',()=>
    api.prepareWrite('POST',`/ops/invoices/${row.requestId}/proposals`,
      {decode:expectedReceipt(row.requestId,'PENDING'),body:{discountReviewed:true}}))
  stopEditing()
}
function review(row:Proposal,approve:boolean) {
  if(!mayReview(row,can('A6.approve'))) return
  const invoice=currentQueue.value.get(row.targetId)
  if(!invoice || invoice.state!=='PENDING_FINAL') return
  write.prepare((approve?'通过':'驳回')+'复核单 #'+row.proposalId+'：'+quote(invoice)+
    (approve?'通过后仅进入待税务服务，仍未开票。':''),'A6.approve',()=>
    api.prepareWrite('POST',`/ops/invoices/proposals/${row.proposalId}/review`,
      {decode:expectedReceipt(row.targetId,approve?'AWAITING_TAX_PROVIDER':'REJECTED',row.proposalId),body:{approve}}))
}
onMounted(refresh)
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>平台发票审核</h1><p>复核已核验账期的折扣和净额。即使通过，也只是待税务服务，不代表开票或付款。</p></div>
      <button type="button" class="ui-btn" @click="refresh">刷新</button>
    </header>
    <WriteStatus :phase="write.phase.value" :label="write.intent.value?.label" :error="write.error.value" :notice="write.notice.value"
      @send="write.send" @cancel="write.cancel" @verify="write.verify"/>
    <section v-if="selected&&can('A6.write')" class="ui-panel" aria-label="经办折扣核对">
      <h2>核对折扣与净额</h2><p>{{quote(selected)}}</p>
      <form class="ui-toolbar" @submit.prevent="propose">
        <label><input v-model="checked" type="checkbox" required> 我已核对账期、毛额、折扣与申请净额。</label>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="!checked||write.locked.value">核对经办内容</button>
        <button class="ui-btn" type="button" @click="stopEditing">取消</button>
      </form>
    </section>
    <section class="ui-panel" aria-label="商家发票申请">
      <h2>申请账期与金额</h2>
      <p v-if="queue.loading.value" class="ui-skeleton" role="status">正在读取账期金额……</p>
      <p v-else-if="queue.error.value" class="ui-error" role="alert">{{queue.error.value}}</p>
      <template v-else-if="queue.result.value">
        <p v-if="!queue.result.value.items.length" class="ui-empty">本页没有发票申请。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">申请编号 / 俱乐部</th><th scope="col">账期</th><th scope="col">毛额</th><th scope="col">折扣</th>
          <th scope="col">净额</th><th scope="col">提交时间</th><th scope="col">状态</th><th v-if="can('A6.write')" scope="col">经办</th>
        </tr></thead><tbody><tr v-for="row in queue.result.value.items" :key="row.requestId">
          <td>{{row.requestId}} / {{row.clubId}}</td><td>{{row.period}}</td><td>{{money(row.grossCents)}}</td><td>{{money(row.discountCents)}}</td>
          <td>{{money(row.amountCents)}}</td><td>{{row.submittedAt}}</td><td>{{stateLabel(row.state)}}</td>
          <td v-if="can('A6.write')"><button v-if="row.state==='PENDING'||row.state==='REJECTED'" :disabled="write.locked.value"
            class="ui-btn" type="button" @click="edit(row)">{{row.state==='REJECTED'?'重新核对':'核对折扣'}}</button><span v-else>无可用操作</span></td>
        </tr></tbody></table></div>
        <PageControls :page="queuePage" :has-more="queue.result.value.hasMore" :loading="queue.loading.value" @change="loadQueue"/>
      </template>
    </section>
    <section class="ui-panel" aria-label="发票异人复核">
      <h2>异人复核队列</h2>
      <p v-if="can('A6.approve')">先在上方按申请编号找到对应账期金额，再在此复核。本人的经办须回避。</p>
      <p v-if="proposals.loading.value" class="ui-skeleton" role="status">正在读取复核队列……</p>
      <p v-else-if="proposals.error.value" class="ui-error" role="alert">{{proposals.error.value}}</p>
      <template v-else-if="proposals.result.value">
        <p v-if="!proposals.result.value.items.length" class="ui-empty">本页没有复核记录。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">复核单 / 对应申请</th><th scope="col">经办确认</th><th scope="col">提交 / 复核时间</th><th scope="col">状态</th><th scope="col">复核</th>
        </tr></thead><tbody><tr v-for="row in proposals.result.value.items" :key="row.proposalId">
          <td>{{row.proposalId}} / {{row.targetId}}</td><td>经办已确认折扣</td>
          <td>{{row.createdAt}}<br v-if="row.decidedAt">{{row.decidedAt}}</td><td>{{stateLabel(row.state)}}</td>
          <td>
            <template v-if="mayReview(row,can('A6.approve'))">
              <div v-if="currentQueue.get(row.targetId)?.state==='PENDING_FINAL'" class="ui-toolbar">
                <button class="ui-btn" type="button" :disabled="write.locked.value" @click="review(row,true)">审核通过</button>
                <button class="ui-btn ui-btn--danger" type="button" :disabled="write.locked.value" @click="review(row,false)">驳回</button>
              </div>
              <span v-else>先在上方找到待复核的原申请</span>
            </template>
            <span v-else-if="row.ownProposal&&row.state==='PENDING'">本人经办，须回避</span><span v-else>无可用操作</span>
          </td>
        </tr></tbody></table></div>
        <PageControls :page="proposalPage" :has-more="proposals.result.value.hasMore" :loading="proposals.loading.value" @change="loadProposals"/>
      </template>
    </section>
  </article>
</template>
