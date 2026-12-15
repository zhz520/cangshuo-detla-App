<script setup lang="ts">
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
      <button class="ui-btn" :disabled="busy" @click="refresh()">刷新</button>
    </header>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p><p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <section v-if="dictionary" class="ui-panel">
      <h2>全平台违禁词 · {{terms.length}} / 256</h2>
      <div class="ui-toolbar"><input v-model.trim="query" class="ui-input" aria-label="搜索违禁词" placeholder="搜索词库">
        <form v-if="write" class="ui-toolbar" @submit.prevent="save()">
          <input v-model.trim="input" class="ui-input" required maxlength="30" aria-label="违禁词" :placeholder="editing?'修改 '+editing:'新违禁词'">
          <button class="ui-btn ui-btn--primary" :disabled="busy||!editing&&terms.length>=256">{{editing?'保存修改':'新增'}}</button>
          <button v-if="editing" type="button" class="ui-btn" @click="editing='';input=''">取消</button>
        </form>
      </div>
      <p v-if="!visible.length" class="ui-empty">{{terms.length?'没有匹配的条目':'尚未添加违禁词'}}</p>
      <div v-else class="ui-table-wrap"><table class="ui-table"><thead><tr><th>违禁词</th><th v-if="write">操作</th></tr></thead>
        <tbody><tr v-for="t in visible" :key="t"><td>{{t}}</td><td v-if="write">
          <button class="ui-btn ui-btn--quiet" :disabled="busy" @click="editing=t;input=t">编辑</button>
          <button class="ui-btn ui-btn--danger" :disabled="busy" @click="save(t)">删除</button>
        </td></tr></tbody>
      </table></div>
    </section>
    <section v-if="dictionary" class="ui-panel">
      <h2>跨店黑名单</h2>
      <p>按已实名主体或唯一有效的推送设备登记匹配。未验证或匹配多台设备时拒绝变更。规则持续至人工解封，不回传实名或设备原始标识。</p>
      <form v-if="write" class="ui-toolbar" @submit.prevent="restrict">
        <input v-model.trim="shortId" class="ui-input" type="text" required autocomplete="off" maxlength="8" pattern="[0-9]{7,8}" placeholder="确认用户短号" aria-label="用户短号">
        <select v-model="scope" class="ui-input" :disabled="!!selected" aria-label="限制范围">
          <option value="PERSON">实名主体</option><option value="DEVICE">已验证设备登记</option>
        </select>
        <select v-if="!selected?.blocked" v-model="reason" class="ui-input" aria-label="限制原因">
          <option value="FRAUD">欺诈</option><option value="HARASSMENT">骚扰</option><option value="PROHIBITED_CONTENT">违禁内容</option>
        </select>
        <button class="ui-btn ui-btn--primary" :disabled="busy">{{selected?.blocked?'确认解封':'确认拉黑'}}</button>
        <button v-if="selected" class="ui-btn" type="button" @click="reset">取消 {{selected.target.slice(6)}}</button>
      </form>
      <p v-if="!choices.length" class="ui-empty">暂无跨店限制记录</p>
      <div v-else class="ui-table-wrap"><table class="ui-table">
        <thead><tr><th>脱敏编号</th><th>匹配依据</th><th>影响范围</th><th>原因</th><th>变更时间（UTC）</th><th>状态</th><th v-if="write">操作</th></tr></thead>
        <tbody><tr v-for="c in choices" :key="c.target">
          <td>{{c.target.slice(6)}}</td><td>{{c.scope==='PERSON'?'实名主体':'设备登记'}}</td><td>{{c.extended?'新单、私聊与售前':'仅聊天'}}</td>
          <td>{{reasonName[c.reason]}}</td><td>{{c.date}}</td><td>{{c.blocked?'限制中':'已解除'}}</td>
          <td v-if="write"><button class="ui-btn" :disabled="busy" @click="select(c)">{{c.blocked?'解封':'重新拉黑'}}</button></td>
        </tr></tbody>
      </table></div>
      <div class="ui-toolbar">
        <button v-if="cursor" class="ui-btn" :disabled="busy" @click="refresh('')">首页</button>
        <button v-if="more" class="ui-btn" :disabled="busy" @click="refresh(choices.at(-1)?.target.slice(6))">下一页</button>
      </div>
    </section>
    <ConfirmAction v-if="confirm" :label="confirm.label" @cancel="confirm=null" @confirm="commit($event,refresh)"/>
  </main>
</template>
<style scoped>
.ui-panel p{color:var(--ui-muted);font-size:13px}.ui-panel>.ui-toolbar,.ui-table-wrap{margin-top:14px}
.ui-table-wrap{max-height:420px}.ui-table td button+button{margin-left:8px}
</style>
