<script setup lang="ts">
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {ref} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeChecks,money,type Outcome} from '../a4/contracts.ts'
import {useFinanceRead} from '../a4/useFinance.ts'
import FinanceAction from '../../modules/finance/FinanceAction.vue'
import Filters from './Filters.vue'
const {api}=useAdmin()
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
type Scope={clubId:string;date?:string}
const names=['渠道日账单','分账授权','抵扣金链与预留','原路退款与额度','分账退款取整','支付契约','一期禁止预存','达人钱包','客服与推广账务']
const status:Record<Outcome,string>={PASS:'通过',FAIL:'有异常',NOT_VERIFIABLE:'不可核验'}
const report=useFinanceRead((filter:Scope,signal)=>api.get('/ops/checks',{query:filter,signal,decode:value=>{
  const data=decodeChecks(value)
  if(data.clubId!==filter.clubId || filter.date && data.businessDay!==filter.date) throw new TypeError()
  return data
}}))
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>三方对账与财务巡检</h1><p>按俱乐部和完整账日核对。未获得账单不等于无异常。</p></div></header>
    <Filters show-date :busy="report.loading.value" @search="report.load" @invalidate="report.clear"/>
    <ArtLoading v-if="report.loading.value" />
    <p v-else-if="report.error.value" class="ui-error" role="alert">{{report.error.value}}</p>
    <template v-else-if="report.result.value">
      <ArtCard as="section" class="ui-panel" aria-label="巡检摘要">
        <h2>俱乐部 #{{report.result.value.clubId}} · {{report.result.value.businessDay}}</h2>
        <FinanceAction permission="A5.write" :path="`/ops/finance/reconcile/${report.result.value.clubId}`"
          :body="{terms:{date:report.result.value.businessDay,confirmed:true}}" title="立即执行三方对账与九项巡检"
          :detail="'重新校验并记录 #'+report.result.value.clubId+' 在 '+report.result.value.businessDay+' 的账单、订单和分录。缺失凭证将标为不可核验。'"
          @done="report.load({clubId:report.result.value!.clubId,date:report.result.value!.businessDay})"/>
        <p class="ui-status" role="status"><strong>{{report.result.value.audit.grade==='PASS'?'9/9 已通过':status[report.result.value.audit.grade]}}</strong> · 检查时间 {{report.result.value.audit.checkedAt}}</p>
        <p>未决动作：{{report.result.value.audit.pendingActions}} · 逾期订单：{{report.result.value.audit.overdueOrders}}</p>
        <dl class="ui-grid">
          <div><dt>推广佣金</dt><dd>{{money(report.result.value.audit.promoEarnedCents)}}</dd></div>
          <div><dt>推广扣罚</dt><dd>{{money(report.result.value.audit.promoPenaltyCents)}}</dd></div>
          <div><dt>推广净额</dt><dd>{{money(report.result.value.audit.promoNetCents)}}</dd></div>
          <div><dt>推广冻结</dt><dd>{{money(report.result.value.audit.promoFrozenCents)}}</dd></div>
          <div><dt>推广已付</dt><dd>{{money(report.result.value.audit.promoPaidCents)}}</dd></div>
          <div><dt>推广追偿</dt><dd>{{money(report.result.value.audit.promoRecoveryCents)}}</dd></div>
          <div><dt>推广可用</dt><dd>{{money(report.result.value.audit.promoAvailableCents)}}</dd></div>
        </dl>
      </ArtCard>
      <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }" aria-label="巡检逐项记录">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="逐项巡检"
          :show-add="false"
          :searchable="false"
          :loading="report.loading.value"
          @refresh="report.load({clubId:report.result.value!.clubId,date:report.result.value!.businessDay})"
        />
        <ElEmpty v-if="!report.result.value.audit.checks.length" class="ui-empty" :image-size="82"><template #description>没有可核验的检查明细。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="report.result.value.audit.checks" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
            <ElTableColumn label="检查项" min-width="138">
              <template #default="{ row }">{{row.checkNo}} · {{names[row.checkNo-1]}}</template>
            </ElTableColumn>
            <ElTableColumn label="状态" min-width="165">
              <template #default="{ row }: { row: { result: Outcome } }">{{status[row.result]}}</template>
            </ElTableColumn>
            <ElTableColumn label="报告异常数" min-width="138">
              <template #default="{ row }">{{row.result==='NOT_VERIFIABLE'?'不可判定':row.anomalies}}</template>
            </ElTableColumn>
            <ElTableColumn label="原因" min-width="138">
              <template #default="{ row }">{{row.reason}}</template>
            </ElTableColumn>
          </ArtTable>
        </div>
      </ArtCard>
      <ArtCard as="section" class="ui-panel" aria-label="渠道账单证据">
        <h2>渠道日账单</h2>
        <ElEmpty v-if="!report.result.value.bills.length" class="ui-empty" :image-size="82"><template #description>没有取得该账期的渠道账单记录，不按零交易认定。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="report.result.value.bills" row-key="version">
            <ElTableColumn label="收款配置版本" min-width="138">
              <template #default="{ row }">{{row.version}}</template>
            </ElTableColumn>
            <ElTableColumn label="交易行数" min-width="138">
              <template #default="{ row }">{{row.trades}}</template>
            </ElTableColumn>
            <ElTableColumn label="分账行数" min-width="138">
              <template #default="{ row }">{{row.splits}}</template>
            </ElTableColumn>
            <ElTableColumn label="记录时间" min-width="165">
              <template #default="{ row }">{{row.recordedAt}}</template>
            </ElTableColumn>
          </ArtTable>
        </div>
      </ArtCard>
    </template>
    <ElEmpty v-else class="ui-empty" :image-size="82"><template #description>输入俱乐部编号以查看财务巡检。</template></ElEmpty>
  </article>
</template>
