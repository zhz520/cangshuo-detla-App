<script setup lang="ts">
import { computed,onBeforeUnmount,ref,shallowRef } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { type Mutation,readableError } from '../../core/api.ts'
import { adminId,cursor } from '../../core/decimal.ts'
import ProofSubmit from '../../ui/ProofSubmit.vue'
import { digest,flag,list,numeric,object,optionalText,string } from './data.ts'
const {api,session,can}=useAdmin()
const reading=computed(()=>can('A12.read')), writing=computed(()=>can('A12.write')), approving=computed(()=>can('A12.approve'))
const life=new AbortController(),error=ref(''),notice=ref(''),busy=ref(false),saving=ref(false)
const tab=ref<'actors'|'requests'|'audit'>('actors')
function roles(v:unknown){return list(v,p=>{const x=object(p);return {code:string(x.code),permissions:list(x.permissions,string),assignable:flag(x.assignable)}})}
function actors(v:unknown){return list(v,p=>{const x=object(p);return {actorId:adminId(x.actorId),revision:numeric(x.revision),roles:list(x.roles,string),enabled:flag(x.enabled),live:flag(x.identityLive),independent:x.independent===undefined?false:flag(x.independent)}})}
function requests(v:unknown){return list(v,p=>{const x=object(p);return {requestId:adminId(x.requestId),makerId:adminId(x.makerId),actorId:adminId(x.actorId),revision:numeric(x.revision),roles:list(x.roles,string),enabled:flag(x.enabled),intent:digest(x.intent),createdAt:string(x.createdAt)}})}
function audit(v:unknown){return list(v,p=>{const x=object(p);return {id:adminId(x.auditId),actorId:x.actorId==null?null:adminId(x.actorId),
  permission:string(x.permission),operation:string(x.operation),resource:string(x.resourceId),outcome:string(x.outcome),
  evidenceDigest:optionalText(x.evidenceDigest),occurredAt:string(x.occurredAt)}})}
function staged(v:unknown){const x=object(v);return {id:adminId(x.requestId),intent:digest(x.intent)}}
function accepted(v:unknown){const x=object(v);adminId(x.actorId);numeric(x.revision);return flag(x.enabled)}
const roleRows=ref<ReturnType<typeof roles>>([]),actorRows=ref<ReturnType<typeof actors>>([]),
  requestRows=ref<ReturnType<typeof requests>>([]),auditRows=ref<ReturnType<typeof audit>>([])
const actorAfter=ref('0'),requestAfter=ref('0'),auditBefore=ref('0')
const actorFilter=ref(''),permissionFilter=ref('')
const selection=ref<ReturnType<typeof actors>[number]|null>(null)
const selectedRoles=ref<string[]>([])
const enabled=ref(false)
const confirmation=shallowRef<{intent:string;permission:string;label:string;action:Mutation<unknown>;outcome:string}|null>(null)
let active:AbortController|undefined
const matches=(epoch:number)=>!life.signal.aborted&&session.value?.epoch===epoch

async function load(){
  if(!reading.value)return
  const epoch=session.value?.epoch
  if(!epoch)return
  active?.abort()
  const request=new AbortController(),selected=tab.value
  active=request
  const signal=AbortSignal.any([life.signal,request.signal])
  const same=()=>matches(epoch)&&active===request&&!signal.aborted
  busy.value=true;error.value=''
  selection.value=null;confirmation.value=null
  try{
    if(selected==='actors'){
      actorRows.value=[]
      const [a,b]=await Promise.all([api.get('/roles',{decode:roles,signal}),
        api.get('/admins',{decode:actors,query:{after:actorAfter.value},signal})])
      if(same()){roleRows.value=a;actorRows.value=b}
    }else if(selected==='requests'){
      requestRows.value=[]
      const dto=await api.get('/admin-role-requests',{decode:requests,query:{after:requestAfter.value},signal})
      if(same())requestRows.value=dto
    }else{
      auditRows.value=[]
      const actor=cursor(actorFilter.value.trim()||'0'),permission=permissionFilter.value.trim()
      if(!/^[A-Za-z0-9.-]{0,32}$/.test(permission))throw new TypeError()
      const dto=await api.get('/audit-logs',{decode:audit,query:{actor,permission,before:auditBefore.value},signal})
      if(same())auditRows.value=dto
    }
  }catch(e){if(same())error.value=e instanceof TypeError?'请核对筛选条件。':readableError(e)}
  finally{if(same())busy.value=false}
}
function move(next:'actors'|'requests'|'audit'){
  tab.value=next;actorAfter.value=requestAfter.value=auditBefore.value='0';notice.value='';void load()
}
function advance(){
  if(tab.value==='actors')actorAfter.value=actorRows.value.at(-1)?.actorId??'0'
  else if(tab.value==='requests')requestAfter.value=requestRows.value.at(-1)?.requestId??'0'
  else auditBefore.value=auditRows.value.at(-1)?.id??'0'
  void load()
}
function edit(row:ReturnType<typeof actors>[number]){
  if(!writing.value||!row.live||row.independent||row.actorId===session.value?.actorId||row.roles.some(r=>r.startsWith('ACCESS_'))||saving.value)return
  confirmation.value=null;selection.value=row;enabled.value=row.enabled;selectedRoles.value=[...row.roles]
}
async function hash(input:string){
  const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(input))
  return [...new Uint8Array(bytes)].map(x=>x.toString(16).padStart(2,'0')).join('')
}
async function prepareChange(){
  const row=selection.value,epoch=session.value?.epoch
  if(!row||!epoch||!writing.value||saving.value||confirmation.value)return
  const set=[...new Set(selectedRoles.value)].sort()
  if(set.length===0||!set.every(c=>roleRows.value.some(r=>r.code===c&&r.assignable))){error.value='请选择可分配的角色。';return}
  const grants=set.flatMap(code=>roleRows.value.find(r=>r.code===code)?.permissions??[])
  if(grants.some(g=>g.endsWith('.write')&&grants.includes(g.replace(/\.write$/,'.approve')))){
    error.value='同一权限范围不能同时经办和复核。';return
  }
  error.value='';saving.value=true
  try{
    const target=enabled.value
    const intent=await hash('WEB_ROLE_PROPOSE:'+row.actorId+':'+row.revision+':'+target+':'+set.join(','))
    if(!matches(epoch))return
    confirmation.value={intent,permission:'A12.write',label:'经办角色与启用状态变更',outcome:'变更已交给独立复核。',
      action:api.prepareWrite('POST',`/admins/${row.actorId}/role-requests`,{body:{revision:row.revision,roles:set,enabled:target},decode:staged})}
  }catch(e){if(matches(epoch))error.value=readableError(e)}
  finally{if(matches(epoch))saving.value=false}
}
async function prepareApproval(row:ReturnType<typeof requests>[number]){
  const epoch=session.value?.epoch
  if(!epoch||!approving.value||saving.value||confirmation.value||
    row.makerId===session.value?.actorId||row.actorId===session.value?.actorId)return
  error.value='';saving.value=true
  try{
    const signed=await hash('WEB_ROLE_APPROVE:'+row.requestId+':'+row.intent)
    if(!matches(epoch))return
    confirmation.value={intent:signed,permission:'A12.approve',label:'独立核准管理员变更',outcome:'已核准，目标原会话失效。',
      action:api.prepareWrite('POST',`/admin-role-requests/${row.requestId}/approve`,{body:{intent:row.intent},decode:accepted})}
  }catch(e){if(matches(epoch))error.value=readableError(e)}
  finally{if(matches(epoch))saving.value=false}
}
async function submit(proof:string){
  const requested=confirmation.value,epoch=session.value?.epoch
  if(!requested||!epoch||saving.value||!can(requested.permission))return
  error.value='';saving.value=true
  try{
    await requested.action.run(life.signal,proof)
    if(matches(epoch)){notice.value=requested.outcome;confirmation.value=null;await load()}
  }catch(e){if(matches(epoch))error.value=readableError(e)}
  finally{if(matches(epoch))saving.value=false}
}
void load()
onBeforeUnmount(()=>{life.abort();active?.abort();confirmation.value=null;selection.value=null})
</script>

<template>
<section v-if="reading" class="ui-page">
 <header class="ui-page-head"><h1>管理员与审计</h1><button class="ui-btn" type="button" :disabled="busy||saving" @click="move(tab)">刷新</button></header>
 <nav class="ui-toolbar" aria-label="系统管理视图">
  <button class="ui-btn" type="button" :aria-pressed="tab==='actors'" :disabled="saving" @click="move('actors')">管理员</button>
  <button class="ui-btn" type="button" :aria-pressed="tab==='requests'" :disabled="saving" @click="move('requests')">待复核</button>
  <button class="ui-btn" type="button" :aria-pressed="tab==='audit'" :disabled="saving" @click="move('audit')">操作日志</button>
 </nav>
 <p v-if="error" class="ui-error" role="alert">{{error}}</p>
 <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
 <p v-if="busy" class="ui-skeleton" role="status">正在读取…</p>
 <template v-if="tab==='actors'&&!busy">
  <section class="ui-panel">
   <h2>已有平台人员</h2><p class="ui-status">不能自改权限，不能创建管理员或调整访问托管岗。</p>
   <p v-if="!actorRows.length" class="ui-empty">没有可显示的人员记录。</p>
   <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr><th>操作者编号</th><th>状态</th><th>角色</th><th v-if="writing">变更</th></tr></thead><tbody>
    <tr v-for="a in actorRows" :key="a.actorId"><td>{{a.actorId}}</td><td>{{!a.live?'身份不可用':a.enabled?'启用':'停用'}}</td><td>{{a.roles.join('、')}}</td><td v-if="writing">
      <button v-if="a.live&&!a.independent&&a.actorId!==session?.actorId&&!a.roles.some(r=>r.startsWith('ACCESS_'))" class="ui-btn" type="button" :disabled="saving||!!confirmation" @click="edit(a)">编辑</button>
    </td></tr>
   </tbody></table></div>
   <button v-if="actorRows.length===50" type="button" class="ui-btn" :disabled="saving" @click="advance">下一页</button>
  </section>
  <form v-if="selection&&writing&&!confirmation" class="ui-panel access-fields" @submit.prevent="prepareChange">
   <h2>编辑 {{selection.actorId}}</h2><p>当前版本 v{{selection.revision}}</p>
   <label><input v-model="enabled" type="checkbox"> 启用</label>
   <fieldset><legend>授权角色</legend><label v-for="r in roleRows.filter(x=>x.assignable)" :key="r.code">
    <input v-model="selectedRoles" type="checkbox" :value="r.code"> {{r.code}} <small>{{r.permissions.join('、')}}</small>
   </label></fieldset>
   <button class="ui-btn" type="submit" :disabled="saving||!!confirmation">准备变更</button>
  </form>
 </template>

 <section v-if="tab==='requests'&&!busy" class="ui-panel">
  <h2>待异人复核</h2><p v-if="!requestRows.length" class="ui-empty">暂无待复核记录。</p>
  <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr><th>请求／经办人</th><th>人员／版本</th><th>结果</th><th>提交时间</th><th v-if="approving">复核</th></tr></thead><tbody>
   <tr v-for="r in requestRows" :key="r.requestId"><td>{{r.requestId}}／{{r.makerId}}</td><td>{{r.actorId}}／v{{r.revision}}</td><td>{{r.enabled?'启用':'停用'}} · {{r.roles.join('、')}}</td><td>{{r.createdAt}}</td><td v-if="approving">
    <button v-if="r.makerId!==session?.actorId&&r.actorId!==session?.actorId" class="ui-btn" type="button" :disabled="saving||!!confirmation" @click="prepareApproval(r)">准备核准</button>
   </td></tr>
  </tbody></table></div>
  <button v-if="requestRows.length===50" type="button" class="ui-btn" :disabled="saving" @click="advance">下一页</button>
 </section>

 <section v-if="tab==='audit'" class="ui-panel">
  <h2>操作日志</h2>
  <form class="ui-toolbar" @submit.prevent="move('audit')">
   <label>操作者编号 <input v-model.trim="actorFilter" class="ui-input" inputmode="numeric" maxlength="19"></label>
   <label>权限 <input v-model.trim="permissionFilter" class="ui-input" maxlength="32"></label>
   <button class="ui-btn" type="submit" :disabled="busy">查询</button>
  </form>
  <p v-if="!busy&&!auditRows.length" class="ui-empty">未查到记录。</p>
  <div v-if="auditRows.length" class="ui-table-wrap"><table class="ui-table"><thead><tr><th>时间</th><th>操作者</th><th>权限</th><th>操作与资源</th><th>结果</th></tr></thead><tbody>
   <tr v-for="row in auditRows" :key="row.id"><td>{{row.occurredAt}}</td><td>{{row.actorId??'未认证'}}</td><td>{{row.permission}}</td><td>{{row.operation}} · {{row.resource}}</td><td>{{row.outcome}}</td></tr>
  </tbody></table></div>
  <button v-if="auditRows.length===50" type="button" class="ui-btn" :disabled="busy" @click="advance">更早日志</button>
 </section>
 <ProofSubmit v-if="confirmation" :label="confirmation.label" :permission="confirmation.permission" :intent="confirmation.intent"
  :request-key="confirmation.action.key" :busy="saving" :submit="submit" @cancel="confirmation=null" />
</section>
</template>
<style scoped>
.access-fields{display:grid;gap:12px}
.access-fields fieldset{display:grid;gap:7px;border:1px solid var(--ui-line)}
.access-fields small{color:var(--ui-muted)}
</style>
