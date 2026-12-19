<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, reactive, ref, shallowRef, watch } from 'vue'
import {
  ArrowDown, Checked, DataBoard, Expand, Fold, Key, Lock, Monitor, Money, Refresh,
  Setting, Shop, SwitchButton, TrendCharts, User,
} from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { ADMIN_CONTEXT } from '../core/context'
import { readableError } from '../core/api'
import { allowed, groups, locate, toHash, type AdminLocation, type AdminRouteId, type RouteOptions } from '../core/routes'
import { createAdminSession } from '../core/session'
import { registry } from './registry'
import TagsView, { type VisitedTab } from '../components/eladmin/TagsView.vue'
import UiToast from '../ui/UiToast.vue'

const { session, api, restore, login, logout, clear, refreshIdentity, can } = createAdminSession()
const checkingSession = ref(true)
const sidebarCollapsed = ref(false)
const form = reactive({ username: '', password: '' })
const pending = ref(false)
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
  return registry.filter(r => allowed(r.access, s.permissions))
})

const menuGroups = computed(() => {
  const map = new Map(permittedRoutes.value.filter(r => r.navLabel).map(r => [r.id, r]))
  return groups.map((g, idx) => ({
    title: g.title,
    icon: groupIcons[idx] ?? Setting,
    items: permittedRoutes.value.filter(r => r.navLabel && g.pages.includes(r.id.split('.')[0] as (typeof g.pages)[number]) && map.has(r.id)),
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

const activeView = shallowRef()
let loadSeq = 0
watch(activeRoute, async route => {
  const seq = ++loadSeq
  if (!route) { activeView.value = undefined; return }
  const mod = await route.load()
  if (seq === loadSeq) activeView.value = mod.default
}, { immediate: true })

function syncFromHash() {
  const s = session.value
  if (!s || s.passwordChangeRequired) { locationState.value = null; return }
  const found = locate(window.location.hash, permittedRoutes.value)
  if (found) {
    locationState.value = found
    const meta = permittedRoutes.value.find(r => r.id === found.id)
    if (meta && !visitedTabs.value.some(t => t.id === meta.id)) {
      visitedTabs.value = [...visitedTabs.value, { id: meta.id, title: meta.navLabel ?? meta.title, affix: meta.id === 'a1.dashboard' }]
    }
    return
  }
  const first = permittedRoutes.value.find(r => r.id === 'a1.dashboard') ?? permittedRoutes.value[0]
  if (first) navigate(first.id, { replace: true })
  else locationState.value = null
}

function navigate(id: AdminRouteId, options: RouteOptions = {}) {
  const target = permittedRoutes.value.find(r => r.id === id)
  if (!target) return
  const hash = toHash(target, options)
  if (options.replace) window.history.replaceState(null, '', hash)
  else if (window.location.hash !== hash) window.location.hash = hash
  syncFromHash()
}

function closeTab(id: AdminRouteId) {
  const next = visitedTabs.value.filter(t => t.id !== id || t.affix)
  visitedTabs.value = next
  if (locationState.value?.id === id) {
    const fallback = next[next.length - 1] ?? permittedRoutes.value[0]
    if (fallback) navigate(fallback.id, { replace: true })
  }
}

function closeOtherTabs() {
  const cur = locationState.value?.id
  visitedTabs.value = visitedTabs.value.filter(t => t.affix || t.id === cur)
}

function closeAllTabs() {
  visitedTabs.value = visitedTabs.value.filter(t => t.affix)
  const first = visitedTabs.value[0] ?? permittedRoutes.value[0]
  if (first) navigate(first.id, { replace: true })
}

watch(() => session.value?.epoch, () => {
  visitedTabs.value = []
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
  if (pending.value) return
  if (!form.username.trim() || !form.password) {
    loginError.value = '请输入管理员账号和密码'
    return
  }
  pending.value = true
  loginError.value = ''
  try {
    await login(form.username.trim(), form.password)
    form.password = ''
    ElMessage.success('登录成功')
  } catch (e) {
    loginError.value = readableError(e)
  } finally {
    pending.value = false
  }
}

async function handleLogout() {
  await logout()
  visitedTabs.value = []
  ElMessage.success('已安全退出登录')
}

async function submitPasswordChange() {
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
  window.removeEventListener('hashchange', syncFromHash)
  document.removeEventListener('visibilitychange', onVisibility)
  if (timer) clearInterval(timer)
})
</script>

<template>
  <div v-if="checkingSession" class="eladmin-boot">
    <el-icon class="is-loading" :size="24" color="#409eff"><Refresh /></el-icon>
    <span>正在恢复安全会话…</span>
  </div>

  <!-- Login Screen (Clean eladmin enterprise card) -->
  <div v-else-if="!session" class="eladmin-login">
    <div class="eladmin-login-box">
      <div class="eladmin-login-title">星阁电竞 · 平台总控后台</div>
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
            @keyup.enter="handleLogin"
          />
        </el-form-item>
        <el-alert v-if="loginError" :title="loginError" type="error" :closable="false" show-icon style="margin-bottom: 14px" />
        <el-button type="primary" size="large" :loading="pending" native-type="submit" style="width: 100%">
          {{ pending ? '登录中…' : '登 录' }}
        </el-button>
      </el-form>
    </div>
  </div>

  <!-- Forced Password Rotation Screen -->
  <div v-else-if="session.passwordChangeRequired" class="eladmin-login">
    <div class="eladmin-login-box">
      <div class="eladmin-login-title">首次登录需修改初始密码</div>
      <el-form label-position="top" @submit.prevent="submitPasswordChange">
        <el-form-item label="当前密码"><el-input v-model="pwForm.current" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="pwForm.next" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="pwForm.confirm" type="password" show-password /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" style="margin-bottom: 12px" />
        <div style="display: flex; gap: 10px">
          <el-button type="primary" :loading="pwSaving" native-type="submit" style="flex: 1">确认修改</el-button>
          <el-button @click="handleLogout">退出</el-button>
        </div>
      </el-form>
    </div>
  </div>

  <!-- Main eladmin Shell -->
  <div v-else class="eladmin-shell">
    <aside class="eladmin-sidebar" :class="{ collapsed: sidebarCollapsed }">
      <div class="eladmin-logo" @click="navigate('a1.dashboard')">
        <span class="eladmin-logo-mark">SG</span>
        <span v-if="!sidebarCollapsed" class="eladmin-logo-text">平台总控后台</span>
      </div>
      <el-scrollbar class="eladmin-menu-scroll">
        <el-menu
          :default-active="activeRoute?.id ?? 'a1.dashboard'"
          :collapse="sidebarCollapsed"
          :unique-opened="false"
          background-color="#304156"
          text-color="#bfcbd9"
          active-text-color="#409eff"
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

    <div class="eladmin-main">
      <header class="eladmin-navbar">
        <div class="navbar-left">
          <span class="hamburger" @click="sidebarCollapsed = !sidebarCollapsed">
            <el-icon :size="18"><Expand v-if="sidebarCollapsed" /><Fold v-else /></el-icon>
          </span>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item v-if="activeGroupTitle">{{ activeGroupTitle }}</el-breadcrumb-item>
            <el-breadcrumb-item>{{ activeRoute?.navLabel ?? activeRoute?.title ?? '经营大盘' }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="navbar-right">
          <el-tag size="small" type="success" effect="plain">会话持久化保护中</el-tag>
          <el-dropdown trigger="click" @command="handleUserCommand">
            <span class="user-trigger" :title="'操作员 ID: ' + session.actorId">
              <el-icon><User /></el-icon>
              <span>{{ roleLabel }}</span>
              <el-icon :size="12"><ArrowDown /></el-icon>
            </span>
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
        @select="navigate"
        @close="closeTab"
        @close-others="closeOtherTabs"
        @close-all="closeAllTabs"
      />

      <main class="eladmin-content">
        <Transition name="ui-view" mode="out-in">
          <component :is="activeView" v-if="activeView" :key="`${session.epoch}-${activeRoute?.id}`" />
        </Transition>
      </main>
    </div>

    <!-- Change Password Dialog -->
    <el-dialog v-model="rotating" title="修改登录密码" width="420px" destroy-on-close>
      <el-form label-position="top" @submit.prevent="submitPasswordChange">
        <el-form-item label="当前密码"><el-input v-model="pwForm.current" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="pwForm.next" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="pwForm.confirm" type="password" show-password /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" />
      </el-form>
      <template #footer>
        <el-button @click="rotating = false">取消</el-button>
        <el-button type="primary" :loading="pwSaving" @click="submitPasswordChange">确认修改</el-button>
      </template>
    </el-dialog>

    <!-- Finance Enrollment Dialog -->
    <el-dialog v-model="enrollOpen" title="激活资金经办/复核资质" width="440px" destroy-on-close>
      <el-form label-position="top" @submit.prevent="submitEnroll">
        <el-form-item label="当前密码"><el-input v-model="enrollForm.current" type="password" show-password /></el-form-item>
        <el-form-item label="新密码（至少 12 位）"><el-input v-model="enrollForm.next" type="password" show-password /></el-form-item>
        <el-form-item label="确认新密码"><el-input v-model="enrollForm.confirm" type="password" show-password /></el-form-item>
        <el-form-item label="离线授权码"><el-input v-model.trim="enrollForm.code" /></el-form-item>
        <el-alert v-if="pwError" :title="pwError" type="error" :closable="false" />
      </el-form>
      <template #footer>
        <el-button @click="enrollOpen = false">取消</el-button>
        <el-button type="primary" :loading="pwSaving" @click="submitEnroll">激活并重新登录</el-button>
      </template>
    </el-dialog>

    <UiToast />
  </div>
</template>

<style scoped>
.eladmin-boot {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: #606266;
  background: #f0f2f5;
}
.eladmin-login {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #2d3a4b;
  padding: 20px;
}
.eladmin-login-box {
  width: 100%;
  max-width: 390px;
  background: #ffffff;
  border-radius: 6px;
  padding: 28px 28px 24px;
  box-shadow: 0 8px 28px rgba(0, 0, 0, 0.22);
}
.eladmin-login-title {
  text-align: center;
  font-size: 19px;
  font-weight: 600;
  color: #303133;
  margin-bottom: 22px;
}
.eladmin-shell {
  display: flex;
  min-height: 100vh;
  width: 100%;
}
.eladmin-sidebar {
  width: 215px;
  background: #304156;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  transition: width 0.2s ease;
}
.eladmin-sidebar.collapsed { width: 64px; }
.eladmin-logo {
  height: 50px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  background: #2b2f3a;
  color: #ffffff;
  font-weight: 600;
  font-size: 15px;
  cursor: pointer;
  user-select: none;
  flex-shrink: 0;
}
.eladmin-logo-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 4px;
  background: #409eff;
  color: #ffffff;
  font-size: 12px;
  font-weight: 700;
}
.eladmin-menu-scroll { flex: 1; }
.eladmin-sidebar :deep(.el-menu) { border-right: none; }
.eladmin-sidebar :deep(.el-sub-menu .el-menu-item) {
  background-color: #1f2d3d !important;
  min-width: 0;
}
.eladmin-sidebar :deep(.el-sub-menu .el-menu-item:hover) {
  background-color: #001528 !important;
}
.eladmin-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
}
.eladmin-navbar {
  height: 50px;
  background: #ffffff;
  border-bottom: 1px solid #e6ebf5;
  padding: 0 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
}
.navbar-left { display: flex; align-items: center; gap: 14px; }
.hamburger {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  color: #303133;
  padding: 4px;
}
.hamburger:hover { color: #409eff; }
.navbar-right { display: flex; align-items: center; gap: 14px; }
.user-trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #303133;
  cursor: pointer;
}
.user-trigger:hover { color: #409eff; }
.eladmin-content {
  flex: 1;
  padding: 16px;
  min-width: 0;
}
</style>
