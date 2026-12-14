<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import type {AdminPath} from '../../core/api.ts'
import {useAdmin} from '../../core/context.ts'
import {makePromoter,maySetPolicy,pageOf,ratio,readLevel,readPromoter,stateName,type Promoter} from '../a13/partner.ts'
import {useRead} from '../a13/useRead.ts'
import {useAction} from '../a13/useAction.ts'
import ProposalQueue from '../a13/ProposalQueue.vue'
const {can,session}=useAdmin()
const {page,data,busy,error,go,load}=useRead('A14.read','/ops/promoters',v=>pageOf(v,readPromoter))
const row=ref<Promoter|null>(null)
const levels=useRead('A13.read','/ops/levels',v=>pageOf(v,readLevel),()=>!!row.value&&can('A14.write'))
const draft=ref({level:'',share:'',lifetime:'inherit' as 'inherit'|'yes'|'no'})
const formError=ref(''),showProposals=ref(false),proposalEpoch=ref(0)
const enabledLevels=computed(()=>levels.data.value?.items.filter(i=>i.enabled)??[])
const {pending,busy:saving,error:writeError,message,stage,run,clear}=useAction('A14.write',async()=>{
  row.value=null
  await load()
  proposalEpoch.value++
  showProposals.value=true
})
function mayEdit(p:Promoter):boolean{return can('A14.write')&&can('A13.read')&&maySetPolicy(p)}
function open(p:Promoter):void{
  if(!mayEdit(p)||pending.value||saving.value)return
  clear();formError.value='';row.value=p
  draft.value={level:p.levelId,share:p.customBps===null?'':String(p.customBps),
    lifetime:p.customLifetime===null?'inherit':p.customLifetime?'yes':'no'}
}
function prepare(){
  const p=row.value
  if(!p||!mayEdit(p)||pending.value||saving.value)return
  try{
    const t=makePromoter(draft.value.level,draft.value.share,draft.value.lifetime)
    if(!enabledLevels.value.some(l=>l.levelId===t.levelId))throw new TypeError()
    formError.value=''
    stage('推广员 '+p.promoterId+' / 等级 '+t.levelId+' / '+(t.customBps===null?'继承等级比例':ratio(t.customBps))+
      ' / '+(t.customLifetime===null?'继承等级期限':t.customLifetime?'终身':'非终身'),
      ('/ops/promoters/'+p.promoterId+'/proposals') as AdminPath,t)
  }catch{formError.value='请选择当前页已启用等级，比例留空继承或填写 1500–3300 bps。'}
}
watch([()=>session.value?.epoch,()=>can('A14.write'),()=>can('A13.read')],()=>{row.value=null;formError.value=''})
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><h1>推广员认证与特批</h1><button type="button" class="ui-btn" :disabled="busy || saving" @click="load">刷新</button></header>
    <p class="ui-status">这里只查看已有认证记录；新实名、电子签和发码由独立授权流程办理。</p>
    <section class="ui-panel">
      <p v-if="error" class="ui-error" role="alert">{{ error }}</p><p v-if="busy" class="ui-status" role="status">正在读取…</p>
      <p v-else-if="data && !data.items.length" class="ui-empty">没有推广员</p>
      <div v-else-if="data" class="ui-table-wrap">
        <table class="ui-table"><thead><tr><th scope="col">推广员 / 主体</th><th scope="col">已有审核记录</th><th scope="col">有效规则</th><th scope="col">已有招商码</th><th scope="col">操作</th></tr></thead>
          <tbody><tr v-for="p in data.items" :key="p.promoterId">
            <td>{{ p.promoterId }}<br><small>{{ p.entityType }} · {{ stateName(p.status) }}</small></td>
            <td>实名：{{ p.adultVerified?'已有成年验证记录':'无' }}<br>协议：{{ p.signedContract?'有签约记录':'无' }}<br>复核：{{ p.certified?'有认证决定':'无' }}</td>
            <td>等级 {{ p.levelId }}<br>{{ ratio(p.effectiveBps) }} · {{ p.lifetime?'终身':'非终身' }}<br><small v-if="p.customBps!==null||p.customLifetime!==null">存在单人覆盖</small></td>
            <td>{{ p.promoCode??'—' }}</td>
            <td><button v-if="mayEdit(p)" type="button" class="ui-btn" :disabled="!!pending || saving" @click="open(p)">特批提案</button><span v-else>—</span></td>
          </tr></tbody>
        </table>
      </div>
      <footer class="ui-toolbar partner-footer">
        <button class="ui-btn" type="button" :disabled="page<=1 || busy || !!pending" @click="go(page-1)">上一页</button><span>第 {{ page }} 页</span>
        <button class="ui-btn" type="button" :disabled="!data?.hasMore || busy || !!pending" @click="go(page+1)">下一页</button>
      </footer>
    </section>
    <section v-if="row && mayEdit(row)" class="ui-panel partner-fields" aria-label="编辑单人策略">
      <h2>单人策略 · {{ row.promoterId }}</h2>
      <form class="ui-grid" @submit.prevent="prepare">
        <label>启用等级<select v-model="draft.level" class="ui-input" :disabled="levels.busy.value || !!pending" required>
          <option v-if="!enabledLevels.some(l=>l.levelId===draft.level)" value="" disabled>当前页没有选中的等级</option>
          <option v-for="l in enabledLevels" :key="l.levelId" :value="l.levelId">{{ l.name }}（{{ l.code }}）</option>
        </select></label>
        <label>分润基点（留空继承）<input v-model.trim="draft.share" class="ui-input" inputmode="numeric" maxlength="4" :disabled="!!pending"></label>
        <label>期限覆盖<select v-model="draft.lifetime" class="ui-input" :disabled="!!pending">
          <option value="inherit">继承等级</option><option value="yes">终身</option><option value="no">非终身</option>
        </select></label>
        <div class="ui-toolbar">
          <button class="ui-btn" type="button" :disabled="levels.page.value<=1 || levels.busy.value || !!pending" @click="levels.go(levels.page.value-1)">上一组等级</button>
          <button class="ui-btn" type="button" :disabled="!levels.data.value?.hasMore || levels.busy.value || !!pending" @click="levels.go(levels.page.value+1)">下一组等级</button>
        </div>
        <div class="ui-toolbar"><button type="submit" class="ui-btn ui-btn--primary" :disabled="!!pending || saving || levels.busy.value">预览提案</button>
          <button class="ui-btn" type="button" :disabled="saving" @click="row=null;clear()">关闭</button></div>
      </form>
      <p v-if="formError || levels.error.value" class="ui-error" role="alert">{{ formError || levels.error.value }}</p>
      <div v-if="pending" class="ui-panel" aria-label="确认特批提案">
        <p>{{ pending.label }}</p>
        <div class="ui-toolbar"><button class="ui-btn ui-btn--primary" :disabled="saving" type="button" @click="run">{{ writeError?'用原请求重试':'确认提交' }}</button>
          <button class="ui-btn" :disabled="saving" type="button" @click="clear">返回编辑</button></div>
      </div>
    </section>
    <p v-if="writeError" class="ui-error" role="alert">{{ writeError }}</p><p v-if="message" class="ui-status" role="status">{{ message }}</p>
    <button type="button" class="ui-btn partner-self" :aria-expanded="showProposals" @click="showProposals=!showProposals">{{ showProposals?'收起变更提案':'查看变更提案' }}</button>
    <ProposalQueue v-if="showProposals" :key="proposalEpoch" kind="promoters" area="A14" @changed="load"/>
  </section>
</template>
<style scoped>
.partner-fields{display:grid;gap:12px}
.partner-fields label{display:grid;gap:5px}
.partner-footer{margin-top:12px}
.partner-self{justify-self:start}
h2{font-size:17px}
</style>
