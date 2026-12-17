<script setup lang="ts">
import {computed,onBeforeUnmount,reactive,ref,shallowRef,watch} from 'vue'
import {useAdmin} from '../../core/context'
import {formatCents} from '../../core/decimal'
import {hint,maintenanceDraft,overview,type Action} from './lifecycle'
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
    {name:'私域俱乐部',amount:b.clubs,note:'营业中 '+b.activeClubs+' 家',tone:'cobalt',icon:'M3 20h18M5 20V8l7-4 7 4v12M9 20v-5h6v5'},
    {name:'平台用户',amount:b.users,note:'有效登录会话 '+b.sessions,tone:'indigo',icon:'M16 20v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2M9.5 10a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7M21 20v-2a3.5 3.5 0 0 0-2.5-3.3M16.5 3.3a3.5 3.5 0 0 1 0 6.4'},
    {name:'私域订单',amount:b.orders,note:'不含官方模拟单',tone:'sky',icon:'M7 4H5v16h14V4h-2M9 3h6v4H9zM8 11h8m-8 4h5'},
    {name:'累计实付 GMV',amount:'¥'+formatCents(b.gmv),note:'支付成功口径',tone:'emerald',icon:'M4 19V5m0 14h16M7 14l4-4 3 3 5-6'},
    {name:'微信分账净收入',amount:'¥'+formatCents(b.cash),note:'已扣除退佣',tone:'violet',icon:'M3 7h18v11H3zM3 11h18M7 15h4'},
    {name:'净抵扣金核销',amount:'¥'+formatCents(b.rebates),note:'已扣除退回',tone:'amber',icon:'M4 8h16v8H4zM9 8v8M14 12h3'},
  ]:[]
})
const todos=computed(()=>{
  const b=board.value
  return b?[
    {label:'入驻审查',count:b.intake,can:can('A2.read'),route:'a2.intakes' as const},
    {label:'收款变更',count:b.referrals,can:can('A3.read'),route:'a3.referrals' as const},
    {label:'关店清偿',count:b.runoff,can:can('A3.read'),route:'a3.closures' as const},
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
    <header class="ui-page-head">
      <div>
        <h1>平台经营大盘</h1>
        <p v-if="board" class="lc-asof"><i class="ui-dot" aria-hidden="true"></i>更新于 {{board.asOf.replace('T',' ').replace(/\.\d+$/,'')}} UTC</p>
      </div>
      <button class="ui-btn" :disabled="busy" @click="load">
        <svg class="ui-icon" :class="{'ui-spin':busy}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M20 7v5h-5M4 17v-5h5M5 9a7 7 0 0 1 12-3l3 3M4 15l3 3a7 7 0 0 0 12-3"/>
        </svg>
        <span>{{busy?'刷新中…':'刷新'}}</span>
      </button>
    </header>
    <p v-if="busy" class="ui-skeleton">正在读取经营数据…</p>
    <p v-if="error" class="ui-error" role="alert">{{error}}</p>
    <p v-if="notice" class="ui-status" role="status">{{notice}}</p>
    <template v-if="board">
      <div class="ui-grid lc-cards">
        <article v-for="card in cards" :key="card.name" class="ui-panel lc-kpi" :data-tone="card.tone">
          <div class="lc-kpi-top">
            <h2>{{card.name}}</h2>
            <svg class="ui-icon lc-kpi-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path :d="card.icon"/>
            </svg>
          </div>
          <strong>{{card.amount}}</strong>
          <p>{{card.note}}</p>
        </article>
      </div>
      <section class="ui-panel">
        <div class="lc-sec-head">
          <h2>待办工单</h2>
          <span class="ui-badge" :class="todo!=='0'?'ui-badge--accent':''">待处理 {{todo}}</span>
        </div>
        <div class="lc-todo-grid">
          <button v-for="item in todos" :key="item.label" type="button" class="lc-todo-card" :disabled="!item.can" @click="navigate(item.route)">
            <span class="lc-todo-label">{{item.label}}</span>
            <span class="lc-todo-right">
              <strong class="lc-todo-num" :class="{'is-active':item.count!=='0'}">{{item.count}}</strong>
              <svg class="ui-icon lc-todo-arrow" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="m9 6 6 6-6 6"/>
              </svg>
            </span>
          </button>
        </div>
      </section>
      <section class="ui-panel">
        <div class="lc-sec-head">
          <h2>系统维护</h2>
          <span class="ui-badge" :class="board.current.enabled?'ui-badge--warn':'ui-badge--ok'">
            <i class="ui-dot" :class="board.current.enabled?'ui-dot--warn':''" aria-hidden="true"></i>
            {{board.current.enabled?'维护中':'正常服务'}}
          </span>
        </div>
        <form v-if="can('A1.write')" class="lc-form" @submit.prevent="confirm">
          <label class="lc-switch-row"><input type="checkbox" v-model="form.enabled" role="switch"/><span>开启维护模式</span></label>
          <label class="lc-field"><span>维护公告</span><textarea v-model="form.message" class="ui-input" maxlength="160" required /></label>
          <label v-if="form.enabled" class="lc-field"><span>预计恢复时间（可选，UTC）</span><input v-model="form.recoveryAt" class="ui-input" placeholder="留空则不显示预计恢复时间" /></label>
          <button class="ui-btn ui-btn--primary">发布维护设置</button>
        </form>
        <p v-else class="lc-readonly">{{board.current.message}} {{board.current.recoveryAt}}</p>
      </section>
      <div class="lc-telemetry">
        <span class="ui-badge"><i class="ui-dot ui-dot--muted" aria-hidden="true"></i>未关闭会话 {{board.chats}}</span>
        <span class="ui-badge" :class="board.push==='CONFIGURED'?'ui-badge--ok':''">
          <i class="ui-dot" :class="board.push==='CONFIGURED'?'':'ui-dot--muted'" aria-hidden="true"></i>
          推送通道{{board.push==='CONFIGURED'?'已配置':'未配置'}}
        </span>
      </div>
    </template>
    <ConfirmAction v-if="action" v-bind="action" @cancel="action=undefined" @saved="saved"/>
  </section>
</template>
<style scoped>
.lc-asof{display:inline-flex;align-items:center;gap:7px;font-variant-numeric:tabular-nums}
.lc-cards{grid-template-columns:repeat(auto-fit,minmax(min(17.5rem,100%),1fr))}
.lc-kpi{position:relative;overflow:hidden;display:grid;gap:8px;align-content:start;padding:20px 22px;border-top-width:3px}
.lc-kpi[data-tone='cobalt']{border-top-color:#2563eb}.lc-kpi[data-tone='cobalt'] .lc-kpi-icon{color:#2563eb}
.lc-kpi[data-tone='indigo']{border-top-color:#6366f1}.lc-kpi[data-tone='indigo'] .lc-kpi-icon{color:#6366f1}
.lc-kpi[data-tone='sky']{border-top-color:#0284c7}.lc-kpi[data-tone='sky'] .lc-kpi-icon{color:#0284c7}
.lc-kpi[data-tone='emerald']{border-top-color:#059669}.lc-kpi[data-tone='emerald'] .lc-kpi-icon{color:#059669}
.lc-kpi[data-tone='violet']{border-top-color:#7c3aed}.lc-kpi[data-tone='violet'] .lc-kpi-icon{color:#7c3aed}
.lc-kpi[data-tone='amber']{border-top-color:#d97706}.lc-kpi[data-tone='amber'] .lc-kpi-icon{color:#d97706}
.lc-kpi-top{display:flex;align-items:center;justify-content:space-between;gap:10px}
.lc-kpi-top h2{margin:0;font-size:13px;font-weight:600;color:var(--ui-muted)}
.lc-kpi-icon{width:19px;height:19px;background:transparent;opacity:.88}
.lc-kpi strong{font-size:28px;font-weight:750;line-height:1.18;letter-spacing:-.03em;color:var(--ui-text);overflow-wrap:anywhere;font-variant-numeric:tabular-nums}
.lc-kpi p{margin:0;font-size:12.5px;color:var(--ui-muted)}
.lc-sec-head{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:14px}
.lc-sec-head h2{margin:0}
.lc-todo-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(13rem,100%),1fr));gap:12px}
.lc-todo-card{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:14px 16px;border-radius:11px;border:1px solid var(--ui-line);background:var(--ui-surface-subtle);color:var(--ui-text);text-align:left;transition:background-color 170ms var(--ui-ease),border-color 170ms var(--ui-ease),box-shadow 190ms var(--ui-ease)}
.lc-todo-card:not(:disabled):hover{background:#ffffff;border-color:#b8c9e4;box-shadow:0 6px 16px rgba(37,99,235,.08)}
.lc-todo-label{font-size:14px;font-weight:600;color:var(--ui-text-secondary)}
.lc-todo-right{display:inline-flex;align-items:center;gap:8px}
.lc-todo-num{font-size:15px;font-weight:700;font-variant-numeric:tabular-nums;padding:2px 10px;border-radius:999px;background:#e8eef7;color:#475569}
.lc-todo-num.is-active{background:var(--ui-accent-soft);color:var(--ui-accent)}
.lc-todo-arrow{width:15px;height:15px;color:#94a3b8;background:transparent;transition:color 170ms var(--ui-ease),transform 170ms var(--ui-ease)}
.lc-todo-card:not(:disabled):hover .lc-todo-arrow{color:var(--ui-accent);transform:translateX(3px)}
.lc-form{display:grid;gap:14px;max-width:44rem}
.lc-switch-row{display:inline-flex;align-items:center;gap:4px;font-size:14px;font-weight:550;color:var(--ui-text);cursor:pointer;justify-self:start}
.lc-field{display:grid;gap:6px;font-size:13px;font-weight:550;color:var(--ui-text-secondary)}
.lc-field .ui-input{display:block;width:100%}
.lc-form button{justify-self:start}
.lc-readonly{color:var(--ui-text-secondary);font-size:13.5px}
.lc-telemetry{display:flex;flex-wrap:wrap;gap:10px;align-items:center}
</style>
