<script setup lang="ts">
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, provide, ref, shallowRef, watch } from 'vue'
import { ADMIN_CONTEXT } from '../core/context.ts'
import { createAdminSession } from '../core/session.ts'
import { readableError } from '../core/api.ts'
import { allowed, groups, locate, toHash, type AdminLocation, type AdminRouteId, type RouteOptions } from '../core/routes.ts'
import UiToast from '../ui/UiToast.vue'
import { registry } from './registry.ts'

const state = createAdminSession(), { session } = state
const route = shallowRef<AdminLocation | null>(null)
const error = shallowRef(''), busy = shallowRef(false)
const changing = shallowRef(false), enrolling = shallowRef(false), notice = shallowRef('')
const collapsed = ref(false)
watch(() => session.value?.epoch, () => { changing.value = false; enrolling.value = false; error.value = '' })
const possible = computed(() => registry.filter(r => allowed(r.access, session.value?.permissions ?? [])))
const nav = computed(() => groups.map(group => ({ ...group, links: possible.value.filter(r => group.pages.some(page => r.id.startsWith(page + '.'))) })).filter(g => g.links.length))
const activeGroup = computed(() => nav.value.find(g => g.links.some(l => l.id === route.value?.id)))
const activeLink = computed(() => possible.value.find(r => r.id === route.value?.id))
const roleTag = computed(() => session.value?.roles.includes('SUPER_ADMIN') ? '超级管理员' : '平台管理员')
const pages = new Map(registry.map(r => [r.id, defineAsyncComponent(r.load)]))
const content = computed(() => route.value ? pages.get(route.value.id) : undefined)
const strokes = [
  'M3 13h4v8H3zM10 8h4v13h-4zM17 3h4v18h-4z',
  'M3 9h18v12H3zM7 9V5h10v4M8 14h2m4 0h2',
  'M4 4h16v16H4zM8 9h8m-8 6h8',
  'M5 19l7-14 7 14M8 14h8',
  'M12 3l8 4v5c0 4-3 7-8 9-5-2-8-5-8-9V7l8-4zm-4 9 2 2 5-5',
  'M8 3h8v18H8zM11 17h2',
  'M4 6h16M4 12h16M4 18h16M8 4v4M15 10v4M9 16v4',
]
function sync() {
  if (!session.value) { route.value = null; return }
  const incoming = locate(location.hash, possible.value)
  if (incoming) { route.value = incoming; return }
  const first = possible.value.find(r => !r.path.includes(':'))
  if (first) { history.replaceState(null, '', toHash(first)); route.value = locate(location.hash, possible.value) }
  else route.value = null
}
function navigate(id: AdminRouteId, options?: RouteOptions) {
  const found = possible.value.find(r => r.id === id)
  if (!found) return
  const hash = toHash(found, options)
  if (options?.replace) history.replaceState(null, '', hash)
  else if (location.hash !== hash) history.pushState(null, '', hash)
  sync()
}
provide(ADMIN_CONTEXT, { api: state.api, session, route, can: state.can, navigate, refreshIdentity: state.refreshIdentity })
watch(session, sync, { flush: 'sync' })
let check: ReturnType<typeof setInterval> | undefined
function refresh() { if (session.value) void state.refreshIdentity().catch(e => { error.value = readableError(e) }) }
onMounted(() => {
  addEventListener('hashchange', sync)
  addEventListener('popstate', sync)
  document.addEventListener('visibilitychange', refresh)
  check = setInterval(() => { if (!document.hidden) refresh() }, 45000)
})
onBeforeUnmount(() => {
  removeEventListener('hashchange', sync); removeEventListener('popstate', sync)
  document.removeEventListener('visibilitychange', refresh); clearInterval(check); state.clear()
})
async function enter(event: SubmitEvent) {
  if (busy.value) return
  const form = event.currentTarget as HTMLFormElement, values = new FormData(form)
  const username = String(values.get('username') ?? '').trim(), password = String(values.get('password') ?? '')
  const secret = form.elements.namedItem('password')
  if (secret instanceof HTMLInputElement) secret.value = ''
  values.delete('password')
  if (!/^[a-z][a-z0-9_.-]{2,63}$/.test(username) || password.length < 12 ||
    new TextEncoder().encode(password).length > 72) { error.value = '请核对平台登录凭据。'; return }
  busy.value = true; error.value = ''; notice.value = ''
  try { await state.login(username, password) }
  catch (e) { error.value = readableError(e) }
  finally { busy.value = false }
}
async function change(event: SubmitEvent) {
  if (busy.value || !session.value?.independent) return
  const epoch = session.value.epoch, form = event.currentTarget as HTMLFormElement, values = new FormData(form)
  const current = String(values.get('currentPassword') ?? ''), next = String(values.get('newPassword') ?? '')
  const code = enrolling.value ? String(values.get('enrollmentCode') ?? '') : undefined
  const equal = values.get('repeat') === next
  form.reset()
  for (const key of ['currentPassword', 'newPassword', 'repeat', 'enrollmentCode']) values.delete(key)
  if (!equal) { error.value = '两次输入的新密码不一致。'; return }
  if (new Set(next).size < 8 || next === current || new TextEncoder().encode(next).length > 72) {
    error.value = '请设置不同于原密码、包含至少 8 种字符且不超过 72 字节的新密码。'; return
  }
  error.value = ''; busy.value = true
  try {
    const action = state.api.prepareWrite('POST', enrolling.value ? '/auth/finance-enrollment' : '/auth/change-password', {
      body: {}, decode: value => {
        if ((value as { revoked?: unknown })?.revoked !== true) throw new Error()
        return true
      }
    })
    await action.run(undefined, current, next, code)
    if (session.value?.epoch !== epoch) return
    history.replaceState(null, '', location.pathname)
    state.clear()
    notice.value = code ? '资金资格已绑定，请用新密码重新登录。' : '密码已更新，请用新密码重新登录。'
  } catch (e) { if (session.value?.epoch === epoch) error.value = readableError(e) }
  finally { busy.value = false }
}
async function leave() {
  history.replaceState(null, '', location.pathname)
  error.value = ''
  try { await state.logout() }
  catch { error.value = '已关闭本地会话。' }
}
</script>

<template>
  <main v-if="!session" class="auth-wrap">
    <section class="auth-panel" aria-labelledby="admin-login-title">
      <div>
        <h1 id="admin-login-title">平台管理后台</h1>
        <p class="auth-sub">请输入管理员账号与密码</p>
      </div>
      <form class="auth-fields" @submit.prevent="enter">
        <label for="admin-name">账号</label>
        <input id="admin-name" name="username" class="ui-input" placeholder="请输入平台管理员账号" autocomplete="username" required maxlength="64">
        <label for="admin-password">密码</label>
        <input id="admin-password" name="password" type="password" class="ui-input" placeholder="请输入登录密码" autocomplete="current-password" required maxlength="72">
        <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>
        <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="busy">{{ busy ? '验证中…' : '登录' }}</button>
      </form>
    </section>
  </main>

  <main v-else-if="session.passwordChangeRequired || changing || enrolling" :key="session.epoch" class="auth-wrap">
    <section class="auth-panel">
      <div>
        <h1>{{ session.passwordChangeRequired ? '设置正式密码' : enrolling ? '资金资格验证' : '修改密码' }}</h1>
        <p class="auth-sub">{{ session.passwordChangeRequired ? '临时密码仅用于本次换密。' : '提交后需重新登录。' }}</p>
      </div>
      <p v-if="enrolling" class="ui-status">请使用独立保管人交付的接收码在 15 分钟内完成验证。</p>
      <p v-else-if="session.financiallyAccredited" class="ui-error">修改密码会撤销当前资金资格，需重新验证。</p>
      <form class="auth-fields" @submit.prevent="change" autocomplete="off">
        <template v-if="enrolling">
          <label for="code">本人接收码</label>
          <input id="code" name="enrollmentCode" type="password" class="ui-input" required minlength="43" maxlength="43" autocomplete="off">
        </template>
        <label for="current">{{ session.passwordChangeRequired ? '临时密码' : '当前密码' }}</label>
        <input id="current" name="currentPassword" type="password" class="ui-input" autocomplete="current-password" required maxlength="72">
        <label for="next">新密码（16–72 位，至少 8 种字符）</label>
        <input id="next" name="newPassword" type="password" class="ui-input" autocomplete="new-password" required minlength="16" maxlength="72">
        <label for="repeat">确认新密码</label>
        <input id="repeat" name="repeat" type="password" class="ui-input" autocomplete="new-password" required minlength="16" maxlength="72">
        <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
        <button class="ui-btn ui-btn--primary" type="submit" :disabled="busy">{{ busy ? '保存中…' : '保存并退出登录' }}</button>
        <button v-if="session.passwordChangeRequired" class="ui-btn" type="button" :disabled="busy" @click="leave">退出登录</button>
        <button v-else class="ui-btn" type="button" :disabled="busy" @click="changing = false; enrolling = false; error = ''">取消</button>
      </form>
    </section>
  </main>

  <div v-else class="admin-shell" :class="{ 'is-collapsed': collapsed }">
    <aside class="admin-nav" aria-label="平台模块">
      <div class="admin-nav-head">
        <div class="admin-brand">
          <svg class="ui-icon admin-brand-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M12 3l8 4v5c0 4.5-3.2 7.8-8 9-4.8-1.2-8-4.5-8-9V7l8-4z" />
            <path d="M9.5 12l1.8 1.8 3.6-3.8" />
          </svg>
          <strong v-if="!collapsed">星阁总控台</strong>
        </div>
      </div>
      <div class="admin-nav-scroll">
        <section v-for="group in nav" :key="group.title" class="admin-group">
          <p v-if="!collapsed" class="admin-group-title">
            <svg class="ui-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="strokes[group.icon - 1]" /></svg>
            <span>{{ group.title }}</span>
          </p>
          <button
            v-for="link in group.links.filter(r => !r.path.includes(':'))"
            :key="link.id"
            class="admin-link"
            type="button"
            :title="link.navLabel || link.title"
            :aria-current="route?.id === link.id ? 'page' : undefined"
            @click="navigate(link.id)"
          >
            <svg v-if="collapsed" class="ui-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="strokes[group.icon - 1]" /></svg>
            <span v-else>{{ link.navLabel || link.title }}</span>
          </button>
        </section>
      </div>
    </aside>

    <header class="admin-top">
      <div class="admin-top-left">
        <button type="button" class="ui-btn ui-btn--quiet admin-collapse" :title="collapsed ? '展开菜单' : '收起菜单'" @click="collapsed = !collapsed">
          <svg class="ui-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M4 6h16M4 12h16M4 18h16" />
          </svg>
        </button>
        <div class="admin-crumb">
          <span v-if="activeGroup">{{ activeGroup.title }}</span>
          <span v-if="activeGroup && activeLink" class="admin-crumb-sep" aria-hidden="true">/</span>
          <strong v-if="activeLink">{{ activeLink.navLabel || activeLink.title }}</strong>
        </div>
      </div>
      <div class="admin-top-right">
        <span class="ui-badge ui-badge--accent" :title="'ID ' + session.actorId">{{ roleTag }}</span>
        <span v-if="session.financiallyAccredited" class="ui-badge ui-badge--ok">资金资格已核验</span>
        <button v-else-if="session.financeEnrollmentAllowed" type="button" class="ui-btn ui-btn--quiet" @click="enrolling = true; error = ''">资金资格</button>
        <button v-if="session.independent" type="button" class="ui-btn ui-btn--quiet" @click="changing = true; error = ''">修改密码</button>
        <button type="button" class="ui-btn ui-btn--quiet admin-logout" @click="leave">退出</button>
      </div>
    </header>

    <main class="admin-main">
      <Transition v-if="content" name="ui-view" mode="out-in">
        <component :is="content" :key="session.epoch + '-' + route?.id" />
      </Transition>
      <p v-else class="ui-empty">此账号暂无可访问的后台页面。</p>
    </main>

    <UiToast />
  </div>
</template>

<style scoped>
.admin-shell{min-height:100vh;display:grid;grid-template-columns:220px minmax(0,1fr);grid-template-rows:56px 1fr;background:var(--ui-canvas);transition:grid-template-columns 180ms var(--ui-ease)}
.admin-shell.is-collapsed{grid-template-columns:60px minmax(0,1fr)}
.admin-nav{grid-column:1;grid-row:1/-1;position:sticky;top:0;height:100vh;display:flex;flex-direction:column;background:var(--ui-bg);border-right:1px solid var(--ui-line);overflow:hidden}
.admin-nav-head{min-height:56px;flex:0 0 auto;display:flex;align-items:center;padding:0 16px;border-bottom:1px solid var(--ui-line)}
.is-collapsed .admin-nav-head{justify-content:center;padding:0}
.admin-brand{display:flex;align-items:center;gap:9px;font-size:15px;font-weight:600;color:var(--ui-text);white-space:nowrap}
.admin-brand-icon{width:20px;height:20px;color:var(--ui-accent);background:transparent}
.admin-nav-scroll{flex:1 1 auto;overflow-y:auto;display:grid;align-content:start;gap:12px;padding:12px 8px 20px}
.admin-group{display:grid;gap:2px}
.admin-group-title{color:var(--ui-muted);display:flex;align-items:center;gap:7px;font-size:12px;font-weight:500;padding:4px 10px}
.admin-group-title .ui-icon{width:14px;height:14px;color:var(--ui-muted);background:transparent}
.admin-link{display:flex;align-items:center;width:100%;min-height:36px;color:var(--ui-text-secondary);border:0;border-radius:4px;background:transparent;text-align:left;padding:6px 12px 6px 31px;font-size:13.5px;font-weight:500}
.is-collapsed .admin-link{justify-content:center;padding:6px}
.admin-link:hover{background:var(--ui-surface-subtle);color:var(--ui-text)}
.admin-link[aria-current]{background:var(--ui-accent-soft);color:var(--ui-accent);font-weight:600}
.admin-top{grid-column:2/-1;grid-row:1;position:sticky;top:0;z-index:20;display:flex;justify-content:space-between;align-items:center;gap:12px;min-height:56px;padding:0 20px;background:var(--ui-bg);border-bottom:1px solid var(--ui-line)}
.admin-top-left{display:flex;align-items:center;gap:10px;min-width:0}
.admin-collapse{padding:6px;min-height:32px}
.admin-crumb{display:flex;align-items:center;gap:6px;font-size:13.5px;color:var(--ui-muted);min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.admin-crumb strong{color:var(--ui-text);font-weight:600}
.admin-crumb-sep{color:#c9cdd4}
.admin-top-right{display:flex;align-items:center;gap:6px;flex-shrink:0}
.admin-logout:not(:disabled):hover{color:var(--ui-danger);background:var(--ui-danger-soft)}
.admin-main{grid-column:2;grid-row:2;padding:20px;min-width:0}
@media(max-width:780px){
  .admin-shell,.admin-shell.is-collapsed{display:flex;flex-direction:column}
  .admin-nav{position:static;height:auto;border-right:0;border-bottom:1px solid var(--ui-line)}
  .admin-nav-head{min-height:48px}
  .admin-nav-scroll{display:flex;overflow-x:auto;padding:8px;gap:8px}
  .admin-group{min-width:130px}
  .admin-link{padding-left:10px}
  .admin-collapse{display:none}
  .admin-top{padding:0 12px}
}
@media(max-width:600px){.admin-crumb{display:none}}
</style>
