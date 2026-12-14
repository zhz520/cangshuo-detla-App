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
const possible=computed(()=>registry.filter(r=>allowed(r.access,session.value?.permissions??[])))
const nav=computed(()=>groups.map(group=>({...group,links:possible.value.filter(r=>group.pages.some(page=>r.id.startsWith(page+'.')))})).filter(g=>g.links.length))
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
  busy.value=true;error.value=''
  try{await state.login(username,password)}
  catch(e){error.value=readableError(e)}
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
      <h1 id="admin-login-title">平台管理</h1>
      <form class="auth-fields" @submit.prevent="enter">
        <label for="admin-name">平台账号</label>
        <input id="admin-name" name="username" class="ui-input" autocomplete="username" required maxlength="64">
        <label for="admin-password">密码</label>
        <input id="admin-password" name="password" type="password" class="ui-input" autocomplete="current-password" required maxlength="72">
        <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="busy">{{ busy?'验证中…':'登录' }}</button>
      </form>
    </section>
  </main>
  <div v-else class="admin-shell">
    <header class="admin-top">
      <strong>平台管理</strong>
      <button type="button" class="ui-btn ui-btn--quiet" @click="leave">退出</button>
    </header>
    <nav class="admin-nav" aria-label="平台模块">
      <section v-for="group in nav" :key="group.title" class="admin-group">
        <p><svg class="ui-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="strokes[group.icon-1]" /></svg>{{ group.title }}</p>
        <button v-for="link in group.links.filter(r=>!r.path.includes(':'))" :key="link.id" class="admin-link" type="button"
          :aria-current="route?.id===link.id?'page':undefined" @click="navigate(link.id)">{{ link.navLabel||link.title }}</button>
      </section>
    </nav>
    <main class="admin-main">
      <component :is="content" v-if="content" :key="session.epoch+'-'+route?.id" />
      <p v-else class="ui-empty">此账号暂无可访问的后台页面。</p>
    </main>
  </div>
</template>

<style scoped>
.admin-shell{min-height:100vh;display:grid;grid-template-columns:195px minmax(0,1fr);grid-template-rows:auto 1fr}
.admin-top{grid-column:1/-1;display:flex;justify-content:space-between;align-items:center;min-height:60px;padding:10px 24px;border-bottom:1px solid var(--ui-line)}
.admin-nav{display:grid;align-content:start;gap:18px;padding:16px;border-right:1px solid var(--ui-line)}
.admin-group>p{color:var(--ui-muted);display:flex;align-items:center;gap:8px;font-weight:600;margin-bottom:6px}
.admin-link{display:block;width:100%;min-height:36px;color:var(--ui-text);border:0;border-inline-start:2px solid transparent;background:transparent;text-align:left;padding:6px 8px 6px 24px}
.admin-link[aria-current]{border-inline-start-color:var(--ui-accent);color:var(--ui-accent);font-weight:600}
.admin-main{padding:clamp(14px,2.4vw,30px);min-width:0}
@media(max-width:780px){.admin-shell{display:flex;flex-direction:column}.admin-nav{display:flex;overflow:auto;border-inline-end:0;border-bottom:1px solid var(--ui-line)}.admin-group{min-width:120px}}
</style>
