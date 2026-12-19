<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, provide, reactive, ref, shallowRef, watch } from 'vue'
import {
  ArrowDown, Brush, Close, Moon, Sunny, Operation, Checked, DataBoard, Expand, Fold, Key, Lock, Monitor, Money, Refresh,
  Setting, Shop, SwitchButton, TrendCharts, User,
} from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { ADMIN_CONTEXT } from '../core/context'
import { readableError } from '../core/api'
import { allowed, groups, locate, toHash, type AdminLocation, type AdminRouteId, type RouteOptions } from '../core/routes'
import { createAdminSession } from '../core/session'
import { registry } from './registry'
import TagsView, { type VisitedTab } from '../components/eladmin/TagsView.vue'
import BrandMark from './BrandMark.vue'
import CommandMenu from './CommandMenu.vue'
import UiToast from '../ui/UiToast.vue'

const { session, api, restore, login, logout, clear, refreshIdentity, can } = createAdminSession()
const checkingSession = ref(true)
const sidebarCollapsed = ref(false)
const compact = ref(false)
const dark = ref(false)
const palette = ref('blue')
const colors = [
  { key: 'blue', color: '#365cf5', name: '星蓝' },
  { key: 'teal', color: '#007c79', name: '青碧' },
  { key: 'violet', color: '#7047d9', name: '紫罗兰' },
]
watch([dark, palette, compact], () => {
  const root = document.documentElement
  root.classList.toggle('dark', dark.value)
  root.dataset.palette = palette.value
  root.dataset.density = compact.value ? 'compact' : 'normal'
}, { immediate: true })
const mobile = window.matchMedia('(max-width: 900px)')
const narrow = ref(mobile.matches)
const drawerOpen = ref(false)
const collapsed = computed(() => !narrow.value && sidebarCollapsed.value)
const content = ref<HTMLElement>()
const hamburger = ref<HTMLButtonElement>()
const closeDrawer = ref<HTMLButtonElement>()
watch(drawerOpen, async open => {
  await nextTick()
  if (open) closeDrawer.value?.focus()
  else if (narrow.value) hamburger.value?.focus()
})
function onWidth() { narrow.value = mobile.matches; drawerOpen.value = false }
function toggleSidebar() {
  if (narrow.value) drawerOpen.value = !drawerOpen.value
  else sidebarCollapsed.value = !sidebarCollapsed.value
}

const form = reactive({ username: '', password: '' })
const pending = ref(false)
const signingOut = ref(false)
const loginError = ref('')
const rotating = ref(false)
const enrollOpen = ref(false)
const pwForm = reactive({ current: '', next: '', confirm: '' })
const enrollForm = reactive({ current: '', next: '', confirm: '', code: '' })
const pwError = ref('')
const pwSaving = ref(false)
const locationState = shallowRef<AdminLocation | null>(null)
const visitedTabs = ref<VisitedTab[]>([])

const groupIcons = [DataBoard, Shop, Money, TrendCharts, Checked, Monitor, Setting]

const permittedRoutes = computed(() => {
  const s = session.value
  if (!s || s.passwordChangeRequired) return []
  return registry.filter(r => allowed(r.access, s.permissions) &&
    (r.id !== 'a1.cs-desk' || s.roles.includes('SUPER_ADMIN')))
})

const menuGroups = computed(() => {
  return groups.map((g, idx) => ({
    title: g.title,
    icon: groupIcons[idx] ?? Setting,
    items: permittedRoutes.value.filter(r => r.navLabel && g.pages.includes(r.id.split('.')[0] as (typeof g.pages)[number])),
  })).filter(g => g.items.length > 0)
})

const activeRoute = computed(() => {
  const loc = locationState.value
  return loc ? permittedRoutes.value.find(r => r.id === loc.id) : undefined
})

const activeGroupTitle = computed(() => {
  const id = activeRoute.value?.id
  if (!id) return ''
  const pagePrefix = id.split('.')[0]
  return groups.find(g => g.pages.includes(pagePrefix as never))?.title ?? ''
})

const home = computed(() => permittedRoutes.value.find(r => r.id === 'a1.dashboard')
  ?? permittedRoutes.value.find(r => r.navLabel))
const activeMenuId = computed(() => activeRoute.value?.id === 'a3.payments' ? 'a3.clubs' : activeRoute.value?.id)
const menu = ref<{ open(index: string): void }>()
watch([activeMenuId, collapsed, drawerOpen], async () => {
  await nextTick()
  if (!collapsed.value && activeGroupTitle.value) {
    menu.value?.open(activeGroupTitle.value)
    document.querySelector('#sidebar .el-menu-item.is-active')?.scrollIntoView({ block: 'nearest' })
  }
}, { flush: 'post' })

const activeView = shallowRef()
const loadError = ref(false)
const retry = ref(0)
let loadSeq = 0
watch([activeRoute, retry], async ([route]) => {
  const seq = ++loadSeq
  activeView.value = undefined
  loadError.value = false
  document.title = route ? route.title + ' · 星阁平台总控' : '星阁平台总控'
  if (!route) return
  content.value?.scrollTo(0, 0)
  try {
    const mod = await route.load()
    if (seq === loadSeq) activeView.value = mod.default
  } catch {
    if (seq === loadSeq) loadError.value = true
  }
}, { immediate: true })

function syncFromHash() {
  const s = session.value
  if (!s || s.passwordChangeRequired) { locationState.value = null; return }
  const found = locate(window.location.hash, permittedRoutes.value)
  if (found) {
    locationState.value = found
    const meta = permittedRoutes.value.find(r => r.id === found.id)
    if (meta) {
      const existing = visitedTabs.value.find(t => t.id === meta.id)
      const options = { params: found.params, query: found.query }
      if (existing) existing.options = options
      else visitedTabs.value.push({ id: meta.id, title: meta.navLabel ?? meta.title, affix: meta.id === 'a1.dashboard', options })
    }
    return
  }
  const first = home.value
  if (first) navigate(first.id, { replace: true })
  else locationState.value = null
}

function navigate(id: AdminRouteId, options: RouteOptions = {}) {
  drawerOpen.value = false
  const target = permittedRoutes.value.find(r => r.id === id)
  if (!target) return
  const hash = toHash(target, options)
  if (options.replace) window.history.replaceState(null, '', hash)
  else if (window.location.hash !== hash) window.location.hash = hash
  syncFromHash()
}

function selectTab(id: AdminRouteId, replace = false) {
  const tab = visitedTabs.value.find(t => t.id === id)
  if (tab) navigate(tab.id, { ...tab.options, replace })
}

function closeTab(id: AdminRouteId) {
  const index = visitedTabs.value.findIndex(t => t.id === id && !t.affix)
  if (index < 0) return
  const next = visitedTabs.value.filter(t => t.id !== id)
  visitedTabs.value = next
  if (locationState.value?.id === id) {
    const fallback = next[index] ?? next.at(-1)
    if (fallback) selectTab(fallback.id, true)
    else if (home.value) navigate(home.value.id, { replace: true })
  }
}

function closeOtherTabs() {
  const cur = locationState.value?.id
  visitedTabs.value = visitedTabs.value.filter(t => t.affix || t.id === cur)
}

function closeAllTabs() {
  visitedTabs.value = visitedTabs.value.filter(t => t.affix)
  const first = visitedTabs.value[0] ?? home.value
  if (first) navigate(first.id, { replace: true })
}

watch(() => session.value?.epoch, () => {
  const first = home.value
  visitedTabs.value = first?.id === 'a1.dashboard'
    ? [{ id: first.id, title: first.title, affix: true, options: {} }] : []
  drawerOpen.value = false
  rotating.value = enrollOpen.value = false
  pwError.value = ''
  Object.assign(pwForm, { current: '', next: '', confirm: '' })
  Object.assign(enrollForm, { current: '', next: '', confirm: '', code: '' })
  syncFromHash()
})

provide(ADMIN_CONTEXT, {
  session,
  api,
  route: locationState,
  can,
  navigate,
  refreshIdentity,
})

const roleLabel = computed(() => {
  const roles = session.value?.roles ?? []
  if (roles.includes('SUPER_ADMIN')) return '超级管理员'
  if (roles.length) return roles[0]
  return '平台管理员'
})

async function handleLogin() {
  if (pending.value || signingOut.value) return
  if (!form.username.trim() || !form.password) {
    loginError.value = '请输入管理员账号和密码'
    return
  }
  pending.value = true
  loginError.value = ''
  try {
    await login(form.username.trim(), form.password)
    form.username = ''
    ElMessage.success('登录成功')
  } catch (e) {
    loginError.value = readableError(e)
  } finally {
    form.password = ''
    pending.value = false
  }
}

async function handleLogout() {
  if (signingOut.value || pwSaving.value) return
  signingOut.value = true
  loginError.value = ''
  try {
    await logout()
    ElMessage.success('已安全退出登录')
  } catch {
    loginError.value = '未能确认服务器已注销会话，请勿离开设备，刷新后重试。'
  } finally {
    signingOut.value = false
  }
}

watch(rotating, open => {
  if (!open) Object.assign(pwForm, { current: '', next: '', confirm: '' })
})
watch(enrollOpen, open => {
  if (!open) Object.assign(enrollForm, { current: '', next: '', confirm: '', code: '' })
})

async function submitPasswordChange() {
  if (pwSaving.value || !session.value) return
  if (!pwForm.current || pwForm.next.length < 12) {
    pwError.value = '新密码长度至少 12 位'
    return
  }
  if (pwForm.next !== pwForm.confirm) {
    pwError.value = '两次输入的新密码不一致'
    return
  }
  pwSaving.value = true
  pwError.value = ''
  try {
    await api.prepareWrite('POST', '/auth/change-password', { decode: x => x }).run(undefined, pwForm.current, pwForm.next)
    Object.assign(pwForm, { current: '', next: '', confirm: '' })
    rotating.value = false
    clear()
    ElMessage.success('密码已修改，请重新登录')
  } catch (e) {
    pwError.value = readableError(e)
  } finally {
    pwSaving.value = false
  }
}

async function submitEnroll() {
  if (pwSaving.value || !session.value?.financeEnrollmentAllowed || session.value.financiallyAccredited) return
  if (!enrollForm.current || enrollForm.next.length < 12 || !enrollForm.code.trim()) {
    pwError.value = '请完整填写当前密码、12 位以上新密码及离线授权码'
    return
  }
  if (enrollForm.next !== enrollForm.confirm) {
    pwError.value = '两次输入的新密码不一致'
    return
  }
  pwSaving.value = true
  pwError.value = ''
  try {
    await api.prepareWrite('POST', '/auth/finance-enrollment', { decode: x => x })
      .run(undefined, enrollForm.current, enrollForm.next, enrollForm.code.trim())
    Object.assign(enrollForm, { current: '', next: '', confirm: '', code: '' })
    enrollOpen.value = false
    clear()
    ElMessage.success('资金经办资质已激活，请重新登录')
  } catch (e) {
    pwError.value = readableError(e)
  } finally {
    pwSaving.value = false
  }
}

function handleUserCommand(cmd: string) {
  if (cmd === 'password') { pwError.value = ''; rotating.value = true }
  else if (cmd === 'finance') { pwError.value = ''; enrollOpen.value = true }
  else if (cmd === 'logout') void handleLogout()
}

let timer: ReturnType<typeof setInterval> | undefined
function onVisibility() {
  if (document.visibilityState === 'visible' && session.value) void refreshIdentity().catch(() => {})
}

onMounted(async () => {
  mobile.addEventListener('change', onWidth)
  window.addEventListener('hashchange', syncFromHash)
  document.addEventListener('visibilitychange', onVisibility)
  try {
    await restore()
  } finally {
    checkingSession.value = false
    syncFromHash()
  }
  timer = setInterval(() => {
    if (session.value) void refreshIdentity().catch(() => {})
  }, 45_000)
})

onBeforeUnmount(() => {
  mobile.removeEventListener('change', onWidth)
  window.removeEventListener('hashchange', syncFromHash)
  document.removeEventListener('visibilitychange', onVisibility)
  if (timer) clearInterval(timer)
})
</script>

<template>
  <div v-if="checkingSession" class="eladmin-boot">
    <el-icon class="is-loading" :size="24" color="var(--chart)"><Refresh /></el-icon>
    <span>正在恢复安全会话…</span>
  </div>

  <!-- Login Screen (Clean eladmin enterprise card) -->
  <div v-else-if="!session" class="eladmin-login">
    <div class="eladmin-login-box">
      <h1 class="eladmin-login-title"><BrandMark />星阁电竞 · 平台总控后台</h1>
      <el-form @submit.prevent="handleLogin" label-position="top">
        <el-form-item label="管理员账号">
          <el-input
            v-model.trim="form.username"
            placeholder="请输入管理员账号"
            :prefix-icon="User"
            size="large"
            autocomplete="username"
          />
        </el-form-item>
        <el-form-item label="登录密码">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            placeholder="请输入密码"
            :prefix-icon="Lock"
            size="large"
            autocomplete="current-password"
          />
        </el-form-item>
        <el-alert v-if="loginError" :title="loginError" type="error" :closable="false" show-icon style="margin-bottom: 14px" />
        <el-button type="primary" size="large" :loading="pending || signingOut" native-type="submit" style="width: 100%">
          {{ signingOut ? '正在退出…' : pending ? '登录中…' : '登录' }}
        </el-button>
      </el-form>
    </div>
  </div>

  <!-- Forced Password Rotation Screen -->
  <div v-else-if="session.passwordChangeRequired" class="eladmin-login">
    <div class="eladmin-login-box">
      <h1 class="eladmin-login-title"><BrandMark />首次登录需修改初始密码</h1>
      <el-form label-position="top" @submit.prevent="submitPasswordChange">
        <el-form-item label="当前密码"><el-input v-model="pwForm.current" autocomplete="current-password" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="pwForm.next" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="pwForm.confirm" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" style="margin-bottom: 12px" />
        <div style="display: flex; gap: 10px">
          <el-button type="primary" :loading="pwSaving" native-type="submit" style="flex: 1">确认修改</el-button>
          <el-button :disabled="pwSaving" @click="handleLogout">退出</el-button>
        </div>
      </el-form>
    </div>
  </div>

  <!-- Main eladmin Shell -->
  <div v-else class="eladmin-shell" @keydown.esc="drawerOpen = false">
    <div v-if="drawerOpen" class="sidebar-cover" @click="drawerOpen = false" />
    <aside v-if="!narrow || drawerOpen" id="sidebar" class="eladmin-sidebar" :class="{ collapsed }"
      :role="narrow ? 'dialog' : 'navigation'" :aria-modal="narrow || undefined" aria-label="主导航">
      <div class="brand-row">
        <button class="eladmin-logo" aria-label="返回首页" :disabled="!home" @click="home && navigate(home.id)">
          <BrandMark />
          <span v-if="!collapsed" class="eladmin-logo-text">星阁 · 平台总控</span>
        </button>
        <button v-if="narrow" ref="closeDrawer" class="nav-tool close-menu" aria-label="关闭导航" @click="drawerOpen = false">
          <el-icon :size="19"><Close /></el-icon>
        </button>
      </div>
      <el-scrollbar class="eladmin-menu-scroll">
        <el-menu
          ref="menu"
          :default-active="activeMenuId ?? ''"
          :collapse="collapsed"
          :default-openeds="[activeGroupTitle]"
          :collapse-transition="false"
          :unique-opened="false"
          @select="(idx: string) => navigate(idx as AdminRouteId)"
        >
          <el-sub-menu v-for="grp in menuGroups" :key="grp.title" :index="grp.title">
            <template #title>
              <el-icon><component :is="grp.icon" /></el-icon>
              <span>{{ grp.title }}</span>
            </template>
            <el-menu-item v-for="item in grp.items" :key="item.id" :index="item.id">
              {{ item.navLabel }}
            </el-menu-item>
          </el-sub-menu>
        </el-menu>
      </el-scrollbar>
    </aside>

    <div class="eladmin-main" :inert="drawerOpen">
      <header class="eladmin-navbar">
        <div class="navbar-left">
          <button ref="hamburger" class="nav-tool hamburger" aria-label="切换导航栏" aria-controls="sidebar"
            :aria-expanded="narrow ? drawerOpen : !collapsed" @click="toggleSidebar">
            <el-icon :size="20"><Expand v-if="collapsed || narrow" /><Fold v-else /></el-icon>
          </button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item v-if="activeGroupTitle" class="group-crumb">{{ activeGroupTitle }}</el-breadcrumb-item>
            <el-breadcrumb-item>{{ activeRoute?.navLabel ?? activeRoute?.title ?? '经营大盘' }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="navbar-right">
          <CommandMenu :key="session.epoch" :groups="menuGroups" @select="navigate" />
          <button class="nav-tool" :aria-pressed="compact" aria-label="紧凑密度" :title="compact ? '切换舒适密度' : '切换紧凑密度'" @click="compact = !compact">
            <el-icon :size="19"><Operation /></el-icon>
          </button>
          <button class="nav-tool" :aria-pressed="dark" aria-label="暗色主题" :title="dark ? '切换亮色' : '切换暗色'" @click="dark = !dark">
            <el-icon :size="19"><Sunny v-if="dark" /><Moon v-else /></el-icon>
          </button>
          <el-popover trigger="click" placement="bottom-end" title="主题色" :width="230">
            <template #reference>
              <button class="nav-tool" title="主题色" aria-label="主题色"><el-icon :size="19"><Brush /></el-icon></button>
            </template>
            <div class="palette">
              <button v-for="p in colors" :key="p.key" :aria-pressed="p.key === palette" @click="palette = p.key">
                <i :style="{ backgroundColor: p.color }" />{{ p.name }}
              </button>
            </div>
          </el-popover>
          <el-dropdown trigger="click" @command="handleUserCommand">
            <button class="user-trigger" aria-label="账号菜单" :title="'操作员 ID: ' + session.actorId">
              <el-icon><User /></el-icon>
              <span class="role-label">{{ roleLabel }}</span>
              <el-icon class="user-caret" :size="12"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="password" :icon="Key">修改密码</el-dropdown-item>
                <el-dropdown-item
                  v-if="session.financeEnrollmentAllowed && !session.financiallyAccredited"
                  command="finance"
                  :icon="Checked"
                >
                  激活资金资质
                </el-dropdown-item>
                <el-dropdown-item divided command="logout" :icon="SwitchButton">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <TagsView
        :tabs="visitedTabs"
        :active-id="activeRoute?.id"
        @select="selectTab"
        @close="closeTab"
        @close-others="closeOtherTabs"
        @close-all="closeAllTabs"
      />

      <main ref="content" class="eladmin-content">
        <el-empty v-if="!activeRoute" description="当前账号没有可访问的页面" />
        <div v-else-if="loadError" class="ui-error" role="alert">页面加载失败 <button class="ui-btn" @click="retry++">重试</button></div>
        <el-skeleton v-else-if="!activeView" :rows="6" animated />
        <Transition v-else name="ui-view" mode="out-in">
          <component :is="activeView" v-if="activeView" :key="`${session.epoch}-${activeRoute?.id}`" />
        </Transition>
      </main>
    </div>

    <!-- Change Password Dialog -->
    <el-dialog v-model="rotating" :close-on-click-modal="false" :close-on-press-escape="!pwSaving" :show-close="!pwSaving" title="修改登录密码" width="420px" destroy-on-close>
      <el-form label-position="top" @submit.prevent="submitPasswordChange">
        <el-form-item label="当前密码"><el-input v-model="pwForm.current" autocomplete="current-password" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="pwForm.next" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="pwForm.confirm" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" />
      </el-form>
      <template #footer>
        <el-button :disabled="pwSaving" @click="rotating = false">取消</el-button>
        <el-button type="primary" :loading="pwSaving" @click="submitPasswordChange">确认修改</el-button>
      </template>
    </el-dialog>

    <!-- Finance Enrollment Dialog -->
    <el-dialog v-model="enrollOpen" :close-on-click-modal="false" :close-on-press-escape="!pwSaving" :show-close="!pwSaving" title="激活资金经办/复核资质" width="440px" destroy-on-close>
      <el-form label-position="top" @submit.prevent="submitEnroll">
        <el-form-item label="当前密码"><el-input v-model="enrollForm.current" autocomplete="current-password" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="enrollForm.next" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="enrollForm.confirm" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="离线授权码"><el-input v-model.trim="enrollForm.code" type="password" show-password autocomplete="off" /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" />
      </el-form>
      <template #footer>
        <el-button :disabled="pwSaving" @click="enrollOpen = false">取消</el-button>
        <el-button type="primary" :loading="pwSaving" @click="submitEnroll">激活并重新登录</el-button>
      </template>
    </el-dialog>

    <UiToast />
  </div>
</template>

<style scoped>
.eladmin-boot, .eladmin-login {
  min-height: 100vh;
  min-height: 100dvh;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 20px;
  color: var(--muted);
}
.eladmin-login {
  background:
    radial-gradient(ellipse at 14% 8%, color-mix(in srgb, var(--chart) 12%, transparent), transparent 52%),
    radial-gradient(ellipse at 90% 90%, color-mix(in srgb, var(--chart) 9%, transparent), transparent 42%),
    var(--bg);
}
.eladmin-login-box {
  position: relative;
  width: min(100%, 420px);
  padding: clamp(20px, 5vw, 40px);
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: 20px;
  box-shadow: 0 20px 70px rgba(28, 57, 110, .11);
}
.eladmin-login-title { display: flex; align-items: center; gap: 11px; font-size: 20px; font-weight: 650; color: var(--ink); margin: 0 0 30px; }
.eladmin-login :deep(.el-form-item) { margin-bottom: 22px; }
.eladmin-login :deep(.el-input__wrapper) { min-height: 46px; }
.eladmin-login :deep(.el-button--large) { min-height: 46px; font-size: 15px; }
.eladmin-shell { display: flex; width: 100%; height: 100vh; height: 100dvh; overflow: hidden; }
.eladmin-sidebar {
  width: 240px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  background: var(--surface);
  border-right: 1px solid var(--line);
  transition: width .18s ease;
}
.eladmin-sidebar.collapsed { width: 72px; }
.brand-row { display: flex; align-items: center; flex: none; border-bottom: 1px solid var(--line); margin-bottom: 8px; }
.close-menu { margin-right: 12px; }
.eladmin-logo {
  display: flex;
  align-items: center;
  width: 100%;
  gap: 13px;
  font-weight: 650;
  font-size: 17px;
  height: 62px;
  min-width: 0;
  padding: 0 19px;
  flex-shrink: 1;
  background: transparent;
  color: var(--ink);
  border: 0;
  white-space: nowrap;
  overflow: hidden;
  cursor: pointer;
}
.eladmin-menu-scroll { flex: 1; min-height: 0; }
.eladmin-sidebar.collapsed :deep(.el-sub-menu__title) { justify-content: center; }
.eladmin-sidebar :deep(.el-menu--inline) { padding-bottom: 2px; }
.eladmin-sidebar :deep(.el-sub-menu__title .el-icon:not(.el-sub-menu__icon-arrow)) { flex: none; }
.eladmin-sidebar :deep(.el-sub-menu .el-menu-item) { padding-left: 42px; }
:global(html[data-density="compact"] .eladmin-sidebar .el-menu) { --el-menu-item-height: 38px; --el-menu-sub-item-height: 33px; }
.eladmin-sidebar :deep(.el-menu) {
  --el-menu-item-height: 46px;
  --el-menu-sub-item-height: 40px;
  --el-menu-hover-bg-color: var(--accent-soft);
  --el-menu-text-color: var(--ink-secondary);
  --el-menu-active-color: var(--chart);
  border: 0;
  padding-bottom: 8px;
}
.eladmin-sidebar :deep(.el-sub-menu__title) { font-weight: 600; margin: 3px 0; }
.eladmin-sidebar :deep(.el-sub-menu.is-active > .el-sub-menu__title) { color: var(--chart); }
.eladmin-sidebar :deep(.el-menu-item) { margin: 2px 12px; min-width: 0; border-radius: 9px; font-size: 14px; }
.eladmin-sidebar :deep(.el-menu-item.is-active) { background: var(--accent-soft); font-weight: 600; }
.eladmin-sidebar :deep(.el-menu-item.is-active::after) { content: ''; width: 6px; height: 6px; border-radius: 50%; background: currentColor; margin-left: auto; }
.eladmin-sidebar :deep(.el-menu--collapse) { width: 100%; }
.eladmin-main { display: flex; flex: 1; min-height: 0; min-width: 0; flex-direction: column; }
.eladmin-navbar, .navbar-left, .navbar-right, .user-trigger, .nav-tool { display: flex; align-items: center; gap: 10px; }
.eladmin-navbar {
  flex: none;
  height: 63px;
  gap: 14px;
  justify-content: space-between;
  background: var(--surface);
  border-bottom: 1px solid var(--line);
  padding: 0 var(--space);
}
.navbar-left, .el-breadcrumb { min-width: 0; }
.el-breadcrumb { overflow: hidden; line-height: 1.5; }
.navbar-right, .nav-tool { flex: none; }
.nav-tool { min-width: 32px; min-height: 34px; justify-content: center; }
.nav-tool[aria-pressed=true] { color: var(--chart); }
.role-label { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 128px; }
.el-breadcrumb { display: flex; white-space: nowrap; }
.el-breadcrumb :deep(.el-breadcrumb__item:last-child) { overflow: hidden; text-overflow: ellipsis; }
.el-breadcrumb :deep(.el-breadcrumb__item:last-child .el-breadcrumb__inner) { color: var(--ink); font-weight: 600; }
.nav-tool, .user-trigger { cursor: pointer; color: var(--ink-secondary); padding: 6px; background: none; border: 0; font-size: 14px; }
.nav-tool:hover, .user-trigger:hover { color: var(--chart); }
.user-trigger { gap: 6px; padding-right: 0; min-height: 34px; }
.user-trigger :deep(.el-icon:first-child) { color: var(--chart); font-size: 18px; }
:global(html[data-density="compact"] .eladmin-navbar), :global(html[data-density="compact"] .eladmin-logo) { height: 52px; }
.eladmin-content { flex: 1; padding: var(--space); min-width: 0; min-height: 0; overflow: auto; scrollbar-gutter: stable; }
.palette { display: flex; justify-content: space-between; gap: 10px; margin-top: 16px; }
.palette button { display: grid; justify-items: center; gap: 8px; cursor: pointer; background: none; border: 0; color: var(--muted); }
.palette button[aria-pressed=true] { color: var(--chart); font-weight: 600; }
.palette i { display: block; width: 22px; height: 22px; border-radius: 50%; }
.palette button[aria-pressed=true] i { outline: 2px solid var(--chart); outline-offset: 2px; }
@media(max-width:900px) {
  .eladmin-sidebar { position: fixed; inset: 0 auto 0 0; z-index: 1010; max-width: 85vw; }
  .sidebar-cover { position: fixed; inset: 0; z-index: 1009; background: rgba(8, 19, 44, .38); }
  .eladmin-navbar { height: 54px; padding: 0 12px; gap: 4px; }
  .navbar-left, .navbar-right { gap: 2px; }
  .eladmin-content { padding: 12px; scrollbar-gutter: auto; }
  .role-label, .user-caret, .group-crumb { display: none; }
}
@media(max-width:400px) {
  .eladmin-login { padding: 12px; }
  .eladmin-login-title { font-size: 17px; }
  .eladmin-navbar { padding: 0 6px; }
  .nav-tool { padding: 5px; }
  .el-breadcrumb { font-size: 13px; }
}
</style>
