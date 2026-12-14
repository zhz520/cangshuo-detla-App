<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeFees,decodeFeeProposals,feeInput,feeLabel,feeTarget,mayReview,stateLabel,expectedReceipt} from './contracts.ts'
import {useFinanceRead,useFinanceWrite} from './useFinance.ts'
import PageControls from './PageControls.vue'
import WriteStatus from './WriteStatus.vue'

const {api,can}=useAdmin()
const feePage=ref(1),proposalPage=ref(1)
const loans=useFinanceRead((page:number,signal)=>api.get('/ops/fees',{decode:decodeFees,query:{page},signal}))
const proposals=useFinanceRead((page:number,signal)=>api.get('/ops/fees/proposals',{decode:decodeFeeProposals,query:{page},signal}))
function loadFees(page:number){feePage.value=page;void loans.load(page)}
function loadProposals(page:number){proposalPage.value=page;void proposals.load(page)}
function refresh(){loadFees(feePage.value);loadProposals(proposalPage.value)}
const write=useFinanceWrite(refresh)
const target=ref('0'),desired=ref(''),inherited=ref(false),inputError=ref('')
function select(id:string,bps:number|null) {
  target.value=id;desired.value=bps?.toString()??'';inherited.value=false;inputError.value=''
}
function propose() {
  inputError.value=''
  try {
    const subject=feeTarget(target.value),basis=feeInput(desired.value,subject,inherited.value)
    const subjectLabel=subject==='0'?'全局默认':('俱乐部 #'+subject)
    write.prepare('经办：'+subjectLabel+' → '+(basis===null?'继承全局默认':feeLabel(basis))+'。本次仅提交异人复核，不立即生效。',
      'A4.write',()=>api.prepareWrite('POST',`/ops/fees/${subject}/proposals`,{decode:expectedReceipt(subject,'PENDING'),body:{feeBps:basis}}))
  } catch {inputError.value='请输入有效俱乐部编号与 0–10000 的整数基点；全局值不能继承。'}
}
type Proposal=ReturnType<typeof decodeFeeProposals>['items'][number]
function review(row:Proposal,approve:boolean) {
  if(!mayReview(row,can('A4.approve'))) return
  const targetLabel=row.targetId==='0'?'全局默认':('俱乐部 #'+row.targetId)
  write.prepare((approve?'通过':'驳回')+'费率申请 #'+row.proposalId+'：'+targetLabel+
    ' → '+(row.feeBps===null?'继承全局默认':feeLabel(row.feeBps))+'。以服务端重新核查为准。',
    'A4.approve',()=>api.prepareWrite('POST',`/ops/fees/proposals/${row.proposalId}/review`,
      {decode:expectedReceipt(row.targetId,approve?'APPROVED':'REJECTED',row.proposalId),body:{approve}}))
}
onMounted(refresh)
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>费率与授权巡检</h1><p>管理全局默认与单店费率。经办提交后须由另一位有权人员复核。</p></div>
      <button class="ui-btn" type="button" @click="refresh">刷新</button>
    </header>
    <section v-if="can('A4.write')" class="ui-panel" aria-label="经办费率变更">
      <h2>经办变更</h2>
      <form class="ui-toolbar" @submit.prevent="propose">
        <label>俱乐部编号（0 = 全局） <input v-model="target" :disabled="write.locked.value" class="ui-input" type="text" inputmode="numeric" maxlength="19" required></label>
        <label><input v-model="inherited" :disabled="write.locked.value" type="checkbox"> 单店继承全局默认</label>
        <label>目标费率（bps） <input v-model="desired" :disabled="inherited || write.locked.value" class="ui-input" type="text" inputmode="numeric" maxlength="5" :required="!inherited"></label>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="write.locked.value">核对经办内容</button>
      </form>
      <p v-if="inputError" class="ui-error" role="alert">{{inputError}}</p>
    </section>
    <WriteStatus :phase="write.phase.value" :label="write.intent.value?.label" :error="write.error.value" :notice="write.notice.value"
      @send="write.send" @cancel="write.cancel" @verify="write.verify"/>
    <section class="ui-panel" aria-label="费率复核申请">
      <h2>费率申请</h2>
      <p v-if="proposals.loading.value" class="ui-skeleton" role="status">正在读取申请……</p>
      <p v-else-if="proposals.error.value" class="ui-error" role="alert">{{proposals.error.value}}</p>
      <template v-else-if="proposals.result.value">
        <p v-if="!proposals.result.value.items.length" class="ui-empty">本页没有申请。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">编号</th><th scope="col">目标</th><th scope="col">建议费率</th><th scope="col">提交 / 复核时间</th><th scope="col">状态</th><th scope="col">处理</th>
        </tr></thead><tbody><tr v-for="row in proposals.result.value.items" :key="row.proposalId">
          <td>{{row.proposalId}}</td><td>{{row.targetId==='0'?'全局默认':row.targetId}}</td>
          <td>{{row.feeBps===null?'继承全局':feeLabel(row.feeBps)}}</td><td>{{row.createdAt}}<br v-if="row.decidedAt">{{row.decidedAt}}</td>
          <td>{{stateLabel(row.state)}}</td><td>
            <div v-if="mayReview(row,can('A4.approve'))" class="ui-toolbar">
              <button type="button" class="ui-btn" :disabled="write.locked.value" @click="review(row,true)">审核通过</button>
              <button type="button" class="ui-btn ui-btn--danger" :disabled="write.locked.value" @click="review(row,false)">驳回</button>
            </div><span v-else-if="row.ownProposal&&row.state==='PENDING'">本人经办，须回避</span><span v-else>无可用操作</span>
          </td>
        </tr></tbody></table></div>
        <PageControls :page="proposalPage" :has-more="proposals.result.value.hasMore" :loading="proposals.loading.value" @change="loadProposals"/>
      </template>
    </section>
    <section class="ui-panel" aria-label="当前费率与巡检盘点">
      <h2>现有费率与历史巡检</h2>
      <p v-if="loans.loading.value" class="ui-skeleton" role="status">正在读取费率……</p>
      <p v-else-if="loans.error.value" class="ui-error" role="alert">{{loans.error.value}}</p>
      <template v-else-if="loans.result.value">
        <p>全局默认：<strong>{{feeLabel(loans.result.value.defaultBps)}}</strong>
          <button v-if="can('A4.write')" type="button" class="ui-btn" :disabled="write.locked.value" @click="select('0',loans.result.value.defaultBps)">经办全局费率</button>
        </p>
        <p>以下是配置和历史记录，不代表当前已获分账授权。即时核验只能由独立签名岗位按运维流程处理，可交接俱乐部编号、上次结果和时间。</p>
        <p v-if="!loans.result.value.items.length" class="ui-empty">本页没有俱乐部记录。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">俱乐部</th><th scope="col">费率</th><th scope="col">历史核验 / 上限</th><th scope="col">微信支付配置 / 熔断</th>
          <th scope="col">待处置超龄</th><th v-if="can('A4.write')" scope="col">经办</th>
        </tr></thead><tbody><tr v-for="row in loans.result.value.items" :key="row.clubId">
          <td>{{row.clubName}} · #{{row.clubId}}</td><td>{{row.customBps===null?'继承全局':feeLabel(row.customBps)}}</td>
          <td>{{row.lastInspection??'无历史结果'}} · {{feeLabel(row.ceilingBps)}}<br>{{row.inspectedAt??'无巡检时间'}}
            <br>记录到期：{{row.validUntil??'未记录'}}<br>历史授权：{{row.lastAuthorized===null?'未知':row.lastAuthorized?'记录为授权':'记录为未授权'}}</td>
          <td>{{row.paymentEnabled?'配置开启':'配置关闭'}} / {{row.circuitBroken===null?'未知':row.circuitBroken?'记录为熔断':'记录为未熔断'}}</td>
          <td>{{row.agingAlerts}}</td>
          <td v-if="can('A4.write')"><button type="button" class="ui-btn" :disabled="write.locked.value" @click="select(row.clubId,row.customBps)">经办费率</button></td>
        </tr></tbody></table></div>
        <PageControls :page="feePage" :has-more="loans.result.value.hasMore" :loading="loans.loading.value" @change="loadFees"/>
      </template>
    </section>
  </article>
</template>
