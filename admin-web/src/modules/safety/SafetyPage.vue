<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtForm from '../../components/art/ArtForm.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'
import {onMounted,ref,computed} from 'vue'
import {words,obj} from './contracts.ts'
import {restrictionChoice,restrictionDraft,type RestrictionChoice,type RestrictionScope} from '../../features/compliance/restrictions.ts'
import {useDesk} from './useDesk.ts'
import ConfirmAction from './ConfirmAction.vue'

const {write,error,notice,busy,confirm,prepare,read,load,commit}=useDesk('A9')
const reasonName:Record<string,string>={HARASSMENT:'骚扰',PROHIBITED_CONTENT:'违禁内容',FRAUD:'欺诈',REVOKE:'已解除'}
function blacklist(v:unknown){
  const p=obj(v)
  if(!Array.isArray(p.records)||p.records.length>100||typeof p.more!=='boolean')throw new TypeError()
  const records=p.records.map(y=>{
    const e=obj(y)
    if(typeof e.target!=='string'||typeof e.revision!=='string'||typeof e.extended!=='boolean'||
      typeof e.reason!=='string'||!Object.hasOwn(reasonName,e.reason)||typeof e.decidedAt!=='string')throw new TypeError()
    return {...restrictionChoice(e.target,e.revision,e),reason:e.reason,extended:e.extended,date:e.decidedAt.slice(0,16)}
  })
  return {records,more:p.more}
}
const dictionary=ref<ReturnType<typeof words>>(),choices=ref<ReturnType<typeof blacklist>['records']>([])
const cursor=ref(''),more=ref(false)
const tableSize=ref<'small'|'default'|'large'>('default'),tableStripe=ref(true),tableBorder=ref(false),tableFullscreen=ref(false)
const query=ref(''),input=ref(''),editing=ref('')
const shortId=ref(''),scope=ref<RestrictionScope>('PERSON'),reason=ref('FRAUD'),selected=ref<RestrictionChoice|null>(null)
const terms=computed(()=>dictionary.value?.active?.terms??[])
const visible=computed(()=>terms.value.filter(t=>t.includes(query.value.normalize('NFKC').toLowerCase())))
function reset(){shortId.value='';selected.value=null;scope.value='PERSON';reason.value='FRAUD'}
function refresh(after=cursor.value){
  reset();editing.value='';input.value='';dictionary.value=undefined;choices.value=[];more.value=false
  return load(()=>Promise.all([read('/ops/publishing/words',words),read('/ops/publishing/blacklist',blacklist,{after:after||undefined})]),([v,state])=>{
    dictionary.value=v;choices.value=state.records;more.value=state.more;cursor.value=after
  })
}
onMounted(()=>refresh())
function save(remove?:string){
  const b=dictionary.value
  if(!b)return
  const term=input.value.trim().normalize('NFKC').toLowerCase()
  if(!remove&&(!/^[\p{Script=Han}a-z0-9]{2,30}$/u.test(term)||terms.value.includes(term))){
    error.value='请输入 2 至 30 个汉字、英文字母或数字，不得与现有词重复。';return
  }
  const entries=terms.value.filter(t=>t!==(remove??editing.value))
  if(!remove)entries.push(term)
  const action=remove?'删除「'+remove+'」':editing.value?'将「'+editing.value+'」改为「'+term+'」':'添加「'+term+'」'
  prepare('/ops/publishing/words',{expected:b.revision,seq:b.seq,draft:false,value:{terms:entries}},action+'，新消息立即使用新词库。')
}
function select(row:RestrictionChoice){reset();selected.value=row;scope.value=row.scope}
function restrict(){
  try{
    const d=restrictionDraft({shortId:shortId.value,scope:scope.value,reason:reason.value,selected:selected.value},choices.value)
    prepare('/ops/publishing/restrictions',{seq:Number(d.expected),expected:Number(d.expected),draft:false,value:d.value},d.label+(d.value.blocked?'。全部俱乐部同时限制新单、私聊和售前，直至人工解封。':'。只解除当前所选规则。'))
    shortId.value=''
  }catch{error.value='请核对 7–8 位短号与所选限制对象。'}
}
</script>
<template>
  <main class="ui-page">
    <header class="ui-page-head"><div><h1>违禁词与跨店限制</h1><p>新规则限制新增业务；查单、履约、售后、申诉和账号保护不受黑名单影响。</p></div>
      <ArtButton class="ui-btn" :disabled="busy" @click="refresh()">刷新</ArtButton>
    </header>
    <ArtLoading v-if="busy" />
    <p v-if="error" class="ui-error" role="alert">{{error}}</p><p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <ArtCard as="section" v-if="dictionary" class="ui-panel">
      <h2>全平台违禁词 · {{terms.length}} / 256</h2>
      <div class="ui-toolbar"><ElInput v-model.trim="query" class="art-field" aria-label="搜索违禁词" placeholder="搜索词库" />
        <ArtForm v-if="write" class="ui-toolbar" @submit.prevent="save()">
          <ElInput v-model.trim="input" class="art-field" required maxlength="30" aria-label="违禁词" :placeholder="editing?'修改 '+editing:'新违禁词'" />
          <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="busy||!editing&&terms.length>=256">{{editing?'保存修改':'新增'}}</ArtButton>
          <ArtButton v-if="editing" native-type="button" class="ui-btn" @click="editing='';input=''">取消</ArtButton>
        </ArtForm>
      </div>
      <ElEmpty v-if="!visible.length" class="ui-empty" :image-size="82"><template #description>{{terms.length?'没有匹配的条目':'尚未添加违禁词'}}</template></ElEmpty>
      <div v-else class="ui-table-wrap">
        <ArtTable :data="visible" :row-key="(t: string) => t">
          <ElTableColumn label="违禁词" min-width="138">
            <template #default="{ row: t }">{{t}}</template>
          </ElTableColumn>
          <ElTableColumn v-if="write" label="操作" min-width="250">
            <template #default="{ row: t }">
              <ArtButton link class="ui-btn ui-btn--quiet" :disabled="busy" @click="editing=t;input=t">编辑</ArtButton>
              <ArtButton type="danger" plain class="ui-btn ui-btn--danger" :disabled="busy" @click="save(t)">删除</ArtButton>
            </template>
          </ElTableColumn>
        </ArtTable>
      </div>
    </ArtCard>
    <ArtCard as="section" v-if="dictionary" class="ui-panel" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize"
        v-model:stripe="tableStripe"
        v-model:border="tableBorder"
        v-model:fullscreen="tableFullscreen"
        title="跨店黑名单"
        :show-add="false"
        :searchable="false"
        :loading="busy"
        @refresh="refresh()"
      />
      <p>按已实名主体或唯一有效的推送设备登记匹配。未验证或匹配多台设备时拒绝变更。规则持续至人工解封，不回传实名或设备原始标识。</p>
      <ArtForm v-if="write" class="ui-toolbar" @submit.prevent="restrict">
        <ElInput class="art-field" v-model.trim="shortId" type="text" required autocomplete="off" maxlength="8" pattern="[0-9]{7,8}" placeholder="确认用户短号" aria-label="用户短号" />
        <ElSelect v-model="scope" class="art-choice" :disabled="!!selected" aria-label="限制范围" :teleported="false">
          <ElOption value="PERSON" label="实名主体" /><ElOption value="DEVICE" label="已验证设备登记" />
        </ElSelect>
        <ElSelect v-if="!selected?.blocked" v-model="reason" class="art-choice" aria-label="限制原因" :teleported="false">
          <ElOption value="FRAUD" label="欺诈" /><ElOption value="HARASSMENT" label="骚扰" /><ElOption value="PROHIBITED_CONTENT" label="违禁内容" />
        </ElSelect>
        <ArtButton native-type="submit" type="primary" class="ui-btn ui-btn--primary" :disabled="busy">{{selected?.blocked?'确认解封':'确认拉黑'}}</ArtButton>
        <ArtButton v-if="selected" class="ui-btn" native-type="button" @click="reset">取消 {{selected.target.slice(6)}}</ArtButton>
      </ArtForm>
      <ElEmpty v-if="!choices.length" class="ui-empty" :image-size="82"><template #description>暂无跨店限制记录</template></ElEmpty>
      <div v-else class="ui-table-wrap">
        <ArtTable :data="choices" row-key="target" :size="tableSize" :stripe="tableStripe" :border="tableBorder">
          <ElTableColumn label="脱敏编号" min-width="165">
            <template #default="{ row: c }">{{c.target.slice(6)}}</template>
          </ElTableColumn>
          <ElTableColumn label="匹配依据" min-width="138">
            <template #default="{ row: c }">{{c.scope==='PERSON'?'实名主体':'设备登记'}}</template>
          </ElTableColumn>
          <ElTableColumn label="影响范围" min-width="138">
            <template #default="{ row: c }">{{c.extended?'新单、私聊与售前':'仅聊天'}}</template>
          </ElTableColumn>
          <ElTableColumn label="原因" min-width="138">
            <template #default="{ row: c }">{{reasonName[c.reason]}}</template>
          </ElTableColumn>
          <ElTableColumn label="变更时间（UTC）" min-width="165">
            <template #default="{ row: c }">{{c.date}}</template>
          </ElTableColumn>
          <ElTableColumn label="状态" min-width="165">
            <template #default="{ row: c }">{{c.blocked?'限制中':'已解除'}}</template>
          </ElTableColumn>
          <ElTableColumn v-if="write" label="操作" min-width="250">
            <template #default="{ row: c }"><ArtButton class="ui-btn" :disabled="busy" @click="select(c)">{{c.blocked?'解封':'重新拉黑'}}</ArtButton></template>
          </ElTableColumn>
        </ArtTable>
      </div>
      <div class="ui-toolbar">
        <ArtButton v-if="cursor" class="ui-btn" :disabled="busy" @click="refresh('')">首页</ArtButton>
        <ArtButton v-if="more" class="ui-btn" :disabled="busy" @click="refresh(choices.at(-1)?.target.slice(6))">下一页</ArtButton>
      </div>
    </ArtCard>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm=null" @confirm="commit($event,refresh)"/>
  </main>
</template>
<style scoped>
.ui-panel p{color:var(--ui-muted);font-size:13px}.ui-panel>.ui-toolbar,.ui-table-wrap{margin-top:14px}
.ui-table-wrap{max-height:420px}.ui-table td button+button{margin-left:8px}
</style>
