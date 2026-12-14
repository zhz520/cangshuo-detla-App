<script setup lang="ts">
import {ref,watch} from 'vue'
import type {AdminPath} from '../../core/api.ts'
import {useAdmin} from '../../core/context.ts'
import {makeLevel,pageOf,ratio,readLevel,type Level} from './partner.ts'
import {useRead} from './useRead.ts'
import {useAction} from './useAction.ts'
import ProposalQueue from './ProposalQueue.vue'
const {can,session}=useAdmin()
const {page,data,busy,error,go,load}=useRead('A13.read','/ops/levels',v=>pageOf(v,readLevel))
const edit=ref<Level|'new'|null>(null)
const form=ref({code:'',name:'',share:'',lifetime:false,months:''})
const formError=ref('')
const showProposals=ref(false),proposalEpoch=ref(0)
const {pending,busy:saving,error:writeError,message,stage,run,clear}=useAction('A13.write',async()=>{
  edit.value=null
  await load()
  proposalEpoch.value++
  showProposals.value=true
})
function editLevel(row:Level|'new'):void{
  if(!can('A13.write')||saving.value||pending.value||(row!=='new'&&!row.enabled))return
  formError.value='';clear();edit.value=row
  form.value=row==='new'?{code:'',name:'',share:'',lifetime:false,months:''}:
    {code:row.code,name:row.name,share:String(row.shareBps),lifetime:row.lifetime,months:String(row.months)}
}
function prepare(){
  const row=edit.value
  if(!row||!can('A13.write')||pending.value||saving.value)return
  try{
    const t=makeLevel(row==='new'?form.value.code:row.code,form.value.name,form.value.share,form.value.lifetime,form.value.months)
    const target=row==='new'?'0':row.levelId
    formError.value=''
    stage((row==='new'?'新增等级 ':'更新等级 ')+t.name+'（'+t.code+'），'+ratio(t.shareBps)+'，'+(t.lifetime?'终身':t.months+' 个月'),
      ('/ops/levels/'+target+'/proposals') as AdminPath,t)
  }catch{formError.value='请核对等级代码、名称、1500–3300 bps 与 1–120 个月。'}
}
watch([()=>session.value?.epoch,()=>can('A13.write')],()=>{edit.value=null;formError.value=''})
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><h1>推广等级</h1><div class="ui-toolbar">
      <button class="ui-btn" type="button" :disabled="busy || saving" @click="load">刷新</button>
      <button v-if="can('A13.write')" class="ui-btn ui-btn--primary" type="button" :disabled="!!pending || saving" @click="editLevel('new')">新增等级</button>
    </div></header>
    <p class="ui-status">调整平台净服务费的推广分润。提案通过异人复核才生效，不改已结算账期或失效归属。</p>
    <section class="ui-panel">
      <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
      <p v-if="busy" class="ui-status" role="status">正在读取…</p><p v-else-if="data && !data.items.length" class="ui-empty">没有推广等级</p>
      <div v-else-if="data" class="ui-table-wrap">
        <table class="ui-table"><thead><tr><th scope="col">等级 / 代码</th><th scope="col">分润</th><th scope="col">期限</th><th scope="col">状态</th><th scope="col">操作</th></tr></thead>
          <tbody><tr v-for="row in data.items" :key="row.levelId">
            <td>{{ row.name }}<br><small>{{ row.code }} · {{ row.levelId }}</small></td><td>{{ ratio(row.shareBps) }}</td>
            <td>{{ row.lifetime?'终身':row.months+' 个月' }}</td><td>{{ row.enabled ? '启用' : '停用' }}</td>
            <td><button v-if="can('A13.write') && row.enabled" type="button" class="ui-btn" :disabled="!!pending || saving" @click="editLevel(row)">编辑</button><span v-else>—</span></td>
          </tr></tbody>
        </table>
      </div>
      <footer class="ui-toolbar partner-footer">
        <button type="button" class="ui-btn" :disabled="page<=1 || busy || !!pending" @click="go(page-1)">上一页</button><span>第 {{ page }} 页</span>
        <button type="button" class="ui-btn" :disabled="!data?.hasMore || busy || !!pending" @click="go(page+1)">下一页</button>
      </footer>
    </section>
    <section v-if="edit && can('A13.write')" class="ui-panel partner-fields" aria-label="等级变更">
      <h2>{{ edit==='new'?'新增等级':'编辑等级' }}</h2>
      <form class="ui-grid" @submit.prevent="prepare">
        <label>等级代码<input v-model.trim="form.code" class="ui-input" maxlength="32" required :readonly="edit!=='new'" :disabled="!!pending"></label>
        <label>名称<input v-model.trim="form.name" class="ui-input" maxlength="64" required :disabled="!!pending"></label>
        <label>分润基点（1500–3300）<input v-model.trim="form.share" class="ui-input" inputmode="numeric" required maxlength="4" :disabled="!!pending"></label>
        <label>默认月数（1–120）<input v-model.trim="form.months" class="ui-input" inputmode="numeric" required maxlength="3" :disabled="!!pending"></label>
        <label class="partner-toggle"><input v-model="form.lifetime" type="checkbox" :disabled="!!pending">默认终身</label>
        <div class="ui-toolbar"><button class="ui-btn ui-btn--primary" type="submit" :disabled="!!pending || saving">预览提案</button>
          <button class="ui-btn" type="button" :disabled="saving" @click="edit=null;clear()">关闭</button></div>
      </form>
      <p v-if="formError" class="ui-error" role="alert">{{ formError }}</p>
      <div v-if="pending" class="ui-panel" aria-label="确认等级变更">
        <p>{{ pending.label }}</p>
        <div class="ui-toolbar">
          <button class="ui-btn ui-btn--primary" :disabled="saving" type="button" @click="run">{{ writeError?'用原请求重试':'确认提交' }}</button>
          <button class="ui-btn" :disabled="saving" type="button" @click="clear">返回编辑</button>
        </div>
      </div>
    </section>
    <p v-if="writeError" class="ui-error" role="alert">{{ writeError }}</p><p v-if="message" class="ui-status" role="status">{{ message }}</p>
    <button type="button" class="ui-btn partner-self" :aria-expanded="showProposals" @click="showProposals=!showProposals">{{ showProposals?'收起变更提案':'查看变更提案' }}</button>
    <ProposalQueue v-if="showProposals" :key="proposalEpoch" kind="levels" area="A13" @changed="load"/>
  </section>
</template>
<style scoped>
h2{font-size:17px}
.partner-fields{display:grid;gap:12px}
.partner-fields label{display:grid;gap:5px}
.partner-fields .partner-toggle{display:flex;align-items:center;gap:8px}
.partner-footer{margin-top:12px}
.partner-self{justify-self:start}
</style>
