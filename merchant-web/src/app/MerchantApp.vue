
<script setup lang="ts">
import ArtButton from '../ui/art/ArtButton.vue'
import {computed,defineAsyncComponent,markRaw,onMounted,onUnmounted,provide,ref,shallowRef,watch} from 'vue'
import {ApiError,readableError} from '../core/api.ts'
import {MERCHANT_CONTEXT} from '../core/context.ts'
import {merchantId} from '../core/decimal.ts'
import {allowed,matchRoute,routeHash,type MerchantRouteId,type RouteOptions} from '../core/routes.ts'
import {createSession} from '../core/session.ts'
import ArtPageContent from '../ui/art/ArtPageContent.vue'
import ArtLoading from '../ui/art/ArtLoading.vue'
import LoginLeftView from '../ui/art/LoginLeftView.vue'
import { ElForm, ElFormItem } from 'element-plus/es/components/form/index'
import { ElInput } from 'element-plus/es/components/input/index'
import { ElSelect, ElOption } from 'element-plus/es/components/select/index'
import ArtIconButton from '../ui/art/ArtIconButton.vue'
import ArtEmpty from '../ui/art/ArtEmpty.vue'
import BrandMark from '../ui/BrandMark.vue'
import WorkspaceFrame from './WorkspaceFrame.vue'
import {routes} from './registry.ts'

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
const restoring=ref(true)
const reveal=ref(false)
const routeAuthorized=computed(()=>!!record.value&&allowed(record.value.access,session.value))
const route=computed(()=>routeAuthorized.value?routeTarget.value:null)
const renderError=shallowRef('')
const pageReloadSeq=ref(0)
let interaction=0
const asyncViews = new Map<MerchantRouteId,ReturnType<typeof defineAsyncComponent>>()
const pageView=computed(()=>{
  if(!routeAuthorized.value||!record.value) return null
  const r=record.value
  let component=asyncViews.get(r.id)
  if(!component) {
    component=markRaw(defineAsyncComponent({loader:r.load,loadingComponent:ArtLoading,delay:120,onError:(_err,_retry,fail)=>{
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
  reveal.value=false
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
  void store.restore().finally(()=>{ restoring.value=false })
})
onUnmounted(()=>{
  window.removeEventListener('hashchange',readHash)
  document.removeEventListener('visibilitychange',checkIdentity)
  if(timer)clearInterval(timer)
})
</script>

<!-- Art Design Pro · src/views/auth/login/index.vue · MIT · same-origin staff login only -->
<template>
  <ArtLoading v-if="restoring" full/>
  <div v-else-if="!loggedIn || !session" class="art-auth">
    <LoginLeftView/>
    <div class="auth-right-wrap">
      <div class="form">
        <div class="auth-brand"><BrandMark/>商家工作台</div>
        <h1 class="title">{{ loggedIn ? '选择门店' : '登录' }}</h1>
        <ElForm v-if="!loggedIn" class="auth-fields" size="large" @submit.prevent="signIn">
          <ElFormItem>
            <ElInput id="staff-id" class="custom-height" v-model.trim="inputId" aria-label="手机号或员工短 ID"
              placeholder="手机号 / 员工短 ID" inputmode="numeric" autocomplete="username"
              pattern="(1[3-9][0-9]{9}|[0-9]{7,8})" maxlength="11" required/>
          </ElFormItem>
          <ElFormItem>
            <ElInput id="staff-password" class="custom-height" v-model="password" placeholder="密码" aria-label="密码"
              :type="reveal?'text':'password'" autocomplete="current-password" required maxlength="256">
              <template #suffix>
                <ArtIconButton :icon="reveal?'hidden':'eye'" :aria-label="reveal?'隐藏密码':'显示密码'"
                  :aria-pressed="reveal" @click="reveal=!reveal"/>
              </template>
            </ElInput>
          </ElFormItem>
          <p v-if="error || message" class="ui-error" role="alert">{{ error || message }}</p>
          <ArtButton type="primary" native-type="submit" :disabled="busy" :loading="busy">登录
          </ArtButton>
        </ElForm>
        <ElForm v-else class="auth-fields" size="large" @submit.prevent="chooseClub(selectedClub)">
          <ElFormItem>
            <ElSelect id="choose-club" v-model="selectedClub" aria-label="授权门店" placeholder="请选择门店">
              <ElOption v-for="club in clubs" :key="club.clubId" :value="club.clubId" :label="club.clubName"/>
            </ElSelect>
          </ElFormItem>
          <p v-if="error || message" class="ui-error" role="alert">{{ error || message }}</p>
          <ArtButton type="primary" native-type="submit" :disabled="!selectedClub || busy || changing" :loading="busy || changing">进入门店
          </ArtButton>
          <ArtButton text @click="signOut">退出</ArtButton>
        </ElForm>
      </div>
    </div>
  </div>
  <WorkspaceFrame v-else :key="session.epoch" :current="route?.id" :actor="session" @navigate="navigate" @refresh="pageReloadSeq++">
    <template #account>
      <ElSelect v-if="clubs.length > 1" class="club-select" aria-label="切换门店" :model-value="session.clubId" :disabled="changing" @change="chooseClub">
        <ElOption v-for="club in clubs" :key="club.clubId" :value="club.clubId" :label="club.clubName"/>
      </ElSelect>
      <span v-else class="merchant-club" :title="session.clubName">{{ session.clubName }}</span>
      <span class="merchant-user" :title="session.name">{{ session.name }}</span>
      <ArtButton link class="logout" @click="signOut">退出</ArtButton>
    </template>
    <template #default="{ transition }">
      <div v-if="error" class="ui-error" role="alert">{{ error }}</div>
      <div v-if="renderError" class="ui-error" role="alert">{{ renderError }}</div>
      <ArtPageContent v-else-if="pageView && route" :view="pageView" :transition="transition" :page-key="session.epoch + ':' + route.id + ':' + pageReloadSeq + ':' + hash"/>
      <ArtEmpty v-else>{{ hash && hash !== '#/' ? (record ? '无权打开此页面' : '页面不存在') : '当前没有可访问的页面' }}</ArtEmpty>
    </template>
  </WorkspaceFrame>
</template>
