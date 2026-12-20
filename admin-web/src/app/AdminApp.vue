<!-- Art Design Pro · layouts/art-menus/art-sidebar-menu + layouts/art-header-bar · MIT · public/art-design-pro.LICENSE.txt -->
<script setup lang="ts">
import ArtAction from '../components/art/ArtAction.vue'
import ArtAuthLayout from '../components/art/ArtAuthLayout.vue'
import ArtBreadcrumb from '../components/art/ArtBreadcrumb.vue'
import ArtButton from '../components/art/ArtButton.vue'
import ArtDialog from '../components/art/ArtDialog.vue'
import ArtForm from '../components/art/ArtForm.vue'
import ArtGlobalSearch from '../components/art/ArtGlobalSearch.vue'
import ArtHeaderBar from '../components/art/ArtHeaderBar.vue'
import ArtIconButton from '../components/art/ArtIconButton.vue'
import ArtLoading from '../components/art/ArtLoading.vue'
import ArtPageContent from '../components/art/ArtPageContent.vue'
import ArtSettingsPanel from '../components/art/ArtSettingsPanel.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, provide, reactive, ref, shallowRef, watch } from 'vue'
import {
  ArrowDown, Brush, Close, FullScreen, Moon, Sunny, Operation, Checked, DataBoard, Expand, Fold, Key, Lock, Monitor, Money,
  Refresh, Setting, Shop, SwitchButton, TrendCharts, User,
} from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { ADMIN_CONTEXT } from '../core/context'
import { readableError } from '../core/api'
import { allowed, groups, locate, toHash, type AdminLocation, type AdminRouteId, type RouteOptions } from '../core/routes'
import { createAdminSession } from '../core/session'
import { registry } from './registry'
import ArtWorkTab, { type VisitedTab } from '../components/art/ArtWorkTab.vue'
import SidebarSubmenu from '../components/art/SidebarSubmenu.vue'
import BrandMark from './BrandMark.vue'

const UI_PREFS_KEY = 'delta_admin_ui_prefs'
interface UiPrefs {
  sidebarCollapsed: boolean
  compact: boolean
  dark: boolean
  palette: string
  shadow: boolean
  transition: string
  showWorkTab: boolean
  showBreadcrumb: boolean
  uniqueOpened: boolean
  tabStyle: 'card' | 'google'
}
const DEFAULT_PREFS: UiPrefs = {
  sidebarCollapsed: false,
  compact: false,
  dark: false,
  palette: 'blue',
  shadow: false,
  transition: 'slide-right',
  showWorkTab: true,
  showBreadcrumb: true,
  uniqueOpened: false,
  tabStyle: 'card',
}
function loadUiPrefs(): UiPrefs {
  try {
    const raw = localStorage.getItem(UI_PREFS_KEY)
    if (!raw) return { ...DEFAULT_PREFS }
    const p = JSON.parse(raw) as Partial<UiPrefs>
    return {
      sidebarCollapsed: Boolean(p.sidebarCollapsed),
      compact: Boolean(p.compact),
      dark: Boolean(p.dark),
      palette: p.palette === 'teal' || p.palette === 'violet' ? p.palette : 'blue',
      shadow: Boolean(p.shadow),
      transition: p.transition === 'fade' || p.transition === 'none' ? p.transition : 'slide-right',
      showWorkTab: p.showWorkTab !== false,
      showBreadcrumb: p.showBreadcrumb !== false,
      uniqueOpened: Boolean(p.uniqueOpened),
      tabStyle: p.tabStyle === 'google' ? 'google' : 'card',
    }
  } catch {
    return { ...DEFAULT_PREFS }
  }
}
const savedPrefs = loadUiPrefs()
const { session, api, restore, login, logout, clear, refreshIdentity, can } = createAdminSession()
const checkingSession = ref(true)
const sidebarCollapsed = ref(savedPrefs.sidebarCollapsed)
const compact = ref(savedPrefs.compact)
const dark = ref(savedPrefs.dark)
const palette = ref(savedPrefs.palette)
const settings = ref(false)
const shadow = ref(savedPrefs.shadow)
const transition = ref(savedPrefs.transition)
const showWorkTab = ref(savedPrefs.showWorkTab)
const showBreadcrumb = ref(savedPrefs.showBreadcrumb)
const uniqueOpened = ref(savedPrefs.uniqueOpened)
const tabStyle = ref<'card' | 'google'>(savedPrefs.tabStyle)
const isFullscreen = ref(false)
const pageReloadSeq = ref(0)

function resetUiPrefs() {
  sidebarCollapsed.value = DEFAULT_PREFS.sidebarCollapsed
  compact.value = DEFAULT_PREFS.compact
  dark.value = DEFAULT_PREFS.dark
  palette.value = DEFAULT_PREFS.palette
  shadow.value = DEFAULT_PREFS.shadow
  transition.value = DEFAULT_PREFS.transition
  showWorkTab.value = DEFAULT_PREFS.showWorkTab
  showBreadcrumb.value = DEFAULT_PREFS.showBreadcrumb
  uniqueOpened.value = DEFAULT_PREFS.uniqueOpened
  tabStyle.value = DEFAULT_PREFS.tabStyle
  ElMessage.success('已恢复默认界面设置')
}

function toggleFullscreen() {
  if (document.fullscreenElement) {
    void document.exitFullscreen().catch(() => {})
  } else {
    void document.documentElement.requestFullscreen?.().catch(() => {})
  }
}

function onFullscreenChange() {
  isFullscreen.value = Boolean(document.fullscreenElement)
}

function refreshCurrentPage(id?: AdminRouteId) {
  if (id && id !== activeRoute.value?.id) {
    selectTab(id)
  }
  pageReloadSeq.value++
}

watch(shadow, value => { document.documentElement.dataset.boxMode = value ? 'shadow-mode' : 'border-mode' }, { immediate: true })
watch([dark, palette, compact], () => {
  const root = document.documentElement
  root.classList.toggle('dark', dark.value)
  root.dataset.palette = palette.value
  root.dataset.density = compact.value ? 'compact' : 'normal'
}, { immediate: true })
watch([sidebarCollapsed, compact, dark, palette, shadow, transition, showWorkTab, showBreadcrumb, uniqueOpened, tabStyle], () => {
  try {
    const payload: UiPrefs = {
      sidebarCollapsed: sidebarCollapsed.value,
      compact: compact.value,
      dark: dark.value,
      palette: palette.value,
      shadow: shadow.value,
      transition: transition.value,
      showWorkTab: showWorkTab.value,
      showBreadcrumb: showBreadcrumb.value,
      uniqueOpened: uniqueOpened.value,
      tabStyle: tabStyle.value,
    }
    localStorage.setItem(UI_PREFS_KEY, JSON.stringify(payload))
  } catch {
    // ignore storage errors
  }
})
const mobile = window.matchMedia('(max-width: 900px)')
const narrow = ref(mobile.matches)
const drawerOpen = ref(false)
const collapsed = computed(() => !narrow.value && sidebarCollapsed.value)
const content = ref<{ scrollToTop(): void }>()
const hamburger = ref<InstanceType<typeof ArtAction>>()
const closeDrawer = ref<InstanceType<typeof ArtAction>>()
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

const breadcrumbSiblings = computed(() => {
  const group = menuGroups.value.find(g => g.title === activeGroupTitle.value)
  if (!group) return []
  return group.items.map(r => ({
    id: r.id,
    label: r.navLabel ?? r.title,
    active: r.id === activeMenuId.value,
  }))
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
  content.value?.scrollToTop()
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

function closeLeftTabs(targetId?: AdminRouteId) {
  const anchor = targetId ?? locationState.value?.id
  const idx = anchor ? visitedTabs.value.findIndex(t => t.id === anchor) : -1
  if (idx <= 0) return
  visitedTabs.value = visitedTabs.value.filter((t, i) => t.affix || i >= idx)
  if (locationState.value?.id && !visitedTabs.value.some(t => t.id === locationState.value?.id)) {
    if (anchor) selectTab(anchor, true)
  }
}

function closeRightTabs(targetId?: AdminRouteId) {
  const anchor = targetId ?? locationState.value?.id
  const idx = anchor ? visitedTabs.value.findIndex(t => t.id === anchor) : -1
  if (idx < 0 || idx >= visitedTabs.value.length - 1) return
  visitedTabs.value = visitedTabs.value.filter((t, i) => t.affix || i <= idx)
  if (locationState.value?.id && !visitedTabs.value.some(t => t.id === locationState.value?.id)) {
    if (anchor) selectTab(anchor, true)
  }
}

function closeOtherTabs(targetId?: AdminRouteId) {
  const cur = targetId ?? locationState.value?.id
  visitedTabs.value = visitedTabs.value.filter(t => t.affix || t.id === cur)
  if (cur && locationState.value?.id !== cur) selectTab(cur, true)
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
  settings.value = rotating.value = enrollOpen.value = false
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
  } catch {
    loginError.value = '退出未确认，请勿离开设备，刷新后重试。'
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
  document.addEventListener('fullscreenchange', onFullscreenChange)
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
  document.removeEventListener('fullscreenchange', onFullscreenChange)
  if (timer) clearInterval(timer)
})
</script>

<template>
  <ArtLoading v-if="checkingSession" full />
  <ArtAuthLayout v-else-if="!session" v-model:dark="dark" title="登录平台总控">
    <ArtForm :items="[{ key: 'username', label: '管理员账号' }, { key: 'password', label: '登录密码' }]"
      :model-value="form" @submit.prevent="handleLogin" label-position="top">
      <template #username>
        <ElInput v-model.trim="form.username" placeholder="请输入管理员账号" :prefix-icon="User"
          size="large" autocomplete="username" />
      </template>
      <template #password>
        <ElInput v-model="form.password" type="password" show-password placeholder="请输入密码"
          :prefix-icon="Lock" size="large" autocomplete="current-password" />
      </template>
      <ElAlert v-if="loginError" :title="loginError" type="error" :closable="false" show-icon style="margin-bottom: 14px" />
      <ArtButton type="primary" size="large" :loading="pending || signingOut" native-type="submit" style="width: 100%">登录</ArtButton>
    </ArtForm>
  </ArtAuthLayout>
  <ArtAuthLayout v-else-if="session.passwordChangeRequired" v-model:dark="dark" title="修改初始密码">
      <ArtForm label-position="top" @submit.prevent="submitPasswordChange">
        <el-form-item label="当前密码"><el-input v-model="pwForm.current" autocomplete="current-password" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="pwForm.next" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="pwForm.confirm" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" style="margin-bottom: 12px" />
        <div style="display: flex; gap: 10px">
          <ArtButton type="primary" :loading="pwSaving" native-type="submit" style="flex: 1">确认修改</ArtButton>
          <ArtButton :disabled="pwSaving" @click="handleLogout">退出</ArtButton>
        </div>
      </ArtForm>
  </ArtAuthLayout>

  <div v-else class="art-shell" @keydown.esc="drawerOpen = false">
    <div v-if="drawerOpen" class="sidebar-cover" @click="drawerOpen = false" />
    <aside v-if="!narrow || drawerOpen" id="sidebar" class="layout-sidebar menu-left art-sidebar" :class="{ collapsed }"
      :role="narrow ? 'dialog' : 'navigation'" :aria-modal="narrow || undefined" aria-label="主导航">
      <div class="header brand-row">
        <ArtAction class="art-logo" aria-label="返回首页" :disabled="!home" @click="home && navigate(home.id)">
          <BrandMark />
          <span v-if="!collapsed" class="art-logo-text">星阁 · 平台总控</span>
        </ArtAction>
        <ArtAction v-if="narrow" ref="closeDrawer" class="nav-tool close-menu" aria-label="关闭导航" @click="drawerOpen = false">
          <el-icon :size="19"><Close /></el-icon>
        </ArtAction>
      </div>
      <ElScrollbar class="art-menu-scroll">
        <ElMenu
          popper-class="menu-left-popper"
          :show-timeout="50" :hide-timeout="50"
          ref="menu"
          :default-active="activeMenuId ?? ''"
          :collapse="collapsed"
          :default-openeds="[activeGroupTitle]"
          :collapse-transition="false"
          :unique-opened="uniqueOpened"
          @select="(idx: string) => navigate(idx as AdminRouteId)"
        >
          <SidebarSubmenu :list="menuGroups" />
        </ElMenu>
      </ElScrollbar>
    </aside>

    <div class="art-main" :inert="drawerOpen">
      <ArtHeaderBar>
        <template #left>
          <ArtAction ref="hamburger" class="nav-tool hamburger" aria-label="切换导航栏" aria-controls="sidebar"
            :aria-expanded="narrow ? drawerOpen : !collapsed" @click="toggleSidebar">
            <el-icon :size="20"><Expand v-if="collapsed || narrow" /><Fold v-else /></el-icon>
          </ArtAction>
          <ArtIconButton :icon="Refresh" aria-label="刷新当前页" title="刷新当前页" @click="refreshCurrentPage()" />
          <ArtBreadcrumb
            v-if="showBreadcrumb"
            :items="[activeGroupTitle, activeRoute?.navLabel ?? activeRoute?.title ?? '经营大盘'].filter(Boolean)"
            :siblings="breadcrumbSiblings"
            @select="navigate"
          />
        </template>
          <ArtGlobalSearch :key="session.epoch" :groups="menuGroups" @select="navigate" />
          <ArtIconButton :icon="FullScreen" :aria-pressed="isFullscreen" :aria-label="isFullscreen ? '退出全屏' : '全屏显示'" :title="isFullscreen ? '退出全屏' : '全屏显示'" @click="toggleFullscreen" />
          <ArtIconButton :icon="Operation" :aria-pressed="compact" aria-label="紧凑密度" title="紧凑密度" @click="compact = !compact" />
          <ArtIconButton :icon="dark ? Sunny : Moon" :aria-pressed="dark" aria-label="暗色主题" title="暗色主题" @click="dark = !dark" />
          <ArtIconButton :icon="Brush" title="界面设置" aria-label="界面设置" @click="settings = true" />
          <el-dropdown trigger="click" @command="handleUserCommand">
            <ArtAction class="user-trigger" aria-label="账号菜单" :title="'操作员 ID: ' + session.actorId">
              <el-icon><User /></el-icon>
              <span class="role-label">{{ roleLabel }}</span>
              <el-icon class="user-caret" :size="12"><ArrowDown /></el-icon>
            </ArtAction>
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
      </ArtHeaderBar>

      <ArtWorkTab
        v-if="showWorkTab"
        :tabs="visitedTabs"
        :active-id="activeRoute?.id"
        :tab-style="tabStyle"
        @select="selectTab"
        @refresh="refreshCurrentPage"
        @close="closeTab"
        @close-left="closeLeftTabs"
        @close-right="closeRightTabs"
        @close-others="closeOtherTabs"
        @close-all="closeAllTabs"
      />

      <ArtPageContent ref="content" :transition="transition"
        :page-key="[session.epoch, activeRoute?.id, pageReloadSeq, activeView ? 'ready' : 'pending'].join('-')">
        <ElEmpty v-if="!activeRoute" description="当前账号没有可访问的页面" />
        <div v-else-if="loadError" class="ui-error" role="alert">
          页面加载失败 <ArtButton @click="retry++">重试</ArtButton>
        </div>
        <ArtLoading v-else-if="!activeView" />
        <component v-else :is="activeView" :key="pageReloadSeq" />
      </ArtPageContent>
    </div>

    <ArtSettingsPanel
      v-model="settings"
      v-model:compact="compact"
      v-model:dark="dark"
      v-model:palette="palette"
      v-model:shadow="shadow"
      v-model:transition="transition"
      v-model:show-work-tab="showWorkTab"
      v-model:show-breadcrumb="showBreadcrumb"
      v-model:unique-opened="uniqueOpened"
      v-model:tab-style="tabStyle"
      @reset="resetUiPrefs"
    />

    <!-- Change Password Dialog -->
    <ArtDialog v-model="rotating" :close-on-click-modal="false" :close-on-press-escape="!pwSaving" :show-close="!pwSaving" title="修改登录密码" width="420px" destroy-on-close>
      <ArtForm label-position="top" @submit.prevent="submitPasswordChange">
        <el-form-item label="当前密码"><el-input v-model="pwForm.current" autocomplete="current-password" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="pwForm.next" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="pwForm.confirm" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" />
      </ArtForm>
      <template #footer>
        <ArtButton :disabled="pwSaving" @click="rotating = false">取消</ArtButton>
        <ArtButton type="primary" :loading="pwSaving" @click="submitPasswordChange">确认修改</ArtButton>
      </template>
    </ArtDialog>

    <!-- Finance Enrollment Dialog -->
    <ArtDialog v-model="enrollOpen" :close-on-click-modal="false" :close-on-press-escape="!pwSaving" :show-close="!pwSaving" title="激活资金经办/复核资质" width="440px" destroy-on-close>
      <ArtForm label-position="top" @submit.prevent="submitEnroll">
        <el-form-item label="当前密码"><el-input v-model="enrollForm.current" autocomplete="current-password" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="enrollForm.next" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="enrollForm.confirm" autocomplete="new-password" type="password" show-password /></el-form-item>
        <el-form-item label="离线授权码"><el-input v-model.trim="enrollForm.code" type="password" show-password autocomplete="off" /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" />
      </ArtForm>
      <template #footer>
        <ArtButton :disabled="pwSaving" @click="enrollOpen = false">取消</ArtButton>
        <ArtButton type="primary" :loading="pwSaving" @click="submitEnroll">激活并重新登录</ArtButton>
      </template>
    </ArtDialog>

  </div>
</template>

<style scoped>
.art-shell { display: flex; width: 100%; height: 100vh; height: 100dvh; overflow: hidden; }
.art-sidebar {
  width: 240px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  background: var(--surface);
  border-right: 1px solid var(--line);
  transition: width .18s ease;
}
.art-sidebar.collapsed { width: 72px; }
.brand-row { display: flex; align-items: center; flex: none; border-bottom: 1px solid var(--line); margin-bottom: 8px; }
.close-menu { margin-right: 12px; }
.art-logo {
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
.art-menu-scroll { flex: 1; min-height: 0; }
.art-sidebar.collapsed :deep(.el-sub-menu__title) { justify-content: center; }
.art-sidebar :deep(.el-menu--inline) { padding-bottom: 2px; }
.art-sidebar :deep(.el-sub-menu__title .el-icon:not(.el-sub-menu__icon-arrow)) { flex: none; }
.art-sidebar :deep(.el-sub-menu .el-menu-item) { padding-left: 42px; }
:global(html[data-density="compact"] .art-sidebar .el-menu) { --el-menu-item-height: 38px; --el-menu-sub-item-height: 33px; }
.art-sidebar :deep(.el-menu) {
  --el-menu-item-height: 46px;
  --el-menu-sub-item-height: 40px;
  --el-menu-hover-bg-color: var(--accent-soft);
  --el-menu-text-color: var(--ink-secondary);
  --el-menu-active-color: var(--chart);
  border: 0;
  padding-bottom: 8px;
}
.art-sidebar :deep(.el-sub-menu__title) { font-weight: 600; margin: 3px 0; }
.art-sidebar :deep(.el-sub-menu.is-active > .el-sub-menu__title) { color: var(--chart); }
.art-sidebar :deep(.el-menu-item) { margin: 2px 12px; min-width: 0; border-radius: 9px; font-size: 14px; }
.art-sidebar :deep(.el-menu-item.is-active) { background: var(--accent-soft); font-weight: 600; }
.art-sidebar :deep(.el-menu-item.is-active::after) { content: ''; width: 6px; height: 6px; border-radius: 50%; background: currentColor; margin-left: auto; }
.art-sidebar :deep(.el-menu--collapse) { width: 100%; }
.art-main { display: flex; flex: 1; min-height: 0; min-width: 0; flex-direction: column; }
.user-trigger, .nav-tool { display: flex; align-items: center; gap: 10px; }
.nav-tool { min-width: 32px; min-height: 34px; justify-content: center; }
.nav-tool[aria-pressed=true] { color: var(--chart); }
.role-label { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 128px; }
.nav-tool, .user-trigger { cursor: pointer; color: var(--ink-secondary); padding: 6px; background: none; border: 0; font-size: 14px; }
.nav-tool:hover, .user-trigger:hover { color: var(--chart); }
.user-trigger { gap: 6px; padding-right: 0; min-height: 34px; }
.user-trigger :deep(.el-icon:first-child) { color: var(--chart); font-size: 18px; }
:global(html[data-density="compact"] .art-navbar), :global(html[data-density="compact"] .art-logo) { height: 52px; }
@media(max-width:900px) {
  .art-sidebar { position: fixed; inset: 0 auto 0 0; z-index: 1010; max-width: 85vw; }
  .sidebar-cover { position: fixed; inset: 0; z-index: 1009; background: rgba(8, 19, 44, .38); }
  .role-label, .user-caret { display: none; }
}
@media(max-width:400px) {
  .nav-tool { padding: 5px; }
}
</style>
