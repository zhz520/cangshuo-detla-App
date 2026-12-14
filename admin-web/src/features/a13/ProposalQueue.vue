<script setup lang="ts">
import {computed} from 'vue'
import type {AdminPath} from '../../core/api.ts'
import {useAdmin} from '../../core/context.ts'
import {canReview,levelTerms,pageOf,promoterTerms,ratio,readProposal,stateName,type LevelTerms,type PromoterTerms} from './partner.ts'
import {useRead} from './useRead.ts'
import {useAction} from './useAction.ts'
const props=defineProps<{kind:'levels'|'promoters';area:'A13'|'A14'}>()
const emit=defineEmits<{changed:[]}>()
const {can}=useAdmin()
const {page,data,busy,error,go,load}=useRead(props.area+'.read',props.kind==='levels'?'/ops/levels/proposals':'/ops/promoters/proposals',
  v=>pageOf(v,row=>readProposal<LevelTerms|PromoterTerms>(row,props.kind==='levels'?levelTerms:promoterTerms)))
const permission=props.area+'.approve'
const mayApprove=computed(()=>can(permission))
const {pending,busy:saving,error:writeError,message,stage,run,clear}=useAction(permission,async()=>{await load();emit('changed')})
function terms(v:LevelTerms|PromoterTerms):string{
  if('code' in v)return v.name+'（'+v.code+'） / '+ratio(v.shareBps)+' / '+(v.lifetime?'终身':v.months+' 个月')
  return '等级 '+v.levelId+' / '+(v.customBps===null?'继承等级比例':ratio(v.customBps))+' / '+
    (v.customLifetime===null?'继承期限':v.customLifetime?'终身':'非终身')
}
function pick(row:NonNullable<typeof data.value>['items'][number],approve:boolean):void{
  if(!canReview(mayApprove.value,row)||!data.value?.items.includes(row))return
  const path=('/ops/'+props.kind+'/proposals/'+row.proposalId+'/review') as AdminPath
  stage((approve?'通过':'驳回')+'提案 '+row.proposalId+'：'+terms(row.terms),path,{approve})
}
</script>
<template>
  <section class="ui-panel partner-panel" aria-label="异人复核提案">
    <header class="ui-toolbar"><h2>变更提案</h2><button class="ui-btn" type="button" :disabled="busy || saving" @click="load">刷新</button></header>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <p v-if="busy" class="ui-status" role="status">正在读取…</p>
    <p v-else-if="data && !data.items.length" class="ui-empty">没有提案</p>
    <div v-else-if="data" class="ui-table-wrap">
      <table class="ui-table">
        <thead><tr><th scope="col">提案 / 对象</th><th scope="col">变更内容</th><th scope="col">申请时间</th><th scope="col">状态</th><th scope="col">复核</th></tr></thead>
        <tbody><tr v-for="row in data.items" :key="row.proposalId">
          <td>{{ row.proposalId }}<br><small>{{ row.targetId }}</small></td><td>{{ terms(row.terms) }}</td><td>{{ row.createdAt ?? '—' }}</td>
          <td>{{ stateName(row.state) }}<br><small v-if="row.decidedAt">{{ row.decidedAt }}</small></td>
          <td><span v-if="row.ownProposal && row.state==='PENDING'" class="ui-status">本人经办，须异人复核</span>
            <div v-else-if="canReview(mayApprove,row)" class="ui-toolbar">
              <button type="button" class="ui-btn" :disabled="!!pending || saving" @click="pick(row,true)">通过</button>
              <button type="button" class="ui-btn ui-btn--danger" :disabled="!!pending || saving" @click="pick(row,false)">驳回</button>
            </div><span v-else>—</span>
          </td>
        </tr></tbody>
      </table>
    </div>
    <footer class="ui-toolbar">
      <button type="button" class="ui-btn" :disabled="page<=1 || busy || !!pending" @click="go(page-1)">上一页</button>
      <span>第 {{ page }} 页</span>
      <button type="button" class="ui-btn" :disabled="!data?.hasMore || busy || !!pending" @click="go(page+1)">下一页</button>
    </footer>
    <div v-if="pending && mayApprove" class="ui-panel" role="group" aria-label="确认提案复核">
      <p>{{ pending.label }}</p><p class="ui-status">由服务端再次检查两位管理员身份、权限和待处理事项。</p>
      <div class="ui-toolbar">
        <button class="ui-btn ui-btn--primary" type="button" :disabled="saving" @click="run">{{ writeError ? '用原请求重试' : '确认复核' }}</button>
        <button class="ui-btn" type="button" :disabled="saving" @click="clear">取消</button>
      </div>
    </div>
    <p v-if="writeError" class="ui-error" role="alert">{{ writeError }}</p>
    <p v-if="message" class="ui-status" role="status">{{ message }}</p>
  </section>
</template>
<style scoped>
.partner-panel{display:grid;gap:12px}
h2{font-size:17px}
.ui-table td{overflow-wrap:anywhere}
</style>
