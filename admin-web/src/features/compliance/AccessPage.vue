<script setup lang="ts">
import { computed,nextTick,onBeforeUnmount,onMounted,ref } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { readableError,type AdminPath } from '../../core/api.ts'
import { adminId,cursor } from '../../core/decimal.ts'
import { flag,list,numeric,object,optionalText,string } from './data.ts'

const {api,session,can}=useAdmin()
const manage=computed(()=>can('A12.write')&&session.value?.roles.includes('SUPER_ADMIN'))
const life=new AbortController(),epoch=session.value?.epoch
const alive=()=>!life.signal.aborted&&session.value?.epoch===epoch
const tab=ref<'actors'|'audit'>('actors')
const error=ref(''),notice=ref(''),busy=ref(false),saving=ref(false),exporting=ref(false)
const roleNames:Record<string,string>={
  SUPER_ADMIN:'超级管理员',AUDITOR:'审计员',OPERATIONS_READER:'运营只读',FINANCE_READER:'财务只读',
  FINANCE_MAKER:'财务经办',FINANCE_CHECKER:'财务复核',OPS_MAKER:'运营经办',OPS_CHECKER:'运营复核',
  MODERATION_MAKER:'内容经办',MODERATION_CHECKER:'内容复核',BILLING_MAKER:'账务经办',BILLING_CHECKER:'账务复核',
  PARTNER_MAKER:'招商经办',PARTNER_CHECKER:'招商复核',BASIC_ADMIN_DRAFT:'发版草稿',
  ACCESS_MAKER:'历史权限经办',ACCESS_CHECKER:'历史权限复核',
}
function roles(v:unknown){return list(v,p=>{
  const x=object(p)
  return {code:string(x.code),permissions:list(x.permissions,string),assignable:flag(x.assignable)}
})}
function actors(v:unknown){return list(v,p=>{
  const x=object(p)
  return {actorId:adminId(x.actorId),revision:numeric(x.revision),roles:list(x.roles,string),
    username:optionalText(x.username),enabled:flag(x.enabled),live:flag(x.identityLive),
    independent:flag(x.independent),retired:flag(x.retired),rotate:flag(x.mustRotate)}
})}
function audit(v:unknown){return list(v,p=>{
  const x=object(p)
  return {id:adminId(x.auditId),actorId:x.actorId==null?null:adminId(x.actorId),
    permission:string(x.permission),operation:string(x.operation),resource:string(x.resourceId),outcome:string(x.outcome),
    evidenceDigest:optionalText(x.evidenceDigest),occurredAt:string(x.occurredAt)}
})}
type Actor=ReturnType<typeof actors>[number]
type Audit=ReturnType<typeof audit>[number]
type Action='create'|'access'|'reset'|'retire'
const labels={create:'新建平台管理员',access:'分配角色与启停',reset:'重置临时密码',retire:'注销管理员'}
const roleRows=ref<ReturnType<typeof roles>>([]),actorRows=ref<Actor[]>([]),auditRows=ref<Audit[]>([])
const actorAfter=ref('0'),auditBefore=ref('0'),actorFilter=ref(''),moduleFilter=ref(''),permissionFilter=ref('')
const from=ref(''),until=ref('')
const modules=['A1','A2','A3','A3-B','A4','A5','A6','A7','A8','A9','A10','A11','A12','A13','A14','A15']
const available=computed(()=>actorRows.value.filter(a=>a.independent&&a.live&&a.enabled&&!a.retired&&!a.rotate))
const reviewerHint=computed(()=>{
  const has=(role:string)=>available.value.some(a=>a.roles.includes(role))
  if(!has('FINANCE_MAKER')||!has('FINANCE_CHECKER'))
    return '本页未见配齐的财务经办与复核，请分别委派两位人员并由本人换密后再办理双审。'
  return '本页已有财务经办与复核角色。实际审批还需核验账号关系、申请版本与利益冲突。'
})
const dialog=ref<HTMLDialogElement>(),action=ref<Action>('create'),selection=ref<Actor>()
const selectedRoles=ref<string[]>([]),enabled=ref(false),username=ref(''),formError=ref('')
const editing=computed(()=>action.value==='create'||action.value==='access')
const temporary=computed(()=>action.value==='create'||action.value==='reset')
const conflict=computed(()=>{
  const grants=roleRows.value.filter(r=>selectedRoles.value.includes(r.code)).flatMap(r=>r.permissions)
  return grants.some(g=>g.endsWith('.write')&&grants.includes(g.replace('.write','.approve')))
})
function query(){
  const start=from.value?Math.floor(Date.parse(from.value)/1000):0
  const end=until.value?Math.floor(Date.parse(until.value)/1000):0
  if(!Number.isSafeInteger(start)||!Number.isSafeInteger(end)||start<0||end<0||(end&&start>=end))throw new TypeError()
  return {actor:cursor(actorFilter.value.trim()||'0'),permission:permissionFilter.value.trim(),
    module:moduleFilter.value,from:start,until:end}
}
let active:AbortController|undefined
async function load(reset=false){
  if(!can('A12.read'))return
  if(reset){actorAfter.value='0';auditBefore.value='0'}
  active?.abort()
  const request=new AbortController(),signal=AbortSignal.any([life.signal,request.signal])
  active=request
  const same=()=>alive()&&active===request
  busy.value=true;error.value=''
  try{
    if(tab.value==='actors'){
      actorRows.value=[]
      const [defs,rows]=await Promise.all([api.get('/roles',{decode:roles,signal}),
        api.get('/admins',{decode:actors,query:{after:actorAfter.value},signal})])
      if(same()){roleRows.value=defs;actorRows.value=rows}
    }else{
      auditRows.value=[]
      const rows=await api.get('/audit-logs',{decode:audit,query:{...query(),before:auditBefore.value},signal})
      if(same())auditRows.value=rows
    }
  }catch(e){if(same())error.value=readableError(e)}
  finally{if(same())busy.value=false}
}
function switchTo(section:'actors'|'audit'){tab.value=section;notice.value='';void load(true)}
function next(){
  if(tab.value==='actors')actorAfter.value=actorRows.value.at(-1)?.actorId??'0'
  else auditBefore.value=auditRows.value.at(-1)?.id??'0'
  void load()
}
function editable(row:Actor){return manage.value&&row.actorId!==session.value?.actorId&&row.independent&&!row.retired}
async function open(kind:Action,row?:Actor){
  if(!manage.value||saving.value||(row&&!editable(row)))return
  action.value=kind;selection.value=row;formError.value='';notice.value='';error.value=''
  selectedRoles.value=[...(row?.roles??[])];enabled.value=row?.enabled??true;username.value=row?.username??''
  await nextTick()
  dialog.value?.showModal()
}
function close(){
  dialog.value?.querySelector('form')?.reset()
  dialog.value?.close()
}
function accepted(value:unknown){
  const x=object(value)
  return {actor:adminId(x.actorId),revision:numeric(x.revision),action:string(x.action)}
}
async function save(event:SubmitEvent){
  if(saving.value||!manage.value)return
  const row=selection.value,kind=action.value
  if(kind!=='create'&&(!row||!editable(row)))return
  const form=event.currentTarget as HTMLFormElement,values=new FormData(form)
  const current=String(values.get('currentPassword')??''),initial=String(values.get('newPassword')??'')
  const same=initial===String(values.get('repeat')??'')
  for(const input of form.querySelectorAll<HTMLInputElement>('input[type=password]')){input.value='';values.delete(input.name)}
  if(temporary.value&&(!same||initial===current||new Set(initial).size<8||new TextEncoder().encode(initial).length>72)){
    formError.value='请确认临时密码两次输入一致，包含 8 种不同字符、不超过 72 字节，且与本人密码不同。';return
  }
  if(editing.value&&(conflict.value||!selectedRoles.value.length)){formError.value='请选择无冲突的角色。';return}
  const path:AdminPath=kind==='create'?'/admins':`/admins/${row?.actorId}/${kind}`
  const body=kind==='create'?{roles:selectedRoles.value,username:username.value.trim()}:
    kind==='access'?{revision:row?.revision,roles:selectedRoles.value,enabled:enabled.value}:{revision:row?.revision}
  saving.value=true;formError.value=''
  try{
    const receipt=await api.prepareWrite('POST',path,{body,decode:accepted}).run(life.signal,current,temporary.value?initial:undefined)
    if(!alive())return
    if(receipt.action!==kind.toUpperCase()||(row&&row.actorId!==receipt.actor))throw new TypeError()
    close()
    notice.value=labels[kind]+'已完成 · ID '+receipt.actor+' · 修订 '+receipt.revision
    await load(true)
  }catch(e){if(alive())formError.value=readableError(e)}
  finally{saving.value=false}
}
function csvLine(row:string[]){
  return row.map(raw=>{
    const safe=/^[\s]*[=+@-]|^\d{15,}$/.test(raw)?"'"+raw:raw
    return '"'+safe.replaceAll('"','""')+'"'
  }).join(',')
}
async function download(){
  if(exporting.value||!can('A12.read'))return
  exporting.value=true;error.value=''
  try{
    const rows:Audit[]=[],filter=query()
    let before='0'
    for(;;){
      const page=await api.get('/audit-logs',{decode:audit,query:{...filter,before,limit:100},signal:life.signal})
      if(!alive())return
      rows.push(...page)
      if(rows.length>10000){error.value='导出超过 10,000 条，请缩小时间范围。';return}
      if(page.length<100)break
      before=page[page.length-1]!.id
    }
    const lines=[['审计编号','时间 UTC','操作人','权限','操作','对象','结果','证据摘要'],
      ...rows.map(r=>[r.id,r.occurredAt,r.actorId??'',r.permission,r.operation,r.resource,r.outcome,r.evidenceDigest??''])]
    const url=URL.createObjectURL(new Blob([lines.map(csvLine).join('\r\n')],{type:'text/csv;charset=utf-8'}))
    const a=document.createElement('a')
    a.href=url;a.download='platform-audit-'+new Date().toISOString().slice(0,10)+'.csv';a.click()
    setTimeout(()=>URL.revokeObjectURL(url),1000)
    notice.value='已导出 '+rows.length+' 条审计记录。'
  }catch(e){if(alive())error.value=readableError(e)}
  finally{exporting.value=false}
}
onMounted(()=>{void load()})
onBeforeUnmount(()=>{life.abort();active?.abort();close()})
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <div><h1>管理员与审计</h1><p>独立平台账号 · 变更权限后即刻撤销旧会话</p></div>
      <button v-if="manage&&tab==='actors'" class="ui-btn ui-btn--primary" :disabled="busy" @click="open('create')">
        <svg class="ui-icon" viewBox="0 0 24 24" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M12 5v14M5 12h14"/></svg>
        新建管理员
      </button>
    </header>
    <nav class="ui-toolbar" aria-label="权限和记录">
      <button class="ui-btn" :aria-pressed="tab==='actors'" :disabled="exporting" @click="switchTo('actors')">平台账号</button>
      <button class="ui-btn" :aria-pressed="tab==='audit'" :disabled="exporting" @click="switchTo('audit')">操作审计</button>
    </nav>
    <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
    <section v-if="tab==='actors'" class="ui-panel grid">
      <p v-if="manage&&!busy&&!error" class="callout">{{reviewerHint}} 创建或重置账号的管理员不能与该账号互审。</p>
      <div v-if="actorRows.length" class="ui-table-wrap">
        <table class="ui-table">
          <thead><tr><th>管理员</th><th>角色</th><th>状态</th><th>修订</th><th v-if="manage">操作</th></tr></thead>
          <tbody>
            <tr v-for="row in actorRows" :key="row.actorId">
              <td><strong v-if="row.username">{{row.username}}</strong><small>{{row.actorId}}</small></td>
              <td><span v-for="role in row.roles" :key="role" class="role">{{roleNames[role]??role}}</span></td>
              <td>{{row.retired?'已注销':!row.enabled?'已停用':!row.live?'身份已失效':row.rotate?'待本人换密':'已启用'}}</td>
              <td>{{row.revision}}</td>
              <td v-if="manage">
                <div v-if="editable(row)" class="ui-toolbar">
                  <button class="ui-btn ui-btn--quiet" @click="open('access',row)">角色与启停</button>
                  <button class="ui-btn ui-btn--quiet" @click="open('reset',row)">重置密码</button>
                  <button v-if="!row.enabled" class="ui-btn ui-btn--danger" @click="open('retire',row)">注销</button>
                </div>
                <span v-else>{{row.actorId===session?.actorId?'当前账号':row.retired?'已归档':'受保护账号'}}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="!busy&&!error" class="ui-empty">当前页暂无管理员。</p>
    </section>
    <section v-else class="ui-panel grid">
      <form class="ui-toolbar" @submit.prevent="load(true)">
        <label>操作人 ID<input v-model="actorFilter" class="ui-input" inputmode="numeric" pattern="[0-9]{1,19}" placeholder="全部"></label>
        <label>模块<select v-model="moduleFilter" class="ui-input"><option value="">全部模块</option><option v-for="m in modules" :key="m">{{m}}</option></select></label>
        <label>权限代码<input v-model="permissionFilter" class="ui-input" maxlength="32" placeholder="如 A12.write"></label>
        <label>开始时间<input v-model="from" type="datetime-local" class="ui-input"></label>
        <label>结束时间（不含）<input v-model="until" type="datetime-local" class="ui-input"></label>
        <button class="ui-btn ui-btn--primary" :disabled="busy||exporting">筛选</button>
        <button type="button" class="ui-btn" :disabled="busy||exporting" @click="download">{{exporting?'导出中…':'按筛选导出 CSV'}}</button>
      </form>
      <div v-if="auditRows.length" class="ui-table-wrap">
        <table class="ui-table">
          <thead><tr><th>本地时间</th><th>操作人 ID</th><th>权限</th><th>动作 / 对象</th><th>结果</th></tr></thead>
          <tbody>
            <tr v-for="row in auditRows" :key="row.id">
              <td>{{new Date(row.occurredAt).toLocaleString('zh-CN')}}</td><td>{{row.actorId??'未识别'}}</td>
              <td>{{row.permission}}</td><td>{{row.operation}}<small>{{row.resource}}</small></td>
              <td>{{row.outcome}}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="!busy&&!error" class="ui-empty">暂无匹配的操作记录。</p>
    </section>
    <footer class="ui-toolbar">
      <button class="ui-btn" :disabled="busy||exporting" @click="load(true)">刷新至首页</button>
      <button class="ui-btn" :disabled="busy||exporting||(tab==='actors'?actorRows.length:auditRows.length)<50" @click="next">下一页</button>
      <span v-if="busy" role="status">正在加载…</span>
    </footer>
    <dialog ref="dialog" class="ui-panel editor" aria-labelledby="edit-title" @cancel.prevent="!saving&&close()">
      <form :key="action+(selection?.actorId??'new')" class="grid" autocomplete="off" @submit.prevent="save">
        <h2 id="edit-title">{{labels[action]}}</h2>
        <label v-if="action==='create'">登录账号
          <input v-model.trim="username" name="username" class="ui-input" required maxlength="64" pattern="[a-z][a-z0-9_.\-]{2,63}" placeholder="小写字母开头，3 至 64 位" autocomplete="off">
        </label>
        <p v-else>{{selection?.username}} · {{selection?.actorId}} · 修订 {{selection?.revision}}</p>
        <fieldset v-if="editing">
          <legend>角色分配</legend>
          <div class="choices">
            <label v-for="role in roleRows.filter(r=>r.assignable)" :key="role.code" class="choice">
              <input v-model="selectedRoles" type="checkbox" :value="role.code">
              <span>{{roleNames[role.code]??role.code}}<small>{{role.code}}</small></span>
            </label>
          </div>
          <p v-if="conflict" class="ui-error">同一业务范围不能兼任经办与复核。</p>
        </fieldset>
        <label v-if="action==='access'" class="choice"><input v-model="enabled" type="checkbox">允许登录，取消勾选即停用</label>
        <template v-if="temporary">
          <p class="callout">临时密码 24 小时有效，请通过私密渠道交给本人。登录后必须先换密，不会在后台显示密码。</p>
          <label>临时密码 · 至少 16 位，包含 8 种不同字符
            <input type="password" name="newPassword" class="ui-input" required minlength="16" maxlength="72" autocomplete="off">
          </label>
          <label>确认临时密码<input type="password" name="repeat" class="ui-input" required minlength="16" maxlength="72" autocomplete="off"></label>
        </template>
        <p v-if="action==='retire'" class="ui-error">注销无法恢复，账号不可复用。历史审批与审计记录将保留。</p>
        <label>输入我的当前密码确认
          <input type="password" name="currentPassword" class="ui-input" required maxlength="72" autocomplete="off">
        </label>
        <p v-if="formError" class="ui-error" role="alert">{{formError}}</p>
        <div class="ui-toolbar">
          <button class="ui-btn" :class="action==='retire'?'ui-btn--danger':'ui-btn--primary'" :disabled="saving||(editing&&(!selectedRoles.length||conflict))">
            {{saving?'提交中…':action==='retire'?'确认永久注销':'确认保存'}}
          </button>
          <button class="ui-btn" type="button" :disabled="saving" @click="close">取消</button>
        </div>
      </form>
    </dialog>
  </section>
</template>

<style scoped>
.grid,label { display:grid;gap:14px }
label { gap:6px;font-size:13px;color:var(--ui-text-secondary) }
form.ui-toolbar { align-items:end }
small { display:block;color:var(--ui-muted);font-size:12px;overflow-wrap:anywhere }
.editor { margin:auto;width:min(calc(100vw - 32px),570px);max-height:88vh;overflow:auto;color:var(--ui-text) }
.editor::backdrop { background:rgba(15,23,42,.32) }
fieldset { border:none;min-width:0;padding:0 }
legend { margin-bottom:10px;font-weight:600 }
.choices { display:grid;grid-template-columns:repeat(auto-fit,minmax(143px,1fr));gap:12px }
.choice { display:flex;align-items:center;cursor:pointer }
.choice input { accent-color:var(--ui-accent) }
.role { display:inline-block;margin:2px 6px 2px 0;padding:4px 8px;border-radius:6px }
.role,.callout,[aria-pressed=true] { background:var(--ui-accent-soft);color:var(--ui-accent) }
.callout { padding:12px 16px;border-radius:10px;line-height:1.7;font-size:13px }
</style>
