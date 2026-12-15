<script setup lang="ts">
import LegacyQueue from '../../modules/finance/LegacyQueue.vue'
import {computed,onMounted,ref} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {decodeFees,feeInput,feeLabel} from './contracts.ts'
import {useFinanceRead} from './useFinance.ts'
import PageControls from './PageControls.vue'
import FinanceAction from '../../modules/finance/FinanceAction.vue'

const {api,can}=useAdmin()
const feePage=ref(1)
const loans=useFinanceRead((page:number,signal)=>api.get('/ops/fees',{decode:decodeFees,query:{page},signal}))
const edit=ref<{id:string;name:string;prior:number|null;global:number}|null>(null)
const desired=ref(''),inherited=ref(false)
function loadFees(page:number){edit.value=null;feePage.value=page;void loans.load(page)}
function refresh(){loadFees(feePage.value)}
function select(id:string,name:string,bps:number|null){
  const global=loans.result.value?.defaultBps
  if(global==null)return
  edit.value={id,name,prior:bps,global}
  desired.value=bps?.toString()??'';inherited.value=bps===null
}
const amount=computed(()=>{
  try{return edit.value?feeInput(desired.value,edit.value.id,inherited.value):undefined}catch{return undefined}
})
onMounted(refresh)
</script>
<template>
  <article class="ui-page">
    <header class="ui-page-head"><div><h1>费率与授权巡检</h1><p>变更仅影响后续订单，历史分录和已签订单不变。</p></div>
      <button class="ui-btn" type="button" @click="refresh">刷新</button>
    </header>
    <section v-if="edit&&can('A4.write')" class="ui-panel">
      <h2>修改费率 · {{edit.name}}</h2>
      <div class="ui-toolbar">
        <label v-if="edit.id!=='0'"><input v-model="inherited" type="checkbox"> 继承全局 {{feeLabel(edit.global)}}</label>
        <label>目标费率（基点） <input v-model="desired" :disabled="inherited" class="ui-input" inputmode="numeric" maxlength="5"></label>
        <span>{{amount===undefined?'请输入 0–10000 的整数':feeLabel(amount??edit.global)}}</span>
        <FinanceAction permission="A4.write" :path="`/ops/finance/fees/${edit.id}`" title="保存费率"
          :body="{terms:{desiredBps:amount,priorBps:edit.prior,defaultBps:edit.global,inherit:inherited}}"
          :disabled="amount===undefined||amount===edit.prior" @done="refresh"
          :detail="edit.name+' 从 '+feeLabel(edit.prior??edit.global)+' 调整为 '+(inherited?'继承全局 ':'')+feeLabel(amount??edit.global)+'，确认后立即生效。'"/>
        <button class="ui-btn" type="button" @click="edit=null">取消</button>
      </div>
    </section>
    <section class="ui-panel" aria-label="当前费率与巡检盘点">
      <h2>现有费率与历史巡检</h2>
      <p v-if="loans.loading.value" class="ui-skeleton" role="status">正在读取费率……</p>
      <p v-else-if="loans.error.value" class="ui-error" role="alert">{{loans.error.value}}</p>
      <template v-else-if="loans.result.value">
        <p>全局默认：<strong>{{feeLabel(loans.result.value.defaultBps)}}</strong>
          <button v-if="can('A4.write')" type="button" class="ui-btn" :disabled="loans.result.value.defaultBps===null" @click="select('0','全局默认',loans.result.value.defaultBps)">修改默认费率</button>
        </p>
        <p>以下是配置和历史记录，不代表当前已获分账授权。立即巡检只依据最新可信回执；未接入渠道时不返回授权成功。</p>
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
          <td v-if="can('A4.write')"><button type="button" class="ui-btn" :disabled="loans.result.value.defaultBps===null" @click="select(row.clubId,row.clubName+' #'+row.clubId,row.customBps)">修改费率</button>
            <FinanceAction permission="A4.write" :path="`/ops/finance/sharing/${row.clubId}`" :body="{terms:{confirmed:true}}" title="立即巡检"
              :detail="'核验 '+row.clubName+' #'+row.clubId+' 的最新签名分账授权，不会开启实收。'"/>
          </td>
        </tr></tbody></table></div>
        <PageControls :page="feePage" :has-more="loans.result.value.hasMore" :loading="loans.loading.value" @change="loadFees"/>
      </template>
    </section>
    <LegacyQueue kind="fees"/>
  </article>
</template>
