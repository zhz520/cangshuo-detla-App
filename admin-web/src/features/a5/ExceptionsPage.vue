<script setup lang="ts">
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {ref,shallowRef} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeExceptions,money} from '../a4/contracts.ts'
import {useFinanceRead} from '../a4/useFinance.ts'
import PageControls from '../a4/PageControls.vue'
import Tickets from '../../modules/finance/Tickets.vue'
import Filters from './Filters.vue'
const {api}=useAdmin()
const subject=shallowRef<{clubId:string}>(),current=ref(1)
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
const desk=useFinanceRead((query:{clubId:string;page:number},signal)=>api.get('/ops/exceptions',{query,signal,decode:value=>{
  const data=decodeExceptions(value)
  if(data.cases.page!==query.page || data.alerts.page!==query.page) throw new TypeError()
  return data
}}))
function load(page:number){if(subject.value){current.value=page;void desk.load({...subject.value,page})}}
function pick(value:{clubId:string}){subject.value={clubId:value.clubId};load(1)}
function clear(){subject.value=undefined;desk.clear()}
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>差错与红蓝冲正</h1><p>经办与复核必须为不同管理员。仅追加更正，保留原始分录。</p></div></header>
    <Filters :busy="desk.loading.value" @search="pick" @invalidate="clear"/>
    <Tickets v-if="subject" :key="subject.clubId" :club-id="subject.clubId" @refresh="load(1)"/>
    <ArtLoading v-if="desk.loading.value" />
    <p v-else-if="desk.error.value" class="ui-error" role="alert">{{desk.error.value}}</p>
    <template v-else-if="desk.result.value">
      <ArtCard as="section" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }" aria-label="差错与冲正">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          :title="'差错记录 · 俱乐部 #' + (subject?.clubId ?? '')"
          :show-add="false"
          :searchable="false"
          :loading="desk.loading.value"
          @refresh="load(current)"
        />
        <p>仅限渠道金额与业务金额一致且控制分录错误的原单。</p>
        <ElEmpty v-if="!desk.result.value.cases.items.length" class="ui-empty" :image-size="82"><template #description>本页没有已登记差错，不表示全部已对平。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="desk.result.value.cases.items" row-key="actionId" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
            <ElTableColumn label="原动作 / 账日" min-width="138">
              <template #default="{ row }">{{row.actionId}} / {{row.businessDay}}</template>
            </ElTableColumn>
            <ElTableColumn label="差错类目" min-width="138">
              <template #default="{ row }">{{row.finding}}</template>
            </ElTableColumn>
            <ElTableColumn label="已入账 / 应入账 / 渠道" min-width="138">
              <template #default="{ row }">{{money(row.postedCents)}} / {{money(row.businessCents)}} / {{money(row.billCents)}}</template>
            </ElTableColumn>
            <ElTableColumn label="经办记录" min-width="138">
              <template #default="{ row }">{{row.proposed?'有经办记录':'未登记经办'}}</template>
            </ElTableColumn>
            <ElTableColumn label="红字分录" min-width="138">
              <template #default="{ row }">{{row.redId??'未记录'}}</template>
            </ElTableColumn>
            <ElTableColumn label="蓝字分录" min-width="138">
              <template #default="{ row }">{{row.blueId??'未记录'}}</template>
            </ElTableColumn>
            <ElTableColumn label="冲正账日" min-width="138">
              <template #default="{ row }">{{row.correctionDay??'未记录'}}</template>
            </ElTableColumn>
          </ArtTable>
        </div>
      </ArtCard>
      <ArtCard as="section" class="ui-panel" aria-label="财务异常告警">
        <h2>巡检告警</h2>
        <ElEmpty v-if="!desk.result.value.alerts.items.length" class="ui-empty" :image-size="82"><template #description>本页未查到告警记录。</template></ElEmpty>
        <div v-else class="ui-table-wrap">
          <ArtTable :data="desk.result.value.alerts.items">
            <ElTableColumn label="账日" min-width="138">
              <template #default="{ row }">{{row.businessDay}}</template>
            </ElTableColumn>
            <ElTableColumn label="检查项" min-width="138">
              <template #default="{ row }">{{row.checkNo}}</template>
            </ElTableColumn>
            <ElTableColumn label="状态" min-width="165">
              <template #default="{ row }">{{row.result==='NOT_VERIFIABLE'?'不可核验':row.result==='FAIL'?'有异常':'通过'}}</template>
            </ElTableColumn>
            <ElTableColumn label="原因" min-width="138">
              <template #default="{ row }">{{row.reason}}</template>
            </ElTableColumn>
            <ElTableColumn label="异常数" min-width="138">
              <template #default="{ row }">{{row.result==='NOT_VERIFIABLE'?'不可判定':row.anomalies}}</template>
            </ElTableColumn>
            <ElTableColumn label="观测时间" min-width="165">
              <template #default="{ row }">{{row.observedAt}}</template>
            </ElTableColumn>
          </ArtTable>
        </div>
      </ArtCard>
      <PageControls :page="current" :has-more="desk.result.value.cases.hasMore||desk.result.value.alerts.hasMore" :loading="desk.loading.value" @change="load"/>
    </template>
    <ElEmpty v-else class="ui-empty" :image-size="82"><template #description>输入俱乐部编号以查看差错记录和告警。</template></ElEmpty>
  </article>
</template>
