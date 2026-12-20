<script setup lang="ts">
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {ref,shallowRef} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeLedger,money} from '../a4/contracts.ts'
import {useFinanceRead} from '../a4/useFinance.ts'
import PageControls from '../a4/PageControls.vue'
import LedgerSummary from '../../modules/finance/LedgerSummary.vue'
import Filters from './Filters.vue'
const {api}=useAdmin()
type Scope={clubId:string;date?:string}
const scope=shallowRef<Scope>(),current=ref(1)
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
const ledger=useFinanceRead((query:Scope&{page:number},signal)=>api.get('/ops/ledger',{query,signal,decode:value=>{
  const data=decodeLedger(value)
  if(data.postings.page!==query.page||data.rebates.page!==query.page||query.date&&data.businessDay!==query.date) throw new TypeError()
  return data
}}))
function load(page:number) {
  if(!scope.value) return
  current.value=page
  const date=scope.value.date??ledger.result.value?.businessDay
  void ledger.load({...scope.value,date,page})
}
function pick(value:Scope) {scope.value=value;ledger.clear();load(1)}
function clear(){scope.value=undefined;ledger.clear()}
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>不可变账本</h1><p>只读核对分录和抵扣金变化，不覆盖原流水，也不在此页面做冲正。</p></div></header>
    <Filters show-date :busy="ledger.loading.value" @search="pick" @invalidate="clear"/>
    <ArtLoading v-if="ledger.loading.value" />
    <p v-else-if="ledger.error.value" class="ui-error" role="alert">{{ledger.error.value}}</p>
    <template v-else-if="ledger.result.value">
      <p class="ui-status">俱乐部 #{{scope?.clubId}} · {{ledger.result.value.businessDay}} · 金额按分存储，以下显示为人民币元。</p>
      <LedgerSummary v-if="scope" :key="scope.clubId+ledger.result.value.businessDay" :club-id="scope.clubId" :date="ledger.result.value.businessDay"/>
      <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }" aria-label="财务分录">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="财务分录"
          :show-add="false"
          :searchable="false"
          :loading="ledger.loading.value"
          @refresh="load(current)"
        />
        <p>金额正负表示增减，不代表借贷方向。</p>
        <ElEmpty v-if="!ledger.result.value.postings.items.length" class="ui-empty" :image-size="82"><template #description>本页没有财务分录。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="ledger.result.value.postings.items" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
            <ElTableColumn label="动作编号 / 序号" min-width="165">
              <template #default="{ row }">{{row.actionId}} / {{row.seq}}</template>
            </ElTableColumn>
            <ElTableColumn label="业务类型 / 账户类别" min-width="138">
              <template #default="{ row }">{{row.leg}} / {{row.account}}</template>
            </ElTableColumn>
            <ElTableColumn label="变动" min-width="138">
              <template #default="{ row }">{{money(row.deltaCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="前值" min-width="138">
              <template #default="{ row }">{{money(row.beforeCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="后值" min-width="138">
              <template #default="{ row }">{{money(row.afterCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="入账时间" min-width="165">
              <template #default="{ row }">{{row.postedAt}}</template>
            </ElTableColumn>
          </ArtTable>
        </div>
      </ArtCard>
      <ArtCard as="section" class="ui-panel" aria-label="抵扣金账本">
        <h2>抵扣金账本</h2>
        <ElEmpty v-if="!ledger.result.value.rebates.items.length" class="ui-empty" :image-size="82"><template #description>本页没有抵扣金记录。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="ledger.result.value.rebates.items" row-key="seq">
            <ElTableColumn label="序号" min-width="138">
              <template #default="{ row }">{{row.seq}}</template>
            </ElTableColumn>
            <ElTableColumn label="业务类型" min-width="138">
              <template #default="{ row }">{{row.kind}}</template>
            </ElTableColumn>
            <ElTableColumn label="可用变化" min-width="138">
              <template #default="{ row }">{{money(row.availableCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="预留变化" min-width="138">
              <template #default="{ row }">{{money(row.reservedCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="入账时间" min-width="165">
              <template #default="{ row }">{{row.postedAt}}</template>
            </ElTableColumn>
          </ArtTable>
        </div>
      </ArtCard>
      <PageControls :page="current" :has-more="ledger.result.value.postings.hasMore||ledger.result.value.rebates.hasMore" :loading="ledger.loading.value" @change="load"/>
    </template>
    <ElEmpty v-else class="ui-empty" :image-size="82"><template #description>输入俱乐部编号以查阅账本。</template></ElEmpty>
  </article>
</template>
