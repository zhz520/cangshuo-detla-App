<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import {onMounted} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {useFinanceRead} from '../../features/a4/useFinance.ts'
import {record,text} from '../../features/a4/contracts.ts'
import {summaryCsv,summaryLine,asYuan} from './summary.ts'
const props=defineProps<{clubId:string;date:string}>()
const {api}=useAdmin()
const summary=useFinanceRead((date:string,signal)=>api.get(`/ops/finance/summary/${props.clubId}`,{
  signal,query:{date},decode:value=>{
    const data=record(value)
    if(text(data.clubId)!==props.clubId||text(data.businessDay)!==date||!Array.isArray(data.items))throw new TypeError()
    return data.items.map(summaryLine)
  }
}))
function download(){
  if(!summary.result.value?.length)return
  const csv=summaryCsv(props.clubId,props.date,summary.result.value)
  const url=URL.createObjectURL(new Blob([csv],{type:'text/csv;charset=utf-8'}))
  const link=document.createElement('a')
  link.href=url;link.download='账本汇总-'+props.clubId+'-'+props.date+'.csv'
  link.click();setTimeout(()=>URL.revokeObjectURL(url),1500)
}
onMounted(()=>summary.load(props.date))
</script>
<template>
  <ArtCard as="section" class="ui-panel">
    <div class="ui-toolbar"><h2>全账日科目汇总</h2>
      <ArtButton native-type="button" class="ui-btn" :disabled="!summary.result.value?.length" @click="download">导出汇总 CSV</ArtButton>
    </div>
    <p v-if="summary.error.value" class="ui-error">{{summary.error.value}}</p>
    <ArtLoading v-else-if="summary.loading.value" />
    <ElEmpty v-else-if="!summary.result.value?.length" class="ui-empty" :image-size="82"><template #description>当日无登记分录。</template></ElEmpty>
    <div v-else class="ui-table-wrap">
      <ArtTable :data="summary.result.value" :row-key="(row: any) => row.leg+':'+row.accountType">
        <ElTableColumn label="业务" min-width="138">
          <template #default="{ row }">{{row.leg}}</template>
        </ElTableColumn>
        <ElTableColumn label="账户类别" min-width="138">
          <template #default="{ row }">{{row.accountType}}</template>
        </ElTableColumn>
        <ElTableColumn label="笔数" min-width="138">
          <template #default="{ row }">{{row.entryCount}}</template>
        </ElTableColumn>
        <ElTableColumn label="增加（元）" min-width="138">
          <template #default="{ row }">{{asYuan(row.positiveCents)}}</template>
        </ElTableColumn>
        <ElTableColumn label="减少（元）" min-width="138">
          <template #default="{ row }">{{asYuan(row.negativeCents)}}</template>
        </ElTableColumn>
        <ElTableColumn label="净变动（元）" min-width="138">
          <template #default="{ row }">{{asYuan(row.netCents)}}</template>
        </ElTableColumn>
      </ArtTable>
    </div>
  </ArtCard>
</template>
