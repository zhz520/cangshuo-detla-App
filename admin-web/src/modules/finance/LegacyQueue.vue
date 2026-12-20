<script setup lang="ts">
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import {computed,onScopeDispose,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context.ts'
import {adminId,cursor} from '../../core/decimal.ts'
import {readableError,type AdminPath} from '../../core/api.ts'

const props=defineProps<{kind:'fees'|'invoices'|'levels'|'promoters'|'roles'}>()
const {api,session,can}=useAdmin()
const permissions={fees:'A4.read',invoices:'A6.read',levels:'A13.read',promoters:'A14.read',roles:'A12.read'}
const permitted=computed(()=>can(permissions[props.kind]))
const live=ref(false),page=ref(1),positions=ref(['0']),error=ref(''),busy=ref(false)
type Row={reference:string;target:string;state:string;at:string}
const rows=shallowRef<{items:Row[];more:boolean}>()
let request:AbortController|undefined
const states:Record<string,string>={PENDING:'旧流程待审',APPROVED:'已通过',REJECTED:'已驳回',EXPIRED:'已过期',AWAITING_TAX_PROVIDER:'待外部开票'}
function object(value:unknown):Record<string,unknown>{
  if(!value||typeof value!=='object'||Array.isArray(value))throw new TypeError()
  return value as Record<string,unknown>
}
function decode(roles:boolean,index:number){
  return (value:unknown)=>{
    const data=roles?null:object(value),items=roles?value:data?.items
    if(!Array.isArray(items)||items.length>30||(!roles&&(data?.page!==index||typeof data.hasMore!=='boolean')))throw new TypeError()
    return {items:items.map(value=>{
      const d=object(value)
      const state=roles?'PENDING':d.state
      if(typeof state!=='string'||!Object.hasOwn(states,state)||typeof d.createdAt!=='string'||d.createdAt.length>40)throw new TypeError()
      return {reference:adminId(roles?d.requestId:d.proposalId),target:cursor(roles?d.actorId:d.targetId),state:states[state]!,at:d.createdAt}
    }),more:roles?items.length===30:data?.hasMore===true}
  }
}
function reset(){request?.abort();request=undefined;rows.value=undefined;busy.value=false;error.value='';page.value=1;positions.value=['0'];live.value=false}
watch(()=>[props.kind,session.value?.epoch,permitted.value],reset,{flush:'sync'})
onScopeDispose(reset)
async function read(index:number){
  if(!permitted.value||!session.value||index<1||busy.value)return
  request?.abort();const ctrl=new AbortController();request=ctrl;live.value=true
  const roles=props.kind==='roles'
  const path:AdminPath=roles?'/admin-role-requests':('/ops/'+props.kind+'/proposals') as AdminPath
  const previous=positions.value[index-1]??rows.value?.items.at(-1)?.reference
  if(roles&&previous===undefined)return
  busy.value=true;error.value=''
  try{
    const data=await api.get(path,{decode:decode(roles,index),query:roles?{after:previous,limit:30}:{page:index},signal:ctrl.signal})
    if(ctrl.signal.aborted)return
    if(roles&&previous!==undefined)positions.value[index-1]=previous
    rows.value=data;page.value=index
  }catch(e){if(!ctrl.signal.aborted)error.value=readableError(e)}
  finally{if(!ctrl.signal.aborted)busy.value=false}
}
</script>

<template>
  <ArtCard as="section" v-if="permitted" class="ui-panel">
    <header class="ui-toolbar">
      <h2>历史审批记录</h2>
      <ArtButton native-type="button" class="ui-btn" :disabled="busy" @click="read(page)">{{live?'刷新':'查看旧流程'}}</ArtButton>
    </header>
    <p v-if="live">旧记录仅供核对。新的管理操作须走本页表单与相应资格、复核要求，不能通过旧入口审批。</p>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
    <ArtLoading v-else-if="busy" />
    <ElEmpty v-else-if="rows && !rows.items.length" class="ui-empty" :image-size="82"><template #description>没有历史审批记录。</template></ElEmpty>
    <div v-if="rows?.items.length" class="ui-table-wrap">
      <ArtTable :data="rows.items" row-key="reference">
        <ElTableColumn label="记录" min-width="210">
          <template #default="{ row }">{{row.reference}}</template>
        </ElTableColumn>
        <ElTableColumn label="对象" min-width="165">
          <template #default="{ row }">{{row.target}}</template>
        </ElTableColumn>
        <ElTableColumn label="状态" min-width="165">
          <template #default="{ row }">{{row.state}}</template>
        </ElTableColumn>
        <ElTableColumn label="提交时间" min-width="165">
          <template #default="{ row }">{{row.at}}</template>
        </ElTableColumn>
      </ArtTable>
    </div>
    <div v-if="rows" class="ui-toolbar">
      <ArtButton native-type="button" class="ui-btn" :disabled="page===1||busy" @click="read(page-1)">上一页</ArtButton>
      <span>第 {{page}} 页</span>
      <ArtButton native-type="button" class="ui-btn" :disabled="!rows.more||busy" @click="read(page+1)">下一页</ArtButton>
    </div>
  </ArtCard>
</template>
