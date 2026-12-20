<script setup lang="ts">
import ArtDateField from '../../components/art/ArtDateField.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import {ref} from 'vue'
import {adminId} from '../../core/decimal.ts'
import {obj} from './contracts.ts'
import {useDesk} from './useDesk.ts'
import ConfirmAction from './ConfirmAction.vue'

const {write,error,notice,busy,confirm,prepare,load,read,commit}=useDesk('A8')
const club=ref(''),date=ref('')
const categories:Record<string,string>={SEXUAL:'涉黄',GAMBLING:'涉赌',OFF_PLATFORM:'脱离平台交易',CHEAT_THEFT:'作弊或盗号',LAUNDERING:'资金风险',THREAT:'威胁',MINOR_RISK:'未成年人风险',OTHER_ILLEGAL:'其他违规',OTHER:'无规则命中'}
const state:Record<string,string>={OPEN:'待处理',RESOLVED:'已处理',DISMISSED:'已排除',RESTRICTED:'已限制发送'}
function known(v:unknown,dict:Record<string,string>){
  if(typeof v!=='string'||!Object.hasOwn(dict,v))throw new TypeError()
  return v
}
function time(v:unknown){
  if(typeof v!=='string'||!/^\d\d:\d\d$/.test(v))throw new TypeError()
  return v
}
function report(v:unknown){
  const d=obj(v)
  if(typeof d.date!=='string'||!/^\d{4}-\d\d-\d\d$/.test(d.date)||typeof d.observed!=='boolean'||typeof d.sampled!=='number'||
    !Number.isInteger(d.sampled)||d.sampled<0||d.sampled>256||!Array.isArray(d.alerts)||d.alerts.length>d.sampled)throw new TypeError()
  return {clubId:adminId(d.clubId),date:d.date,observed:d.observed,sampled:d.sampled,
    alerts:d.alerts.map(x=>{const a=obj(x);return {id:adminId(a.signalId),time:time(a.localTime),
      disposition:known(a.disposition,state),category:known(a.category,categories)}})}
}
function context(v:unknown){
  const d=obj(v)
  if(typeof d.snapshot!=='string'||!/^[a-f0-9]{64}$/.test(d.snapshot)||!Array.isArray(d.context)||d.context.length>5)throw new TypeError()
  const who={SAME:'同一发言人',OTHER:'其他参与者',TARGET:'当前告警'}
  return {id:adminId(d.signalId),snapshot:d.snapshot,items:d.context.map(x=>{
    const line=obj(x)
    return {author:who[known(line.speaker,who) as keyof typeof who],time:line.speaker==='TARGET'?'':time(line.localTime),
      category:categories[known(line.category,categories)]}
  })}
}
const data=ref<ReturnType<typeof report>>(),detail=ref<ReturnType<typeof context>>()
function clear(){data.value=undefined;detail.value=undefined;confirm.value=null;notice.value=''}
async function refresh(){
  data.value=undefined;detail.value=undefined
  const day=date.value,id=club.value.trim()
  try{adminId(id)}catch{error.value='请输入有效的俱乐部编号。';return}
  await load(()=>read('/ops/publishing/signals',report,{clubId:id,date:day||undefined}),v=>{
    if(v.clubId!==id||day&&v.date!==day)throw new TypeError()
    date.value=v.date;data.value=v
  })
}
function inspect(signalId:string){
  const d=data.value;if(!d)return
  detail.value=undefined;notice.value=''
  return load(()=>read('/ops/publishing/context',context,{clubId:d.clubId,date:d.date,signalId}),
    v=>{if(v.id!==signalId)throw new TypeError();detail.value=v})
}
function act(action:'RESOLVED'|'DISMISSED'|'RESTRICTED'){
  const e=detail.value,d=data.value
  if(!d||!e)return
  prepare('/ops/publishing/signals',{clubId:d.clubId,date:d.date,signalId:e.id,snapshot:e.snapshot,action},
    action==='RESTRICTED'?'按发言人的已核验实名关联，跨店限制新单、私聊和售前直至人工解封。原有仅聊天限制不自动升级；未实名时不执行。':'将本条告警标记为「'+state[action]+'」。')
}
</script>
<template>
  <main class="ui-page">
    <header class="ui-page-head"><div><h1>聊天合规巡检</h1><p>按北京时间检查已结束的业务日。每 3 小时抽取最多 32 条有效文本，规则信号供人工复核。</p></div></header>
    <ArtCard as="section" class="ui-panel">
      <ArtForm class="ui-toolbar" @submit.prevent="refresh">
        <ElInput class="art-field" v-model.trim="club" aria-label="俱乐部编号" placeholder="俱乐部编号" required maxlength="19" :disabled="busy" @input="clear" />
        <ArtDateField v-model="date" label="业务日，默认昨天" :disabled="busy" @edit="clear" />
        <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="busy">查询</ArtButton>
      </ArtForm>
    </ArtCard>
    <ArtLoading v-if="busy" />
    <p v-if="error" class="ui-error" role="alert">{{error}}</p><p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <ArtCard as="section" v-if="data&&!data.observed" class="ui-panel">
      <h2>尚无当日巡检结果</h2>
      <ArtButton v-if="write" class="ui-btn" :disabled="busy" @click="prepare('/ops/publishing/scan',{clubId:data.clubId,date:data.date},'对俱乐部 '+data.clubId+' 执行 '+data.date+' 的规则抽检。')">立即巡检</ArtButton>
    </ArtCard>
    <ArtCard as="section" v-if="detail" class="ui-panel">
      <h2>脱敏上下文</h2>
      <p>仅显示同一会话前后各两条消息的发言关系和风险类别，不回传原文、联系方式或附件。</p>
      <ul><li v-for="(line,i) in detail.items" :key="i">{{line.time}} {{line.author}} · {{line.category}}</li></ul>
      <div class="ui-toolbar" v-if="write">
        <ArtButton class="ui-btn" :disabled="busy" @click="act('DISMISSED')">排除误报</ArtButton>
        <ArtButton type="primary" class="ui-btn ui-btn--primary" :disabled="busy" @click="act('RESOLVED')">标记已处理</ArtButton>
        <ArtButton type="danger" plain class="ui-btn ui-btn--danger" :disabled="busy" @click="act('RESTRICTED')">限制发言并结案</ArtButton>
      </div>
    </ArtCard>
    <ArtCard as="section" v-if="data?.observed" class="ui-panel">
      <h2>{{data.date}} · 抽检 {{data.sampled}} 条，告警 {{data.alerts.length}} 条</h2>
      <ElEmpty class="ui-empty" v-if="!data.alerts.length" :image-size="82"><template #description>当日抽样未命中规则</template></ElEmpty>
      <div class="ui-table-wrap" v-else><ArtTable :data="data.alerts" row-key="id">
  <ElTableColumn label="时间" min-width="165">
    <template #default="{ row }">{{row.time}}</template>
  </ElTableColumn>
  <ElTableColumn label="风险类别" min-width="138">
    <template #default="{ row }">{{categories[row.category]}}</template>
  </ElTableColumn>
  <ElTableColumn label="状态" min-width="165">
    <template #default="{ row }">{{state[row.disposition]}}</template>
  </ElTableColumn>
  <ElTableColumn label="操作" min-width="250">
    <template #default="{ row }"><ArtButton v-if="write&&row.disposition==='OPEN'" class="ui-btn" :disabled="busy" @click="inspect(row.id)">查看脱敏上下文</ArtButton></template>
  </ElTableColumn>
</ArtTable></div>
    </ArtCard>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm=null" @confirm="commit($event,refresh)"/>
  </main>
</template>
<style scoped>
li{padding:6px 0}.ui-panel p{font-size:13px;color:var(--ui-muted)}
</style>
