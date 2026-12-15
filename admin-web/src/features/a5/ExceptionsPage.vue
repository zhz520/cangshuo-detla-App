<script setup lang="ts">
import {ref,shallowRef} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeExceptions,money} from '../a4/contracts.ts'
import {useFinanceRead} from '../a4/useFinance.ts'
import PageControls from '../a4/PageControls.vue'
import Tickets from '../../modules/finance/Tickets.vue'
import Filters from './Filters.vue'
const {api}=useAdmin()
const subject=shallowRef<{clubId:string}>(),current=ref(1)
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
    <p v-if="desk.loading.value" class="ui-skeleton" role="status">正在读取差错记录……</p>
    <p v-else-if="desk.error.value" class="ui-error" role="alert">{{desk.error.value}}</p>
    <template v-else-if="desk.result.value">
      <section class="ui-panel" aria-label="差错与冲正">
        <h2>差错记录 · 俱乐部 #{{subject?.clubId}}</h2>
        <p>仅限渠道金额与业务金额一致且控制分录错误的原单。</p>
        <p v-if="!desk.result.value.cases.items.length" class="ui-empty">本页没有已登记差错，不表示全部已对平。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">原动作 / 账日</th><th scope="col">差错类目</th><th scope="col">已入账 / 应入账 / 渠道</th>
          <th scope="col">经办记录</th><th scope="col">红字分录</th><th scope="col">蓝字分录</th><th scope="col">冲正账日</th>
        </tr></thead><tbody><tr v-for="row in desk.result.value.cases.items" :key="row.actionId">
          <td>{{row.actionId}} / {{row.businessDay}}</td><td>{{row.finding}}</td>
          <td>{{money(row.postedCents)}} / {{money(row.businessCents)}} / {{money(row.billCents)}}</td><td>{{row.proposed?'有经办记录':'未登记经办'}}</td>
          <td>{{row.redId??'未记录'}}</td><td>{{row.blueId??'未记录'}}</td><td>{{row.correctionDay??'未记录'}}</td>
        </tr></tbody></table></div>
      </section>
      <section class="ui-panel" aria-label="财务异常告警">
        <h2>巡检告警</h2>
        <p v-if="!desk.result.value.alerts.items.length" class="ui-empty">本页未查到告警记录。</p>
        <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr>
          <th scope="col">账日</th><th scope="col">检查项</th><th scope="col">状态</th><th scope="col">原因</th><th scope="col">异常数</th><th scope="col">观测时间</th>
        </tr></thead><tbody><tr v-for="(row,i) in desk.result.value.alerts.items" :key="i">
          <td>{{row.businessDay}}</td><td>{{row.checkNo}}</td><td>{{row.result==='NOT_VERIFIABLE'?'不可核验':row.result==='FAIL'?'有异常':'通过'}}</td>
          <td>{{row.reason}}</td><td>{{row.result==='NOT_VERIFIABLE'?'不可判定':row.anomalies}}</td><td>{{row.observedAt}}</td>
        </tr></tbody></table></div>
      </section>
      <PageControls :page="current" :has-more="desk.result.value.cases.hasMore||desk.result.value.alerts.hasMore" :loading="desk.loading.value" @change="load"/>
    </template>
    <p v-else class="ui-empty">输入俱乐部编号以查看差错记录和告警。</p>
  </article>
</template>
