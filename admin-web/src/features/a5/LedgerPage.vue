<script setup lang="ts">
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
    <p v-if="ledger.loading.value" class="ui-skeleton" role="status">正在读取账本……</p>
    <p v-else-if="ledger.error.value" class="ui-error" role="alert">{{ledger.error.value}}</p>
    <template v-else-if="ledger.result.value">
      <p class="ui-status">俱乐部 #{{scope?.clubId}} · {{ledger.result.value.businessDay}} · 金额按分存储，以下显示为人民币元。</p>
      <LedgerSummary v-if="scope" :key="scope.clubId+ledger.result.value.businessDay" :club-id="scope.clubId" :date="ledger.result.value.businessDay"/>
      <section class="ui-panel" aria-label="财务分录">
        <h2>财务分录</h2><p>按服务端业务类型、账户类别和有符号变动展示，不根据金额正负推断借贷科目。</p>
        <p v-if="!ledger.result.value.postings.items.length" class="ui-empty">本页没有财务分录。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">动作编号 / 序号</th><th scope="col">业务类型 / 账户类别</th><th scope="col">变动</th>
          <th scope="col">前值</th><th scope="col">后值</th><th scope="col">入账时间</th>
        </tr></thead><tbody><tr v-for="(row,i) in ledger.result.value.postings.items" :key="i">
          <td>{{row.actionId}} / {{row.seq}}</td><td>{{row.leg}} / {{row.account}}</td><td>{{money(row.deltaCents)}}</td>
          <td>{{money(row.beforeCents)}}</td><td>{{money(row.afterCents)}}</td><td>{{row.postedAt}}</td>
        </tr></tbody></table></div>
      </section>
      <section class="ui-panel" aria-label="抵扣金账本">
        <h2>抵扣金账本</h2>
        <p v-if="!ledger.result.value.rebates.items.length" class="ui-empty">本页没有抵扣金记录。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">序号</th><th scope="col">业务类型</th><th scope="col">可用变化</th><th scope="col">预留变化</th><th scope="col">入账时间</th>
        </tr></thead><tbody><tr v-for="row in ledger.result.value.rebates.items" :key="row.seq">
          <td>{{row.seq}}</td><td>{{row.kind}}</td><td>{{money(row.availableCents)}}</td><td>{{money(row.reservedCents)}}</td><td>{{row.postedAt}}</td>
        </tr></tbody></table></div>
      </section>
      <PageControls :page="current" :has-more="ledger.result.value.postings.hasMore||ledger.result.value.rebates.hasMore" :loading="ledger.loading.value" @change="load"/>
    </template>
    <p v-else class="ui-empty">输入俱乐部编号以查阅账本。</p>
  </article>
</template>
