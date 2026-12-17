
<script setup lang="ts">
import {computed,defineAsyncComponent,markRaw,onMounted,onUnmounted,provide,ref,shallowRef,watch} from 'vue'
import {ApiError,readableError} from '../core/api.ts'
import {MERCHANT_CONTEXT} from '../core/context.ts'
import {merchantId} from '../core/decimal.ts'
import {allowed,matchRoute,routeHash,type MerchantRouteId,type RouteOptions} from '../core/routes.ts'
import {createSession} from '../core/session.ts'
import UiIcon from '../ui/UiIcon.vue'
import {modules,routes} from './registry.ts'

const store=createSession()
const {session,clubs,loggedIn,busy,message}=store
const inputId=ref('')
const password=ref('')
const selectedClub=ref('')
const changing=ref(false)
const error=ref('')
const hash=ref(location.hash)
const routeTarget=computed(()=>matchRoute(hash.value,routes))
const record=computed(()=>routes.find(r=>r.id===routeTarget.value?.id))
const accessible=computed(()=>routes.filter(r=>allowed(r.access,session.value)))
const nav=computed(()=>modules.flatMap(group=>{
  const links=accessible.value.filter(r=>r.id.startsWith(group.key+'.')&&r.navLabel)
  return links.length?[{...group,links}]:[]
}))
const routeAuthorized=computed(()=>!!record.value&&allowed(record.value.access,session.value))
const route=computed(()=>routeAuthorized.value?routeTarget.value:null)
const activeGroup=computed(()=>nav.value.find(x=>x.key===route.value?.id.split('.')[0]))
const renderError=shallowRef('')
let interaction=0
const asyncViews = new Map<MerchantRouteId,ReturnType<typeof defineAsyncComponent>>()
const pageView=computed(()=>{
  if(!routeAuthorized.value||!record.value) return null
  const r=record.value
  let component=asyncViews.get(r.id)
  if(!component) {
    component=markRaw(defineAsyncComponent({loader:r.load,onError:(_err,_retry,fail)=>{
      if(route.value?.id===r.id) renderError.value='页面加载失败，请刷新后重试'
      fail()
    }}))
    asyncViews.set(r.id,component)
  }
  return component
})
function navigate(id:MerchantRouteId,o:RouteOptions={}):void {
  const target=routes.find(r=>r.id===id)
  if(!target||!allowed(target.access,session.value)) return
  const next=routeHash(target,o)
  if(o.replace){history.replaceState(null,'',next);hash.value=next}
  else if(hash.value!==next) location.hash=next
}
provide(MERCHANT_CONTEXT,{api:store.api,session,route,can:store.can,navigate,
  refreshIdentity:store.refreshIdentity,openChat:store.openChat,leaseBlob:store.leaseBlob,releaseBlob:store.releaseBlob
})
function readHash():void { hash.value=location.hash }
function resetRoute():void {history.replaceState(null,'',location.pathname);hash.value=''}
watch(()=>session.value?.epoch,(next,prev)=>{
  // First page may honor a direct link; later scope switches must not carry prior tenant IDs.
  if(prev!==undefined&&prev!==next) resetRoute()
  if(next!==undefined && (!hash.value||hash.value==='#/')) {
    const first=accessible.value.find(r=>r.navLabel)
    if(first) navigate(first.id,{replace:true})
  }
},{flush:'sync',immediate:true})
watch(route,()=>{renderError.value=''})
async function signIn():Promise<void> {
  if(busy.value||changing.value) return
  error.value=''
  const secret=password.value
  password.value=''
  const id=inputId.value
  const turn=++interaction
  try {await store.login(id,secret);if(turn===interaction)inputId.value=''}
  catch(e){if(turn===interaction&&!(e instanceof ApiError&&e.kind==='scope')) error.value=readableError(e)}
}
async function chooseClub(raw:string):Promise<void> {
  if(!raw||changing.value) return
  const turn=++interaction
  error.value=''
  if(session.value&&session.value.clubId!==raw) resetRoute()
  changing.value=true
  try{ await store.switchClub(merchantId(raw)) }
  catch(e){if(turn===interaction&&!(e instanceof ApiError&&e.kind==='scope')) error.value=readableError(e)}
  finally {if(turn===interaction) changing.value=false}
}
function onClubChange(e:Event):void {
  if(e.target instanceof HTMLSelectElement) void chooseClub(e.target.value)
}
async function signOut():Promise<void> {
  interaction++
  changing.value=false;error.value='';selectedClub.value='';password.value='';inputId.value=''
  resetRoute()
  await store.logout()
}
let timer:ReturnType<typeof setInterval>|undefined
function checkIdentity():void {
  if(session.value&&document.visibilityState==='visible') void store.refreshIdentity().catch(()=>{})
}
onMounted(()=>{
  window.addEventListener('hashchange',readHash)
  document.addEventListener('visibilitychange',checkIdentity)
  timer=setInterval(checkIdentity,60_000)
})
onUnmounted(()=>{
  window.removeEventListener('hashchange',readHash)
  document.removeEventListener('visibilitychange',checkIdentity)
  if(timer)clearInterval(timer)
})
</script>
<template>
  <div v-if="!loggedIn" class="auth-wrap">
    <section class="auth-panel ui-panel">
      <div class="auth-head">
        <div>
          <h1>欢迎回来</h1>
          <p class="auth-sub">俱乐部商家工作台</p>
        </div>
        <svg class="auth-hero-icon" viewBox="0 0 48 48" fill="none" aria-hidden="true">
          <defs>
            <linearGradient id="merchantPadGrad" x1="6" y1="8" x2="42" y2="40" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stop-color="#818cf8" />
              <stop offset="100%" stop-color="#2563eb" />
            </linearGradient>
          </defs>
          <path d="M12.5 16h23c3.9 0 6.8 3.2 7.3 7.1l1.1 8.4c.4 3.2-2.1 5.9-5.2 5.9-1.8 0-3.5-.9-4.5-2.4l-2.4-3.5H16.2l-2.4 3.5c-1 1.5-2.7 2.4-4.5 2.4-3.1 0-5.6-2.7-5.2-5.9l1.1-8.4C5.7 19.2 8.6 16 12.5 16Z" fill="url(#merchantPadGrad)" fill-opacity=".14" stroke="url(#merchantPadGrad)" stroke-width="2.2" stroke-linejoin="round" />
          <path d="M15 21v6M12 24h6" stroke="#2563eb" stroke-width="2.2" stroke-linecap="round" />
          <circle cx="32.5" cy="22.5" r="1.5" fill="#2563eb" />
          <circle cx="35.5" cy="25.5" r="1.5" fill="#6366f1" />
        </svg>
      </div>
      <form class="auth-fields" @submit.prevent="signIn">
        <label for="staff-id">员工短 ID</label>
        <input id="staff-id" v-model.trim="inputId" class="ui-input" placeholder="请输入 7~8 位员工短 ID" inputmode="numeric" autocomplete="username"
          pattern="[0-9]{7,8}" maxlength="8" required>
        <label for="staff-password">密码</label>
        <input id="staff-password" v-model="password" class="ui-input" placeholder="请输入登录密码" type="password" autocomplete="current-password" required maxlength="256">
        <p v-if="error || message" class="ui-error" role="alert">{{ error || message }}</p>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="busy">{{ busy ? '正在登录…' : '登录' }}</button>
      </form>
    </section>
  </div>
  <div v-else-if="!session" class="auth-wrap">
    <section class="auth-panel ui-panel">
      <h1>选择门店</h1>
      <form class="auth-fields" @submit.prevent="chooseClub(selectedClub)">
        <label for="choose-club">授权门店</label>
        <select id="choose-club" v-model="selectedClub" class="ui-input" required>
          <option value="" disabled>请选择</option>
          <option v-for="club in clubs" :key="club.clubId" :value="club.clubId">{{ club.clubName }}</option>
        </select>
        <p v-if="error || message" class="ui-error" role="alert">{{ error || message }}</p>
        <button type="submit" class="ui-btn ui-btn--primary" :disabled="!selectedClub || busy || changing">{{ changing ? '正在核验…' : '进入门店' }}</button>
        <button type="button" class="ui-btn" @click="signOut">退出</button>
      </form>
    </section>
  </div>
  <div v-else class="merchant-shell">
    <nav class="merchant-nav" aria-label="模块">
      <div class="merchant-nav-head">
        <span class="merchant-brand">
          <UiIcon name="building"/>
          <span>商家工作台</span>
        </span>
      </div>
      <button v-for="group in nav" :key="group.key" type="button" class="merchant-nav-item"
        :aria-current="activeGroup?.key === group.key ? 'page' : undefined"
        @click="group.links[0] && navigate(group.links[0].id)">
        <UiIcon :name="group.icon"/><span>{{ group.name }}</span>
      </button>
    </nav>
    <header class="merchant-top">
      <div class="merchant-top-crumb">
        <span v-if="activeGroup">{{ activeGroup.name }}</span>
        <span v-if="activeGroup && record?.navLabel" aria-hidden="true">/</span>
        <strong v-if="record?.navLabel">{{ record.navLabel }}</strong>
      </div>
      <div class="merchant-top-actions">
        <label v-if="clubs.length > 1" class="club-label">
          门店
          <select class="ui-input" aria-label="切换门店" :value="session.clubId" :disabled="changing" @change="onClubChange">
            <option v-for="club in clubs" :key="club.clubId" :value="club.clubId">{{ club.clubName }}</option>
          </select>
        </label>
        <span v-else class="merchant-club">{{ session.clubName }}</span>
        <span class="merchant-user">{{ session.name }}</span>
        <button class="ui-btn ui-btn--quiet" type="button" @click="signOut">退出</button>
      </div>
    </header>
    <main class="merchant-main">
      <nav v-if="activeGroup && activeGroup.links.length > 1" class="merchant-tabs" aria-label="模块页面">
        <button v-for="link in activeGroup.links" :key="link.id" type="button" class="merchant-tab"
          :aria-current="route?.id === link.id ? 'page' : undefined" @click="navigate(link.id)">{{ link.navLabel }}</button>
      </nav>
      <div v-if="error" class="ui-error" role="alert">{{ error }}</div>
      <div v-if="renderError" class="ui-error" role="alert">{{ renderError }}</div>
      <Transition v-else-if="pageView && route" name="ui-view" mode="out-in">
        <component :is="pageView" :key="session.epoch + ':' + route.id + ':' + hash"/>
      </Transition>
      <div v-else class="ui-empty">
        {{ hash && hash !== '#/' ? (record ? '无权打开此页面' : '页面不存在') : '当前没有可访问的页面' }}
      </div>
    </main>
  </div>
</template>
