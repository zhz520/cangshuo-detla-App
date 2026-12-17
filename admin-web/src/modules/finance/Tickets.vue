<script setup lang="ts">
import {computed,ref,onMounted} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {money} from '../../features/a4/contracts.ts'
import {useFinanceRead} from '../../features/a4/useFinance.ts'
import PageControls from '../../features/a4/PageControls.vue'
import FinanceAction from './FinanceAction.vue'
import {correctionReviewMode,ticketPage,ticketTitles,type CorrectionTicket} from './ticket-capability.ts'
const props=defineProps<{clubId:string}>()
const emit=defineEmits<{refresh:[]}>()
const {api,can,session}=useAdmin()
const original=ref(''),reason=ref(''),notes=ref<Record<string,string>>({}),page=ref(1)
const list=useFinanceRead((index:number,signal)=>api.get(`/ops/finance/tickets/${props.clubId}`,{
  signal,query:{page:index},decode:value=>ticketPage(value,index)
}))
const executor=computed(()=>list.result.value?.executor??'UNAVAILABLE')
const reviewMode=(ticket:CorrectionTicket)=>correctionReviewMode(ticket,executor.value,can('A5.approve'),session.value?.financiallyAccredited===true)
function load(index:number){page.value=index;notes.value={};void list.load(index)}
function refresh(){original.value='';reason.value='';load(1);emit('refresh')}
onMounted(()=>load(1))
</script>
<template>
  <section class="ui-panel">
    <div class="ui-toolbar"><h2>差错工单</h2><button type="button" class="ui-btn" @click="load(page)">刷新</button></div>
    <p>只允许按原单查证。调查不会记账，且不会替代已经识别的冲正事项。</p>
    <p v-if="list.result.value&&executor==='UNAVAILABLE'" role="status">
      当前无冲正执行器。仍可按权限登记或驳回不记账的调查，已识别的冲正事项不会改为调查单。
    </p>
    <p v-else-if="executor==='ISOLATED_FIXTURE'" role="status">仅隔离环境具备冲正验证执行器；是否可复核仍由服务端重新核验证据与回避关系。</p>
    <p v-if="executor==='ISOLATED_FIXTURE'&&!session?.financiallyAccredited&&(can('A5.write')||can('A5.approve'))" role="status">
      红蓝冲正须由两位已通过「资金资格」的管理员经办与复核，互相创建或重置过账号的两人不能互审。
    </p>
    <div v-if="can('A5.write')" class="ui-toolbar">
      <label>原动作编号 <input v-model.trim="original" class="ui-input" inputmode="numeric" maxlength="19"></label>
      <label>差错说明 <input v-model.trim="reason" class="ui-input" maxlength="240" placeholder="不要填写账号或个人资料"></label>
      <FinanceAction permission="A5.write" :path="`/ops/finance/tickets/${clubId}`" :body="{terms:{originalId:original,reason}}"
        :disabled="!/^[1-9][0-9]{0,18}$/.test(original)||reason.length<2" title="新建差错工单" @done="refresh"
        :detail="`俱乐部 #${clubId} · 原动作 #${original}：${reason}。提交本身不记账；已识别的冲正事项不会改为调查。`"/>
    </div>
    <p v-if="list.loading.value" role="status">正在读取工单…</p>
    <p v-else-if="list.error.value" class="ui-error">{{list.error.value}}</p>
    <template v-else-if="list.result.value">
      <p v-if="!list.result.value.items.length" class="ui-empty">没有已提交工单。</p>
      <div v-else class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>工单 / 原动作</th><th>说明</th><th>原记账 / 经核实账单</th><th>状态</th><th>复核</th></tr></thead>
        <tbody><tr v-for="t in list.result.value.items" :key="t.ticket">
          <td>{{t.ticket}}<br>{{t.action}} · {{t.day}}</td><td>{{t.note}}</td>
          <td>{{money(t.posted)}} / {{money(t.bill)}}</td><td>{{ticketTitles[t.state]}}<br>{{t.decision}}</td>
          <td v-if="t.state==='APPLIED'">红 {{t.red}}<br>蓝 {{t.blue}}</td>
          <td v-else-if="reviewMode(t)!=='NONE'">
            <input v-model.trim="notes[t.ticket]" class="ui-input" placeholder="复核意见" maxlength="240">
            <div class="ui-toolbar">
              <FinanceAction v-if="reviewMode(t)==='CORRECTION_REVIEW'" permission="A5.approve" :path="`/ops/finance/tickets/${clubId}/${t.ticket}/review`"
                :body="{terms:{approve:true,reason:notes[t.ticket]}}" title="批准冲正" :disabled="(notes[t.ticket]?.length??0)<2" @done="refresh"
                :detail="`工单 #${t.ticket}，原动作 #${t.action}。追加红字冲销 ${money(t.posted)} 与蓝字更正 ${money(t.bill)}，不触发真实转账。`"/>
              <FinanceAction permission="A5.approve" :path="`/ops/finance/tickets/${clubId}/${t.ticket}/review`"
                :body="{terms:{approve:false,reason:notes[t.ticket]}}" title="驳回" danger :disabled="(notes[t.ticket]?.length??0)<2" @done="refresh"
                :detail="`驳回 #${t.ticket}：${notes[t.ticket]}`"/>
            </div>
          </td><td v-else>{{t.own?'本人经办，须回避':t.state==='PENDING'&&executor==='UNAVAILABLE'?'冲正执行器未配置':'无可执行复核'}}</td>
        </tr></tbody>
      </table></div>
      <PageControls :page="page" :has-more="list.result.value.more" :loading="list.loading.value" @change="load"/>
    </template>
  </section>
</template>
