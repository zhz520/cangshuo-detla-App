<script setup lang="ts">
import ArtRequiredSelect from '../../ui/art/ArtRequiredSelect.vue'
import ArtDateField from '../../ui/art/ArtDateField.vue'
import ArtButton from '../../ui/art/ArtButton.vue'
import { ElCheckbox, ElCheckboxGroup } from 'element-plus/es/components/checkbox/index'
import { ElTag } from 'element-plus/es/components/tag/index'
import { ElTabs, ElTabPane } from 'element-plus/es/components/tabs/index'
import ArtTable from '../../ui/art/ArtTable.vue'
import ArtTableHeader from '../../ui/art/ArtTableHeader.vue'
import ArtEmpty from '../../ui/art/ArtEmpty.vue'
import ArtForm from '../../ui/art/ArtForm.vue'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElAlert } from 'element-plus/es/components/alert/index'
import { computed, onMounted, ref } from 'vue'
import { useMerchant } from '../../core/context'
import { ack, editor, shifts, label, assignableRole, editableRole, editableStaff, shift } from './contracts'
import { timeText, useAction, usePanel } from './useM5'
import WorkDialog from '../../ui/WorkDialog.vue'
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
const tableSize=ref<'small'|'default'|'large'>('default')
const tableStripe=ref(true)
const tableBorder=ref(false)
const tableFullscreen=ref(false)
const mode=ref<'hire'|'grant'|'role'|'suspend'|'remove'|null>(null)
const targetStaff=ref<Staff|null>(null), targetRole=ref<Role|null>(null)
const name=ref(''),shortId=ref(''),grantIds=ref<string[]>([]),permissions=ref<string[]>([]),events=ref<string[]>([])
const workWho=ref(''),start=ref(''),end=ref(''),cancelId=ref(''),verified=ref(false)
const staffSearch=ref(''),duty=ref(''),shiftDay=ref(''),shiftStaff=ref('')
const staffRows=computed(()=>crew.data.value?.staff.filter(s=>
  (!duty.value||s.dutyStatus===duty.value) &&
  [s.name,...s.roleIds.map(roleName)].some(t=>t.toLowerCase().includes(staffSearch.value.trim().toLowerCase())))??[])
const shiftRows=computed(()=>rota.data.value?.filter(s=>
  (!shiftDay.value || (s.startAt.slice(0,10)<=shiftDay.value && s.endAt>shiftDay.value+'T00:00:00')) &&
  (!shiftStaff.value || s.staffId===shiftStaff.value))??[])
const overlap=computed(()=>{
  const proposed=shift(start.value,end.value)
  if(!proposed)return
  return rota.data.value?.find(s=>s.staffId===workWho.value &&
    Date.parse(s.startAt+'+08:00')<Date.parse(proposed.end+'+08:00') &&
    Date.parse(s.endAt+'+08:00')>Date.parse(proposed.start+'+08:00'))
})
function duration(hours:number){
  const begin=Date.parse(start.value+'Z')
  if(Number.isFinite(begin))end.value=new Date(begin+hours*3600000).toISOString().slice(0,16)
}
function schedule(person:Staff){
  if(person.status!=='ACTIVE')return
  select('rota')
  workWho.value=shiftStaff.value=person.staffId
  start.value=end.value=shiftDay.value=''
}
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
    return action.submit('POST',`/staff/${who.staffId}/suspend`,{query,decode:ack},refresh,'已停职，已发起待办交接。')
  if(mode.value==='remove'&&verified.value)
    return action.submit('DELETE',`/staff/${who.staffId}`,{query,decode:ack},refresh,'已办理离职，已发起待办交接。')
}
function rolesValid(){return grantIds.value.length>0&&grantIds.value.every(id=>eligibleRoles.value.some(r=>r.roleId===id))}
function addShift(){
  if(!action.beforeSubmit(allowed())||!crew.data.value?.staff.some(s=>s.staffId===workWho.value&&s.status==='ACTIVE'))return
  if(overlap.value)return action.reject('此员工已有重叠班次，请调整时间。')
  const body=shift(start.value,end.value)
  if(!body)return action.reject('请填写未来的北京时间，单次排班须在 24 小时以内。')
  action.submit('POST',`/staff/${workWho.value}/shifts`,{body,decode:ack},()=>{start.value='';end.value='';void rota.load()},'已安排班次')
}
function cancelShift(v:ReturnType<typeof shifts>[number]){
  if(!action.beforeSubmit(allowed())||v.state!=='PLANNED')return
  if(!shift(v.startAt,v.endAt))return action.reject('班次已开始或状态变化，请刷新后核对。')
  const body=shift(v.startAt,v.endAt)!
  action.submit('POST',`/staff/${v.staffId}/cancel-shift`,{body,decode:ack},()=>{cancelId.value='';void rota.load()},'已取消班次')
}
</script>
<template>
  <section class="ui-page">
    <header class="art-card-header ui-page-head"><h1>员工与排班</h1><ArtButton class="ui-btn" @click="refresh">刷新</ArtButton></header>
    <ElTabs :model-value="view" @tab-change="(name) => select(name as 'staff'|'roles'|'rota')">
      <ElTabPane name="staff" label="员工档案" />
      <ElTabPane name="roles" label="角色权限" />
      <ElTabPane name="rota" label="排班监控" />
    </ElTabs>
    <ActionFeedback v-if="!mode" v-bind="{error:action.error.value,note:action.note.value,canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
    <PanelFeedback :state="crew.state.value" :error="crew.error.value" @reload="refresh"/>
    <template v-if="crew.data.value">
      <article v-if="view==='staff'" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          :title="'员工 · ' + staffRows.length"
          :loading="crew.state.value==='loading'"
          @refresh="refresh"
        >
          <template #left>
            <ElInput v-model="staffSearch" type="search" clearable class="art-input" style="width:170px" aria-label="搜索员工或角色" placeholder="员工姓名 / 角色" autocomplete="off"/>
            <ElSelect class="art-select" style="width:140px" v-model="duty" aria-label="在岗筛选" :empty-values="[null,undefined]"><ElOption value="" label="全部在岗状态"/>
              <ElOption value="ON_DUTY" label="在岗"/><ElOption value="OFF_DUTY" label="下班"/></ElSelect>
            <ArtButton type="primary" class="ui-btn ui-btn--primary" @click="choose('hire')">新增员工</ArtButton>
          </template>
        </ArtTableHeader>
        <div v-if="staffRows.length" class="ui-table-wrap"><ArtTable :data="staffRows" row-key="staffId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'name', label:'员工', minWidth:164 },
            { prop:'roleIds', label:'角色', minWidth:164 },
            { prop:'status', label:'雇佣状态', minWidth:96 },
            { prop:'dutyStatus', label:'在岗状态', minWidth:96 },
            { prop:'actions', label:'操作', minWidth:275 },
          ]">
            <template #name="{ row:s }">{{s.name}} <small v-if="s.owner">店主</small><small v-else-if="s.self">本人</small></template>
            <template #roleIds="{ row:s }">{{s.roleIds.map(roleName).join('、')}}</template>
            <template #status="{ row:s }">{{label(s.status)}}</template>
            <template #dutyStatus="{ row:s }">
              <ElTag disable-transitions class="ui-badge" :class="s.dutyStatus==='ON_DUTY'?'ui-badge--ok':''">{{label(s.dutyStatus)}}</ElTag>
              <ArtButton type="primary" link v-if="s.status==='ACTIVE'" class="ui-btn ui-btn--link" @click="schedule(s)">排班</ArtButton>
            </template>
            <template #actions="{ row:s }">
              <div v-if="editableStaff(s)" class="ui-toolbar">
              <ArtButton class="ui-btn" @click="choose('grant',s)">调整角色</ArtButton>
              <ArtButton class="ui-btn" @click="choose('suspend',s)">停职</ArtButton>
              <ArtButton class="ui-btn" @click="choose('remove',s)">离职</ArtButton>
              </div><span v-else>—</span>
            </template>
          </ArtTable></div><ArtEmpty v-else>暂无可见员工</ArtEmpty>
      </article>
      <article v-if="view==='roles'" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
        <ArtTableHeader
          v-model:table-size="tableSize"
          v-model:stripe="tableStripe"
          v-model:border="tableBorder"
          v-model:fullscreen="tableFullscreen"
          title="角色"
          :loading="crew.state.value==='loading'"
          @refresh="refresh"
        >
          <template #left>
            <ArtButton type="primary" class="ui-btn ui-btn--primary" @click="choose('role')">新增角色</ArtButton>
          </template>
        </ArtTableHeader>
        <div v-if="crew.data.value.roles.length" class="ui-table-wrap"><ArtTable :data="crew.data.value.roles" row-key="roleId" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'name', label:'角色', minWidth:164 },
            { prop:'permissions', label:'权限', minWidth:164 },
            { prop:'pushEvents', label:'推送事件', minWidth:164 },
            { prop:'actions', label:'操作', minWidth:144 },
          ]">
            <template #name="{ row:r }">{{r.name}}</template>
            <template #permissions="{ row:r }">{{r.permissions.map(p=>crew.data.value?.catalog.find(item=>item.code===p)?.label??p).join('、')}}</template>
            <template #pushEvents="{ row:r }">{{r.pushEvents.map(e=>crew.data.value?.events.find(item=>item.code===e)?.label??e).join('、')||'—'}}</template>
            <template #actions="{ row:r }"><ArtButton v-if="editableRole(r)" class="ui-btn" @click="choose('role',undefined,r)">编辑</ArtButton><span v-else>受保护</span></template>
          </ArtTable></div><ArtEmpty v-else>暂无角色</ArtEmpty>
      </article>
      <WorkDialog v-if="mode" :busy="action.busy.value" @cancel="reset" :label="mode==='hire'?'新增员工':mode==='grant'?'调整员工角色':mode==='role'?(targetRole?'编辑角色':'新增角色'):mode==='suspend'?'确认停职':'确认离职'">
      <ArtForm class="staff-editor" @submit.prevent="save">
        <strong v-if="targetStaff">{{ targetStaff.name }}</strong>
        <ActionFeedback v-bind="{error:action.error.value,note:'',canRetry:action.canRetry.value}" @retry="action.retry" @clear="action.clear"/>
        <label v-if="mode==='hire'">本门店用户短 ID <ElInput class="art-input" v-model.trim="shortId" pattern="[0-9]{7,8}" inputmode="numeric" maxlength="8" required/></label>
        <label v-if="mode==='hire'||mode==='role'">名称 <ElInput class="art-input" v-model.trim="name" maxlength="64" required/></label>
        <fieldset v-if="mode==='hire'||mode==='grant'"><legend>选择角色（权限取并集）</legend>
          <ElCheckboxGroup v-model="grantIds">
            <ElCheckbox v-for="r in eligibleRoles" :key="r.roleId" :value="r.roleId">{{r.name}}</ElCheckbox>
          </ElCheckboxGroup>
          <ArtEmpty v-if="!eligibleRoles.length">无可授予角色</ArtEmpty>
        </fieldset>
        <fieldset v-if="mode==='role'"><legend>可授予权限</legend>
          <ElCheckboxGroup v-model="permissions">
            <ElCheckbox v-for="p in permissionsToGrant" :key="p.code" :value="p.code">{{p.label}}</ElCheckbox>
          </ElCheckboxGroup>
        </fieldset>
        <fieldset v-if="mode==='role'&&eligibleEvents.length"><legend>推送事件</legend>
          <ElCheckboxGroup v-model="events">
            <ElCheckbox v-for="e in eligibleEvents" :key="e.code" :value="e.code">{{e.label}}</ElCheckbox>
          </ElCheckboxGroup>
        </fieldset>
        <ElCheckbox v-if="mode==='remove'||mode==='suspend'" v-model="verified">我已确认人员及待办交接，员工权限将立即收回</ElCheckbox>
        <div class="ui-toolbar">
          <ArtButton native-type="submit" class="ui-btn" :disabled="!action.beforeSubmit(allowed())||((mode==='remove'||mode==='suspend')&&!verified)" :loading="action.busy.value">保存</ArtButton>
          <ArtButton class="ui-btn" :disabled="action.busy.value" @click="reset">取消</ArtButton>
        </div>
      </ArtForm>
      </WorkDialog>
      <template v-if="view==='rota'">
        <ArtForm class="art-card ui-panel ui-toolbar" @submit.prevent="addShift">
          <ArtRequiredSelect v-model="workWho" label="在职员工" placeholder="选择员工"
            :options="crew.data.value.staff.filter(x=>x.status==='ACTIVE').map(s=>({value:s.staffId,label:s.name}))"/>
          <ArtDateField label="上班（北京时间）" v-model="start" type="datetime-local" required/>
          <ArtDateField label="下班（北京时间）" v-model="end" type="datetime-local" required/>
          <div class="ui-toolbar">
            <ArtButton v-for="hours in [4,8,12]" :key="hours" class="ui-btn" :disabled="!start" @click="duration(hours)">{{ hours }} 小时</ArtButton>
            <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="!!overlap || !action.beforeSubmit(allowed())" :loading="action.busy.value">新增班次</ArtButton>
          </div>
          <ElAlert v-if="overlap" class="ui-error" type="error" :closable="false"><template #title>与 {{ timeText(overlap.startAt) }} 至 {{ timeText(overlap.endAt) }} 的班次重叠</template></ElAlert>
        </ArtForm>
        <PanelFeedback :state="rota.state.value" :error="rota.error.value" @reload="rota.load"/>
        <div v-if="rota.data.value?.length" class="ui-filter-bar">
          <div class="ui-toolbar">
            <ElSelect v-model="shiftStaff" class="art-select" aria-label="按员工筛选班次" @change="cancelId=''" :empty-values="[null,undefined]"><ElOption value="" label="全部员工"/>
              <ElOption v-for="s in crew.data.value.staff.filter(x=>x.status==='ACTIVE')" :key="s.staffId" :value="s.staffId" :label="s.name"/>
            </ElSelect>
            <ArtDateField label="排班日（上海）" type="date" v-model="shiftDay" @change="cancelId=''"/>
            <ArtButton text class="ui-btn ui-btn--quiet" @click="shiftStaff='';shiftDay='';cancelId=''">重置</ArtButton>
          </div>
          <span>最近 {{ rota.data.value.length }} 个班次 · 匹配 {{ shiftRows.length }}</span>
        </div>
        <div v-if="shiftRows.length" class="art-card ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
          <ArtTableHeader
            v-model:table-size="tableSize"
            v-model:stripe="tableStripe"
            v-model:border="tableBorder"
            v-model:fullscreen="tableFullscreen"
            title="排班记录"
            :loading="rota.state.value==='loading'"
            @refresh="rota.load"
          />
          <ArtTable :data="shiftRows" :row-key="line => line.staffId+line.startAt" :size="tableSize" :stripe="tableStripe" :border="tableBorder" :columns="[
            { prop:'name', label:'员工', minWidth:164 },
            { prop:'startAt', label:'开始', minWidth:164 },
            { prop:'endAt', label:'结束', minWidth:164 },
            { prop:'state', label:'状态', minWidth:96 },
            { prop:'actions', label:'操作', minWidth:275 },
          ]">
            <template #name="{ row:line }">{{line.name}}</template>
            <template #startAt="{ row:line }">{{timeText(line.startAt)}}</template>
            <template #endAt="{ row:line }">{{timeText(line.endAt)}}</template>
            <template #state="{ row:line }"><ElTag disable-transitions class="ui-badge" :class="line.state==='STARTED'?'ui-badge--ok':'ui-badge--accent'">{{label(line.state)}}</ElTag></template>
            <template #actions="{ row:line }">
              <template v-if="line.state==='PLANNED'">
              <ArtButton v-if="cancelId!==line.staffId+line.startAt" class="ui-btn" @click="cancelId=line.staffId+line.startAt">撤班</ArtButton>
              <div v-else class="ui-toolbar">
              <ArtButton type="danger" plain class="ui-btn ui-btn--danger" :disabled="!action.beforeSubmit(allowed())" @click="cancelShift(line)">确认撤班</ArtButton>
              <ArtButton class="ui-btn" @click="cancelId=''">保留</ArtButton>
              </div>
              </template>
            </template>
          </ArtTable></div><ArtEmpty v-else-if="rota.state.value==='ready'">{{ rota.data.value?.length?'没有符合筛选的班次':'暂无即将开始或执行中的班次' }}</ArtEmpty>
      </template>
    </template>
  </section>
</template>
<style scoped>
.staff-editor { display:grid; grid-template-columns:minmax(0,1fr); gap:12px; }
fieldset { border: 0; padding: .75rem 0; }
fieldset label { display: inline-flex; align-items: center; gap: .3rem; margin: .3rem .8rem .3rem 0; }
</style>
