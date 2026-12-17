<script setup lang="ts">
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, provide, shallowRef, watch } from 'vue'
import { ADMIN_CONTEXT } from '../core/context.ts'
import { createAdminSession } from '../core/session.ts'
import { readableError } from '../core/api.ts'
import { allowed,groups,locate,toHash,type AdminLocation,type AdminRouteId,type RouteOptions } from '../core/routes.ts'
import { registry } from './registry.ts'

const state=createAdminSession(),{session}=state
const route=shallowRef<AdminLocation|null>(null)
const error=shallowRef(''),busy=shallowRef(false)
const changing=shallowRef(false),enrolling=shallowRef(false),notice=shallowRef('')
watch(()=>session.value?.epoch,()=>{changing.value=false;enrolling.value=false;error.value=''})
const possible=computed(()=>registry.filter(r=>allowed(r.access,session.value?.permissions??[])))
const nav=computed(()=>groups.map(group=>({...group,links:possible.value.filter(r=>group.pages.some(page=>r.id.startsWith(page+'.')))})).filter(g=>g.links.length))
const activeGroup=computed(()=>nav.value.find(g=>g.links.some(l=>l.id===route.value?.id)))
const activeLink=computed(()=>possible.value.find(r=>r.id===route.value?.id))
const pages=new Map(registry.map(r=>[r.id,defineAsyncComponent(r.load)]))
const content=computed(()=>route.value?pages.get(route.value.id):undefined)
const strokes=[
  'M3 13h4v8H3zM10 8h4v13h-4zM17 3h4v18h-4z',
  'M3 9h18v12H3zM7 9V5h10v4M8 14h2m4 0h2',
  'M4 4h16v16H4zM8 9h8m-8 6h8',
  'M5 19l7-14 7 14M8 14h8',
  'M12 3l8 4v5c0 4-3 7-8 9-5-2-8-5-8-9V7l8-4zm-4 9 2 2 5-5',
  'M8 3h8v18H8zM11 17h2',
  'M4 6h16M4 12h16M4 18h16M8 4v4M15 10v4M9 16v4',
]
function sync(){
  if(!session.value){route.value=null;return}
  const incoming=locate(location.hash,possible.value)
  if(incoming){route.value=incoming;return}
  const first=possible.value.find(r=>!r.path.includes(':'))
  if(first){history.replaceState(null,'',toHash(first));route.value=locate(location.hash,possible.value)}
  else route.value=null
}
function navigate(id:AdminRouteId,options?:RouteOptions){
  const found=possible.value.find(r=>r.id===id)
  if(!found)return
  const hash=toHash(found,options)
  if(options?.replace)history.replaceState(null,'',hash)
  else if(location.hash!==hash)history.pushState(null,'',hash)
  sync()
}
provide(ADMIN_CONTEXT,{api:state.api,session,route,can:state.can,navigate,refreshIdentity:state.refreshIdentity})
watch(session,sync,{flush:'sync'})
let check:ReturnType<typeof setInterval>|undefined
function refresh(){if(session.value)void state.refreshIdentity().catch(e=>{error.value=readableError(e)})}
onMounted(()=>{
  addEventListener('hashchange',sync)
  addEventListener('popstate',sync)
  document.addEventListener('visibilitychange',refresh)
  check=setInterval(()=>{if(!document.hidden)refresh()},45000)
})
onBeforeUnmount(()=>{
  removeEventListener('hashchange',sync);removeEventListener('popstate',sync)
  document.removeEventListener('visibilitychange',refresh);clearInterval(check);state.clear()
})
async function enter(event:SubmitEvent){
  if(busy.value)return
  const form=event.currentTarget as HTMLFormElement,values=new FormData(form)
  const username=String(values.get('username')??'').trim(),password=String(values.get('password')??'')
  const secret=form.elements.namedItem('password')
  if(secret instanceof HTMLInputElement)secret.value=''
  values.delete('password')
  if(!/^[a-z][a-z0-9_.-]{2,63}$/.test(username)||password.length<12||
    new TextEncoder().encode(password).length>72){error.value='请核对平台登录凭据。';return}
  busy.value=true;error.value='';notice.value=''
  try{await state.login(username,password)}
  catch(e){error.value=readableError(e)}
  finally{busy.value=false}
}
async function change(event:SubmitEvent){
  if(busy.value||!session.value?.independent)return
  const epoch=session.value.epoch,form=event.currentTarget as HTMLFormElement,values=new FormData(form)
  const current=String(values.get('currentPassword')??''),next=String(values.get('newPassword')??'')
  const code=enrolling.value?String(values.get('enrollmentCode')??''):undefined
  const equal=values.get('repeat')===next
  form.reset()
  for(const key of ['currentPassword','newPassword','repeat','enrollmentCode'])values.delete(key)
  if(!equal){error.value='两次输入的新密码不一致。';return}
  if(new Set(next).size<8||next===current||new TextEncoder().encode(next).length>72){
    error.value='请设置不同于原密码、包含至少 8 种字符且不超过 72 字节的新密码。';return
  }
  error.value='';busy.value=true
  try{
    const action=state.api.prepareWrite('POST',enrolling.value?'/auth/finance-enrollment':'/auth/change-password',{body:{},decode:value=>{
      if((value as {revoked?:unknown})?.revoked!==true)throw new Error()
      return true
    }})
    await action.run(undefined,current,next,code)
    if(session.value?.epoch!==epoch)return
    history.replaceState(null,'',location.pathname)
    state.clear()
    notice.value=code?'资金资格已绑定，请用新密码重新登录。':'密码已更新，所有旧会话均已退出。请用新密码登录。'
  }catch(e){if(session.value?.epoch===epoch)error.value=readableError(e)}
  finally{busy.value=false}
}
async function leave(){
  history.replaceState(null,'',location.pathname)
  error.value=''
  try{await state.logout()}
  catch{error.value='已关闭本地会话；如服务器未收到注销请求，原会话将在到期后失效。'}
}
</script>

<template>
  <main v-if="!session" class="auth-wrap">
    <section class="ui-panel auth-panel" aria-labelledby="admin-login-title">
      <div class="auth-head">
        <div>
          <h1 id="admin-login-title">欢迎回来</h1>
          <p class="auth-sub">平台总控管理后台</p>
        </div>
        <svg class="auth-hero-icon" viewBox="0 0 48 48" fill="none" aria-hidden="true">
          <defs>
            <linearGradient id="adminPadGrad" x1="6" y1="8" x2="42" y2="40" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stop-color="#818cf8" />
              <stop offset="100%" stop-color="#2563eb" />
            </linearGradient>
          </defs>
          <path d="M12.5 16h23c3.9 0 6.8 3.2 7.3 7.1l1.1 8.4c.4 3.2-2.1 5.9-5.2 5.9-1.8 0-3.5-.9-4.5-2.4l-2.4-3.5H16.2l-2.4 3.5c-1 1.5-2.7 2.4-4.5 2.4-3.1 0-5.6-2.7-5.2-5.9l1.1-8.4C5.7 19.2 8.6 16 12.5 16Z" fill="url(#adminPadGrad)" fill-opacity=".14" stroke="url(#adminPadGrad)" stroke-width="2.2" stroke-linejoin="round" />
          <path d="M15 21v6M12 24h6" stroke="#2563eb" stroke-width="2.2" stroke-linecap="round" />
          <circle cx="32.5" cy="22.5" r="1.5" fill="#2563eb" />
          <circle cx="35.5" cy="25.5" r="1.5" fill="#6366f1" />
        </svg>
      </div>
      <form class="auth-fields" @submit.prevent="enter">
        <label for="admin-name">平台账号</label>
        <input id="admin-name" name="username" class="ui-input" placeholder="请输入平台管理员账号" autocomplete="username" required maxlength="64">
        <label for="admin-password">密码</label>
        <input id="admin-password" name="password" type="password" class="ui-input" placeholder="请输入登录密码" autocomplete="current-password" required maxlength="72">
        <p v-if="notice" role="status">{{notice}}</p>
        <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="busy">{{ busy?'验证中…':'登录' }}</button>
      </form>
    </section>
  </main>
  <main v-else-if="session.passwordChangeRequired||changing||enrolling" :key="session.epoch" class="auth-wrap">
    <section class="ui-panel auth-panel">
      <h1>{{session.passwordChangeRequired?'设置正式密码':enrolling?'资金资格验证':'修改我的密码'}}</h1>
      <p class="auth-sub">{{session.passwordChangeRequired?'临时密码仅用于本次换密。':'提交后所有设备都需要重新登录。'}}</p>
      <p v-if="enrolling" class="auth-sub">请使用独立保管人单独交给本人的接收码，15 分钟内完成验证并设置新密码。未收到时无法办理资金双审，不影响普通操作。</p>
      <p v-else-if="session.financiallyAccredited" class="ui-error">修改密码会撤销当前资金资格，需要重新验证。</p>
      <form class="auth-fields" @submit.prevent="change" autocomplete="off">
        <template v-if="enrolling">
          <label for="code">本人接收码</label>
          <input id="code" name="enrollmentCode" type="password" class="ui-input" required minlength="43" maxlength="43" autocomplete="off">
        </template>
        <label for="current">{{session.passwordChangeRequired?'临时密码':'当前密码'}}</label>
        <input id="current" name="currentPassword" type="password" class="ui-input" autocomplete="current-password" required maxlength="72">
        <label for="next">新密码 · 至少 16 位，包含 8 种不同字符</label>
        <input id="next" name="newPassword" type="password" class="ui-input" autocomplete="new-password" required minlength="16" maxlength="72">
        <label for="repeat">确认新密码</label>
        <input id="repeat" name="repeat" type="password" class="ui-input" autocomplete="new-password" required minlength="16" maxlength="72">
        <p v-if="error" class="ui-error" role="alert">{{error}}</p>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="busy">{{busy?'保存中…':'保存并退出登录'}}</button>
        <button v-if="session.passwordChangeRequired" class="ui-btn" type="button" :disabled="busy" @click="leave">退出登录</button>
        <button v-else class="ui-btn" type="button" :disabled="busy" @click="changing=false;enrolling=false;error=''">取消</button>
      </form>
    </section>
  </main>
  <div v-else class="admin-shell">
    <nav class="admin-nav" aria-label="平台模块">
      <div class="admin-nav-head">
        <div class="admin-brand">
          <svg class="ui-icon admin-brand-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M12 3l8 4v5c0 4.5-3.2 7.8-8 9-4.8-1.2-8-4.5-8-9V7l8-4z" />
            <path d="M9.5 12l1.8 1.8 3.6-3.8" />
          </svg>
          <strong>平台总控后台</strong>
        </div>
      </div>
      <div class="admin-nav-scroll">
        <section v-for="group in nav" :key="group.title" class="admin-group">
          <p>
            <svg class="ui-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="strokes[group.icon-1]" /></svg>
            <span>{{ group.title }}</span>
          </p>
          <button v-for="link in group.links.filter(r=>!r.path.includes(':'))" :key="link.id" class="admin-link" type="button"
            :aria-current="route?.id===link.id?'page':undefined" @click="navigate(link.id)">{{ link.navLabel||link.title }}</button>
        </section>
      </div>
    </nav>
    <header class="admin-top">
      <div class="admin-crumb">
        <span v-if="activeGroup">{{ activeGroup.title }}</span>
        <span v-if="activeGroup && activeLink" class="admin-crumb-sep" aria-hidden="true">/</span>
        <strong v-if="activeLink">{{ activeLink.navLabel || activeLink.title }}</strong>
      </div>
      <div class="admin-top-right">
        <span class="admin-actor"><i class="ui-dot" aria-hidden="true"></i>ID {{ session.actorId }}</span>
        <span v-if="session.financiallyAccredited" class="ui-badge ui-badge--ok">资金资格已验证</span>
        <button v-else-if="session.financeEnrollmentAllowed" type="button" class="ui-btn ui-btn--quiet" @click="enrolling=true;error=''">资金资格</button>
        <button v-if="session.independent" type="button" class="ui-btn ui-btn--quiet" @click="changing=true;error=''">修改密码</button>
        <button type="button" class="ui-btn ui-btn--quiet admin-logout" @click="leave">退出登录</button>
      </div>
    </header>
    <main class="admin-main">
      <Transition v-if="content" name="ui-view" mode="out-in">
        <component :is="content" :key="session.epoch+'-'+route?.id" />
      </Transition>
      <p v-else class="ui-empty">此账号暂无可访问的后台页面。</p>
    </main>
  </div>
</template>

<style scoped>
.admin-shell{min-height:100vh;display:grid;grid-template-columns:244px minmax(0,1fr);grid-template-rows:60px 1fr;background:transparent}
.admin-nav{grid-column:1;grid-row:1/-1;position:sticky;top:0;height:100vh;display:flex;flex-direction:column;background:linear-gradient(180deg,var(--ui-nav-bg) 0%,var(--ui-nav-bg-deep) 100%);border-right:1px solid rgba(15,23,42,.9);overflow:hidden}
.admin-nav-head{min-height:60px;flex:0 0 auto;display:flex;align-items:center;padding:0 18px;border-bottom:1px solid var(--ui-nav-line)}
.admin-brand{display:flex;align-items:center;gap:10px;font-size:15.5px;font-weight:700;color:#f8fafc;letter-spacing:-.015em;white-space:nowrap}
.admin-brand-icon{width:21px;height:21px;color:#60a5fa;background:transparent}
.admin-nav-scroll{flex:1 1 auto;overflow-y:auto;display:grid;align-content:start;gap:14px;padding:16px 12px 24px}
.admin-group{display:grid;gap:3px;padding-bottom:10px;border-bottom:1px solid rgba(148,163,184,.08)}
.admin-group:last-child{border-bottom:0;padding-bottom:0}
.admin-group>p{color:var(--ui-nav-muted);display:flex;align-items:center;gap:8px;font-size:11.5px;font-weight:600;padding:4px 10px 5px;letter-spacing:.04em}
.admin-group>p .ui-icon{width:15px;height:15px;color:#6d83a8;background:transparent}
.admin-link{position:relative;display:block;width:100%;min-height:36px;color:var(--ui-nav-text);border:0;border-radius:9px;background:transparent;text-align:left;padding:7px 12px 7px 33px;font-size:13.5px;font-weight:500;transition:background-color 170ms var(--ui-ease),color 170ms var(--ui-ease),padding-left 170ms var(--ui-ease)}
.admin-link:hover{background:var(--ui-nav-hover);color:#ffffff;padding-left:36px}
.admin-link[aria-current]{background:linear-gradient(90deg,rgba(59,130,246,.24) 0%,rgba(99,102,241,.09) 100%);color:#ffffff;font-weight:600}
.admin-link[aria-current]::before{content:'';position:absolute;left:0;top:7px;bottom:7px;width:3px;border-radius:0 4px 4px 0;background:linear-gradient(180deg,#60a5fa 0%,#818cf8 100%);box-shadow:0 0 10px rgba(96,165,250,.65)}
.admin-top{grid-column:2/-1;grid-row:1;position:sticky;top:0;z-index:20;display:flex;justify-content:space-between;align-items:center;gap:12px;min-height:60px;padding:0 26px;background:rgba(255,255,255,.86);backdrop-filter:blur(14px);border-bottom:1px solid var(--ui-line)}
.admin-crumb{display:flex;align-items:center;gap:8px;font-size:13.5px;color:var(--ui-muted);min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.admin-crumb strong{color:var(--ui-text);font-weight:650}
.admin-crumb-sep{color:#cbd5e1}
.admin-top-right{display:flex;align-items:center;gap:8px;flex-shrink:0}
.admin-actor{display:inline-flex;align-items:center;gap:7px;font-size:12.5px;color:var(--ui-text-secondary);font-variant-numeric:tabular-nums;padding:5px 12px;border-radius:999px;background:var(--ui-surface-subtle);border:1px solid var(--ui-line)}
.admin-logout:not(:disabled):hover{color:var(--ui-danger);background:var(--ui-danger-soft)}
.admin-main{grid-column:2;grid-row:2;padding:clamp(20px,2.5vw,32px);min-width:0}
@media(max-width:780px){
  .admin-shell{display:flex;flex-direction:column}
  .admin-nav{position:static;height:auto;border-right:0;border-bottom:1px solid rgba(15,23,42,.8)}
  .admin-nav-head{min-height:52px;padding:0 14px}
  .admin-nav-scroll{display:flex;overflow-x:auto;padding:10px;gap:10px}
  .admin-group{min-width:142px;border-bottom:0;padding-bottom:0}
  .admin-link{padding-left:12px}
  .admin-link:hover{padding-left:14px}
  .admin-top{padding:0 14px}
}
@media(max-width:650px){.admin-actor,.admin-crumb{display:none}.admin-top-right{gap:4px}}
</style>
