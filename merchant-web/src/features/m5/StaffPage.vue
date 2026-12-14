<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useMerchant } from '../../core/context'
import { ack, editor, shifts, label, assignableRole, editableRole, editableStaff, shift } from './contracts'
import { timeText, useAction, usePanel } from './useM5'
import PanelFeedback from './PanelFeedback.vue'
import ActionFeedback from './ActionFeedback.vue'
const merchant=useMerchant()
const allowed=()=>merchant.can('rbac.manage')
const crew=usePanel(signal=>merchant.api.get('/rbac/editor',{decode:editor,signal}))
const rota=usePanel(signal=>merchant.api.get('/shifts',{decode:shifts,signal}))
const action=useAction()
type Editor=ReturnType<typeof editor>
type Role=Editor['roles'][number]; type Staff=Editor['staff'][number]
const view=ref<'staff'|'roles'|'rota'>('staff')
const mode=ref<'hire'|'grant'|'role'|'suspend'|'remove'|null>(null)
const targetStaff=ref<Staff|null>(null), targetRole=ref<Role|null>(null)
const name=ref(''),shortId=ref(''),grantIds=ref<string[]>([]),permissions=ref<string[]>([]),events=ref<string[]>([])
const workWho=ref(''),start=ref(''),end=ref(''),cancelId=ref(''),verified=ref(false)
const revision=computed(()=>crew.data.value?.revision)
const eligibleRoles=computed(()=>crew.data.value?.roles.filter(assignableRole)??[])
const permissionsToGrant=computed(()=>crew.data.value?.catalog.filter(p=>crew.data.value?.grantable.includes(p.code))??[])
const eligibleEvents=computed(()=>crew.data.value?.events.filter(e=>e.needs.every(needed=>permissions.value.includes(needed)))??[])
const roleName=(roleId:string)=>crew.data.value?.roles.find(r=>r.roleId===roleId)?.name??roleId
const select=(item:'staff'|'roles'|'rota')=>{view.value=item;reset();if(item==='rota')void rota.load()}
function reset(){mode.value=null;targetStaff.value=null;targetRole.value=null;name.value='';shortId.value='';grantIds.value=[];permissions.value=[];events.value=[];verified.value=false;cancelId.value=''}
function refresh(){reset();void crew.load();if(view.value==='rota')void rota.load()}
onMounted(refresh)
function choose(m:NonNullable<typeof mode.value>,person?:Staff,r?:Role){
  reset();mode.value=m;targetStaff.value=person??null;targetRole.value=r??null
  if(person)grantIds.value=person.roleIds.slice()
  if(r){name.value=r.name;permissions.value=r.permissions.slice();events.value=r.pushEvents.slice()}
}
function save(){
  if(!revision.value||!action.beforeSubmit(allowed()))return
  const query={revision:revision.value},who=targetStaff.value,r=targetRole.value
  if(mode.value==='hire'){
    if(!/^[0-9]{7,8}$/.test(shortId.value)||!name.value.trim()||!rolesValid())return action.reject('请输入本门店用户短 ID、员工姓名，选择至少一个可授予角色。')
    return action.submit('POST','/staff',{query,body:{bossShortId:shortId.value,name:name.value.trim(),roleIds:grantIds.value},decode:ack},refresh)
  }
  if(mode.value==='role'){
    if(!name.value.trim()||!permissions.value.length||permissions.value.some(code=>!crew.data.value?.grantable.includes(code))||
        r&&!editableRole(r))return action.reject('请选择当前可授出的权限并填写角色名称。')
    const body={name:name.value.trim(),permissions:permissions.value,pushEvents:events.value.filter(event=>eligibleEvents.value.some(e=>e.code===event))}
    return action.submit(r?'PUT':'POST',r?`/rbac/roles/${r.roleId}`:'/rbac/roles',{query,body,decode:ack},refresh)
  }
  if (!who || !editableStaff(who))return
  if(mode.value==='grant'&&rolesValid())
    return action.submit('PUT',`/staff/${who.staffId}/roles`,{query,body:{roleIds:grantIds.value},decode:ack},refresh)
  if(mode.value==='suspend'&&verified.value)
    return action.submit('POST',`/staff/${who.staffId}/suspend`,{query,decode:ack},refresh,'已停职，并触发服务端待办交接。')
  if(mode.value==='remove'&&verified.value)
    return action.submit('DELETE',`/staff/${who.staffId}`,{query,decode:ack},refresh,'已办理离职，并触发服务端待办交接。')
}
function rolesValid(){return grantIds.value.length>0&&grantIds.value.every(id=>eligibleRoles.value.some(r=>r.roleId===id))}
function addShift(){
  if(!action.beforeSubmit(allowed())||!crew.data.value?.staff.some(s=>s.staffId===workWho.value&&s.status==='ACTIVE'))return
  const body=shift(start.value,end.value)
  if(!body)return action.reject('请填写未来的北京时间，单次排班须在 24 小时以内。')
  action.submit('POST',`/staff/${workWho.value}/shifts`,{body,decode:ack},()=>{start.value='';end.value='';void rota.load()},'已安排班次')
}
function cancelShift(v:ReturnType<typeof shifts>[number]){
  if(!action.beforeSubmit(allowed())||v.state!=='PLANNED'||!shift(v.startAt,v.endAt))return
  const body=shift(v.startAt,v.endAt)!
  action.submit('POST',`/staff/${v.staffId}/cancel-shift`,{body,decode:ack},()=>{cancelId.value='';void rota.load()},'已取消班次')
}
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><h1>员工与排班</h1><button type="button" class="ui-btn" @click="refresh">刷新</button></header>
    <nav class="ui-toolbar" aria-label="员工管理">
      <button type="button" class="ui-btn" :aria-pressed="view==='staff'" @click="select('staff')">员工档案</button>
      <button type="button" class="ui-btn" :aria-pressed="view==='roles'" @click="select('roles')">角色权限</button>
      <button type="button" class="ui-btn" :aria-pressed="view==='rota'" @click="select('rota')">排班监控</button>
    </nav>
    <ActionFeedback v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <PanelFeedback :state="crew.state.value" :error="crew.error.value" @reload="refresh"/>
    <template v-if="crew.data.value">
      <article v-if="view==='staff'" class="ui-panel">
        <div class="ui-toolbar"><h2>员工</h2><button type="button" class="ui-btn" @click="choose('hire')">新增员工</button></div>
        <div v-if="crew.data.value.staff.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>员工</th><th>角色</th><th>雇佣状态</th><th>在岗状态</th><th>操作</th></tr></thead>
          <tbody>
            <tr v-for="s in crew.data.value.staff" :key="s.staffId">
              <td>{{s.name}} <small v-if="s.owner">店主</small><small v-else-if="s.self">本人</small></td>
              <td>{{s.roleIds.map(roleName).join('、')}}</td><td>{{label(s.status)}}</td><td>{{label(s.dutyStatus)}}</td>
              <td><div v-if="editableStaff(s)" class="ui-toolbar">
                <button type="button" class="ui-btn" @click="choose('grant',s)">调整角色</button>
                <button type="button" class="ui-btn" @click="choose('suspend',s)">停职</button>
                <button type="button" class="ui-btn" @click="choose('remove',s)">离职</button>
              </div><span v-else>—</span></td>
            </tr>
          </tbody>
        </table></div><p v-else class="ui-empty">暂无可见员工</p>
      </article>
      <article v-if="view==='roles'" class="ui-panel">
        <div class="ui-toolbar"><h2>角色</h2><button type="button" class="ui-btn" @click="choose('role')">新增角色</button></div>
        <div v-if="crew.data.value.roles.length" class="ui-table-wrap"><table class="ui-table">
          <thead><tr><th>角色</th><th>权限</th><th>推送事件</th><th>操作</th></tr></thead>
          <tbody><tr v-for="r in crew.data.value.roles" :key="r.roleId">
            <td>{{r.name}}</td><td>{{r.permissions.map(p=>crew.data.value?.catalog.find(item=>item.code===p)?.label??p).join('、')}}</td>
            <td>{{r.pushEvents.map(e=>crew.data.value?.events.find(item=>item.code===e)?.label??e).join('、')||'—'}}</td>
            <td><button v-if="editableRole(r)" type="button" class="ui-btn" @click="choose('role',undefined,r)">编辑</button><span v-else>受保护</span></td>
          </tr></tbody>
        </table></div><p v-else class="ui-empty">暂无角色</p>
      </article>
      <form v-if="mode" class="ui-panel" @submit.prevent="save">
        <h2>{{mode==='hire'?'新增员工':mode==='grant'?'调整员工角色':mode==='role'?(targetRole?'编辑角色':'新增角色'):mode==='suspend'?'确认停职':'确认离职'}} <small>{{targetStaff?.name}}</small></h2>
        <label v-if="mode==='hire'">本门店用户短 ID <input class="ui-input" v-model.trim="shortId" pattern="[0-9]{7,8}" inputmode="numeric" maxlength="8" required></label>
        <label v-if="mode==='hire'||mode==='role'">名称 <input class="ui-input" v-model.trim="name" maxlength="64" required></label>
        <fieldset v-if="mode==='hire'||mode==='grant'"><legend>选择角色（权限取并集）</legend>
          <label v-for="r in eligibleRoles" :key="r.roleId">
            <input v-model="grantIds" :value="r.roleId" type="checkbox"> {{r.name}}
          </label>
          <p v-if="!eligibleRoles.length" class="ui-empty">无可授予角色</p>
        </fieldset>
        <fieldset v-if="mode==='role'"><legend>可授予权限</legend>
          <label v-for="p in permissionsToGrant" :key="p.code">
            <input v-model="permissions" :value="p.code" type="checkbox"> {{p.label}}
          </label>
        </fieldset>
        <fieldset v-if="mode==='role'&&eligibleEvents.length"><legend>推送事件</legend>
          <label v-for="e in eligibleEvents" :key="e.code"><input v-model="events" :value="e.code" type="checkbox"> {{e.label}}</label>
        </fieldset>
        <label v-if="mode==='remove'||mode==='suspend'"><input v-model="verified" type="checkbox"> 我已确认人员及待办交接，员工权限将立即收回</label>
        <div class="ui-toolbar">
          <button class="ui-btn" :disabled="!action.beforeSubmit(allowed())||((mode==='remove'||mode==='suspend')&&!verified)">保存</button>
          <button type="button" class="ui-btn" @click="reset">取消</button>
        </div>
      </form>
      <template v-if="view==='rota'">
        <form class="ui-panel ui-toolbar" @submit.prevent="addShift">
          <label>在职员工 <select class="ui-input" v-model="workWho" required>
            <option value="" disabled>选择员工</option>
            <option v-for="s in crew.data.value.staff.filter(x=>x.status==='ACTIVE')" :key="s.staffId" :value="s.staffId">{{s.name}}</option>
          </select></label>
          <label>上班（北京时间） <input class="ui-input" v-model="start" type="datetime-local" required></label>
          <label>下班（北京时间） <input class="ui-input" v-model="end" type="datetime-local" required></label>
          <button class="ui-btn" :disabled="!action.beforeSubmit(allowed())">新增班次</button>
        </form>
        <PanelFeedback :state="rota.state.value" :error="rota.error.value" @reload="rota.load"/>
        <div v-if="rota.data.value?.length" class="ui-panel ui-table-wrap"><table class="ui-table">
          <thead><tr><th>员工</th><th>开始</th><th>结束</th><th>状态</th><th>操作</th></tr></thead>
          <tbody><tr v-for="line in rota.data.value" :key="line.staffId+line.startAt">
            <td>{{line.name}}</td><td>{{timeText(line.startAt)}}</td><td>{{timeText(line.endAt)}}</td><td>{{label(line.state)}}</td>
            <td><template v-if="line.state==='PLANNED'">
              <button v-if="cancelId!==line.staffId+line.startAt" type="button" class="ui-btn" @click="cancelId=line.staffId+line.startAt">撤班</button>
              <button v-else type="button" class="ui-btn" :disabled="!action.beforeSubmit(allowed())" @click="cancelShift(line)">确认撤班</button>
            </template></td>
          </tr></tbody>
        </table></div><p v-else-if="rota.state.value==='ready'" class="ui-empty">暂无即将开始或执行中的班次</p>
      </template>
    </template>
  </section>
</template>
<style scoped>
fieldset { border: 0; padding: .75rem 0; }
fieldset label { display: inline-flex; align-items: center; gap: .3rem; margin: .3rem .8rem .3rem 0; }
</style>
