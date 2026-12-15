<script setup lang="ts">
import {computed,onBeforeUnmount,reactive,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import {formatCents} from '../../core/decimal'
import {maintenanceDraft} from './contracts'
import {hint,overview,type Action} from './lifecycle'
import ConfirmAction from './ConfirmAction.vue'
const {session,can,navigate,api}=useAdmin()
const board=shallowRef<ReturnType<typeof overview>>(),action=shallowRef<Action>()
const form=reactive({enabled:false,message:'',recoveryAt:''})
const busy=ref(false),error=ref(''),notice=ref('')
let ctrl:AbortController|undefined
const todo=computed(()=>{const b=board.value;return b?String(BigInt(b.intake)+BigInt(b.referrals)+BigInt(b.runoff)):'0'})
const cards=computed(()=>{
  const b=board.value
  return b?[
    ['私域俱乐部',b.clubs,'营业中 '+b.activeClubs+' 家'],['平台用户',b.users,'有效登录会话 '+b.sessions],
    ['私域订单',b.orders,'不含官方模拟单'],['累计实付 GMV','¥'+formatCents(b.gmv),'支付成功口径'],
    ['微信分账净收入','¥'+formatCents(b.cash),'已扣除退佣'],['净抵扣金核销','¥'+formatCents(b.rebates),'已扣除退回']
  ]:[]
})
async function load(){
  ctrl?.abort();ctrl=new AbortController()
  const signal=ctrl.signal;busy.value=true;error.value='';board.value=undefined;action.value=undefined
  try{
    if(!session.value||!can('A1.read'))return
    const data=await api.get('/ops/lifecycle/dashboard',{decode:overview,signal})
    if(!signal.aborted){board.value=data;Object.assign(form,data.current)}
  }catch(e){if(!signal.aborted)error.value=hint(e)}
  finally{if(!signal.aborted)busy.value=false}
}
watch(()=>session.value?.epoch,()=>{notice.value='';void load()},{immediate:true})
onBeforeUnmount(()=>ctrl?.abort())
function confirm(){
  if(!board.value||!can('A1.write'))return
  try{
    const data=maintenanceDraft({...form,recoveryAt:form.enabled?form.recoveryAt:''})
    action.value={path:'/ops/lifecycle/maintenance',expect:'PUBLISHED',
      title:data.enabled?'开启系统维护':'发布公告并保持正常服务',
      description:(data.enabled?'将暂停新订单等写入，查单和申诉仍可用。':'维护限制将立即解除。')+'\n公告：'+data.message,
      body:{...data,revision:board.value.revision}}
  }catch(e){error.value=hint(e)}
}
function saved(){notice.value='维护设置已发布。';void load()}
</script>
<template>
  <section class="ui-page">
    <header class="ui-page-head"><div><h1>平台经营大盘</h1><p v-if="board">更新于 {{board.asOf.replace('T',' ')}} UTC</p></div>
      <button class="ui-btn" :disabled="busy" @click="load">刷新</button></header>
    <p v-if="busy" class="ui-skeleton">正在读取经营数据…</p>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
    <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <template v-if="board">
      <div class="ui-grid lc-cards">
        <article v-for="[name,amount,note] in cards" :key="name" class="ui-panel">
          <h2>{{name}}</h2><strong>{{amount}}</strong><p>{{note}}</p>
        </article>
      </div>
      <section class="ui-panel"><h2>待办工单 · {{todo}}</h2>
        <div class="ui-toolbar">
          <button class="ui-btn" :disabled="!can('A2.read')" @click="navigate('a2.intakes')">入驻审查 {{board.intake}}</button>
          <button class="ui-btn" :disabled="!can('A3.read')" @click="navigate('a3.referrals')">收款变更 {{board.referrals}}</button>
          <button class="ui-btn" :disabled="!can('A3.read')" @click="navigate('a3.closures')">关店清偿 {{board.runoff}}</button>
        </div>
      </section>
      <section class="ui-panel"><h2>系统维护 · {{board.current.enabled?'维护中':'正常服务'}}</h2>
        <form v-if="can('A1.write')" class="lc-form" @submit.prevent="confirm">
          <label><input type="checkbox" v-model="form.enabled" role="switch"/> 开启维护模式</label>
          <label>维护公告<textarea v-model="form.message" class="ui-input" maxlength="160" required /></label>
          <label v-if="form.enabled">预计恢复时间（可选，UTC）<input v-model="form.recoveryAt" class="ui-input" placeholder="留空则不显示预计恢复时间" /></label>
          <button class="ui-btn ui-btn--primary">发布维护设置</button>
        </form>
        <p v-else>{{board.current.message}} {{board.current.recoveryAt}}</p>
      </section>
      <p class="ui-status">未关闭会话 {{board.chats}} · 推送通道{{board.push==='CONFIGURED'?'已配置':'未配置'}}</p>
    </template>
    <ConfirmAction v-if="action" v-bind="action" @cancel="action=undefined" @saved="saved"/>
  </section>
</template>
<style scoped>
.lc-cards{grid-template-columns:repeat(auto-fit,minmax(min(17rem,100%),1fr))}
.lc-cards strong{font-size:1.65rem;letter-spacing:-.025em;overflow-wrap:anywhere;font-variant-numeric:tabular-nums}
.lc-cards p{margin-bottom:0}.lc-form{display:grid;gap:1rem;max-width:44rem}
.lc-form .ui-input{display:block;width:100%;margin-top:.45rem}.lc-form button{justify-self:start}
</style>
