<script setup lang="ts">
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
  <section class="ui-panel">
    <div class="ui-toolbar"><h2>全账日科目汇总</h2>
      <button type="button" class="ui-btn" :disabled="!summary.result.value?.length" @click="download">导出汇总 CSV</button>
    </div>
    <p v-if="summary.error.value" class="ui-error">{{summary.error.value}}</p>
    <p v-else-if="summary.loading.value" role="status">正在计算…</p>
    <p v-else-if="!summary.result.value?.length" class="ui-empty">当日无登记分录。</p>
    <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
      <th>业务</th><th>账户类别</th><th>笔数</th><th>增加（元）</th><th>减少（元）</th><th>净变动（元）</th>
    </tr></thead><tbody><tr v-for="row in summary.result.value" :key="row.leg+':'+row.accountType">
      <td>{{row.leg}}</td><td>{{row.accountType}}</td><td>{{row.entryCount}}</td><td>{{asYuan(row.positiveCents)}}</td>
      <td>{{asYuan(row.negativeCents)}}</td><td>{{asYuan(row.netCents)}}</td>
    </tr></tbody></table></div>
  </section>
</template>
