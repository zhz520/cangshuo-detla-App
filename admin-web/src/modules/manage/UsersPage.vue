<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { mainlandPhone, readableError } from '../../core/api.ts'
import { isOrdinaryStatus, combinesStatusAndReset } from './accountEdit.ts'
import UiDrawer from '../../ui/UiDrawer.vue'
import UiModal from '../../ui/UiModal.vue'
import { toast } from '../../ui/toast.ts'

interface UserRow {
  userId: string
  shortId: string
  phone: string
  status: string
  ageStatus: string
  lastClubId: string
  clubCount: string
  activeSessions: string
  oauthProviders: string
  createdAt: string
}

const { api, session, can, navigate } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const filters = reactive({ q: '', status: '', ageStatus: '' })
const page = ref(1), total = ref('0'), busy = ref(false), error = ref('')
const items = shallowRef<UserRow[]>([]), hasMore = ref(false)
const picked = ref<string[]>([])
let ctrl: AbortController | undefined

const drawerOpen = ref(false)
const form = reactive({ userId: '', phone: '', shortId: '', password: '', currentPassword: '', status: 'ACTIVE', originalStatus: 'ACTIVE' })
const combinedChange = computed(() => combinesStatusAndReset(!!form.userId, form.originalStatus, form.status, !!form.password))
const canPhoneLookup = computed(() => superAdmin.value && can('A3-B.read') && can('A3-B.write'))
const showClosureLink = ref(false)
const confirmBox = ref<{ title: string; message: string; danger?: boolean; run: () => Promise<void> } | null>(null)

const statusLabel: Record<string, string> = { ACTIVE: '正常', FROZEN: '已冻结', PLAT_PAUSED: '平台限制', PLAT_BANNED: '平台封禁', DELETED: '已注销' }
const ageLabel: Record<string, string> = { UNKNOWN: '未认证', MINOR: '未成年', ADULT_VERIFIED: '已成年' }

const selectable = computed(() => items.value.filter(u => u.status !== 'DELETED').map(u => u.userId))
const allSelected = computed(() => selectable.value.length > 0 && selectable.value.every(id => picked.value.includes(id)))

function toggleAll(e: Event) {
  picked.value = (e.target as HTMLInputElement).checked ? [...selectable.value] : []
}
function toggleOne(id: string) {
  picked.value = picked.value.includes(id) ? picked.value.filter(x => x !== id) : [...picked.value, id]
}

async function load(delta = 0) {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  page.value = Math.max(1, page.value + delta)
  picked.value = []; busy.value = true; error.value = ''
  try {
    if (!session.value || !can('A1.read')) return
    const q = filters.q.trim()
    if (mainlandPhone.test(q)) {
      filters.q = ''; items.value = []; hasMore.value = false; total.value = '0'
      error.value = canPhoneLookup.value ? '本页仅查询短 ID 或用户 ID。查手机号请使用安全查询。' : '本页仅查询短 ID 或用户 ID。'
      return
    }
    const res = await api.get('/ops/manage/users', {
      query: { q, status: filters.status, ageStatus: filters.ageStatus, page: page.value, size: 20 },
      decode: v => v as { items: UserRow[]; total?: string | number; hasMore: boolean },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items; hasMore.value = res.hasMore
      total.value = res.total !== undefined ? String(res.total) : String(res.items.length)
    }
  } catch (e) { if (!signal.aborted) error.value = readableError(e) }
  finally { if (!signal.aborted) busy.value = false }
}

function resetFilters() {
  filters.q = ''; filters.status = ''; filters.ageStatus = ''; page.value = 1; void load()
}

function clearDrawer() {
  drawerOpen.value = false
  Object.assign(form, { userId: '', phone: '', shortId: '', password: '', currentPassword: '', status: 'ACTIVE', originalStatus: 'ACTIVE' })
}
function closeDrawer() {
  if (!busy.value) clearDrawer()
}
function openCreate() {
  clearDrawer()
  drawerOpen.value = true
}

function openEdit(u: UserRow) {
  if (!isOrdinaryStatus(u.status)) return
  clearDrawer()
  Object.assign(form, { userId: u.userId, shortId: u.shortId, status: u.status, originalStatus: u.status })
  drawerOpen.value = true
}

async function submitUser() {
  if (!superAdmin.value || busy.value) return
  if (combinedChange.value) { toast.error('请分别提交状态修改和密码重置。'); return }
  const editing = !!form.userId
  if (!editing && !mainlandPhone.test(form.phone.trim())) { toast.error('请输入 11 位手机号'); return }
  const bytes = new TextEncoder().encode(form.password).length
  const protectedChange = !editing || bytes > 0
  if (protectedChange && (bytes < 8 || bytes > 72)) { toast.error('目标账号密码须为 8–72 字节'); return }
  if (protectedChange && !form.currentPassword) { toast.error('请输入当前管理员密码以确认'); return }
  if (!editing && form.shortId.trim() && !/^[0-9]{7,8}$/.test(form.shortId.trim())) { toast.error('短 ID 须为 7~8 位数字'); return }
  busy.value = true
  const currentPassword = protectedChange ? form.currentPassword : undefined
  try {
    const body: Record<string, string> = { status: form.status }
    if (editing) body.userId = form.userId
    else {
      body.phone = form.phone.trim()
      if (form.shortId.trim()) body.shortId = form.shortId.trim()
    }
    if (form.password) body.password = form.password
    form.password = ''; form.currentPassword = ''
    const res = await api.prepareWrite('POST', '/ops/manage/users/save', {
      body, decode: v => v as { shortId: string; created: boolean },
    }).run(undefined, currentPassword)
    clearDrawer()
    toast.success(res.created ? `已新增用户（短 ID ${res.shortId}）` : '用户信息已更新')
    await load()
  } catch (e) { toast.error(readableError(e)) }
  finally { busy.value = false }
}

function askBatch(action: 'FREEZE' | 'UNFREEZE' | 'REVOKE_SESSIONS', ids = picked.value) {
  if (!superAdmin.value || !ids.length) return
  const labels = { FREEZE: '冻结账号', UNFREEZE: '解冻账号', REVOKE_SESSIONS: '踢下线' }
  confirmBox.value = {
    title: labels[action],
    message: `确认对已选的 ${ids.length} 位用户执行「${labels[action]}」？`,
    danger: action === 'FREEZE',
    run: async () => {
      const res = await api.prepareWrite('POST', '/ops/manage/users/batch', {
        body: { userIds: ids, action }, decode: v => v as { affected: number | string },
      }).run()
      toast.success(`已完成，生效 ${res.affected} 条`)
      await load()
    },
  }
}

function askClosure(ids = picked.value) {
  if (!superAdmin.value || !ids.length) return
  const selected = [...ids]
  confirmBox.value = {
    title: '核查注销资格',
    message: '仅检查已选的 ' + selected.length + ' 位用户，不会修改账号或删除数据。注销仍须在账号注销流程中处理。',
    run: async () => {
      const res = await api.prepareWrite('POST', '/ops/manage/users/delete', {
        body: { userIds: selected },
        decode: v => v as { closureRequired: number | string; alreadyClosed: number | string; protected: number | string; missing: number | string },
      }).run()
      showClosureLink.value = Number(res.closureRequired) > 0
      toast.success('需走注销流程 ' + res.closureRequired + ' · 已关闭 ' + res.alreadyClosed + ' · 受保护 ' + res.protected + ' · 未找到 ' + res.missing)
    },
  }
}

async function runConfirm() {
  if (!confirmBox.value || busy.value) return
  const work = confirmBox.value.run
  busy.value = true
  try { await work(); confirmBox.value = null }
  catch (e) { toast.error(readableError(e)) }
  finally { busy.value = false }
}

watch(() => session.value?.epoch, () => {
  clearDrawer(); confirmBox.value = null; showClosureLink.value = false
  items.value = []; page.value = 1; void load()
}, { immediate: true })
onBeforeUnmount(() => { ctrl?.abort(); clearDrawer(); confirmBox.value = null })
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <h1>用户管理</h1>
      <button v-if="superAdmin" class="ui-btn ui-btn--primary" :disabled="busy" @click="openCreate">+ 新增用户</button>
    </header>

    <div class="ui-filter-bar">
      <div class="ui-toolbar">
        <input v-model="filters.q" class="ui-input" placeholder="短 ID / 用户 ID" inputmode="numeric" maxlength="19" @keyup.enter="page = 1; load()" />
        <select v-model="filters.status" class="ui-input" @change="page = 1; load()">
          <option value="">全部状态</option>
          <option value="ACTIVE">正常</option>
          <option value="FROZEN">已冻结</option>
          <option value="DELETED">已注销</option>
        </select>
        <select v-model="filters.ageStatus" class="ui-input" @change="page = 1; load()">
          <option value="">全部实名</option>
          <option value="ADULT_VERIFIED">已成年</option>
          <option value="UNKNOWN">未认证</option>
          <option value="MINOR">未成年</option>
        </select>
        <button class="ui-btn ui-btn--primary" :disabled="busy" @click="page = 1; load()">查询</button>
        <button class="ui-btn" :disabled="busy" @click="resetFilters">重置</button>
        <button v-if="canPhoneLookup" class="ui-btn" :disabled="busy" @click="navigate('a3b.storefront', { query: { mode: 'users' } })">手机号安全查询</button>
        <button v-if="showClosureLink && can('A11.read')" class="ui-btn" :disabled="busy" @click="navigate('a11.closures')">前往账号注销</button>
      </div>
      <div v-if="superAdmin && picked.length" class="ui-toolbar">
        <span class="ui-badge ui-badge--accent">已选 {{ picked.length }}</span>
        <button class="ui-btn" :disabled="busy" @click="askBatch('FREEZE')">批量冻结</button>
        <button class="ui-btn" :disabled="busy" @click="askBatch('UNFREEZE')">批量解冻</button>
        <button class="ui-btn" :disabled="busy" @click="askBatch('REVOKE_SESSIONS')">踢下线</button>
        <button class="ui-btn" :disabled="busy" @click="askClosure()">批量核查注销资格</button>
      </div>
    </div>

    <p v-if="busy" class="ui-skeleton">加载中…</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>

    <div v-if="items.length" class="ui-table-wrap">
      <table class="ui-table">
        <thead>
          <tr>
            <th v-if="superAdmin" class="um-chk"><input type="checkbox" :checked="allSelected" @change="toggleAll" aria-label="全选" /></th>
            <th>手机号</th>
            <th>短 ID</th>
            <th>状态</th>
            <th>实名</th>
            <th>加店</th>
            <th>在线</th>
            <th>三方</th>
            <th>注册时间</th>
            <th v-if="superAdmin">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="u in items" :key="u.userId">
            <td v-if="superAdmin" class="um-chk">
              <input type="checkbox" :disabled="u.status === 'DELETED'" :checked="picked.includes(u.userId)" @change="toggleOne(u.userId)" :aria-label="'选择 ' + u.shortId" />
            </td>
            <td><strong>{{ u.phone || '未绑定' }}</strong></td>
            <td><code>{{ u.shortId }}</code></td>
            <td>
              <span class="ui-badge" :class="u.status === 'ACTIVE' ? 'ui-badge--ok' : u.status === 'FROZEN' ? 'ui-badge--warn' : ''">
                {{ statusLabel[u.status] ?? u.status }}
              </span>
            </td>
            <td>{{ ageLabel[u.ageStatus] ?? u.ageStatus }}</td>
            <td>{{ u.clubCount }}</td>
            <td>{{ u.activeSessions }}</td>
            <td>{{ u.oauthProviders || '-' }}</td>
            <td>{{ u.createdAt.slice(0, 16).replace('T', ' ') }}</td>
            <td v-if="superAdmin" class="um-ops">
              <button v-if="isOrdinaryStatus(u.status)" class="ui-btn--link" :disabled="busy" @click="openEdit(u)">编辑</button>
              <span v-else-if="u.status === 'PLAT_PAUSED' || u.status === 'PLAT_BANNED'" class="ui-muted">由平台风控处理</span>
              <button v-if="u.status === 'ACTIVE'" class="ui-btn--link" :disabled="busy" @click="askBatch('FREEZE', [u.userId])">冻结</button>
              <button v-else-if="u.status === 'FROZEN'" class="ui-btn--link" :disabled="busy" @click="askBatch('UNFREEZE', [u.userId])">解冻</button>
              <button v-if="u.status !== 'DELETED'" class="ui-btn--link" :disabled="busy" @click="askClosure([u.userId])">核查注销资格</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else-if="!busy" class="ui-empty">暂无匹配用户</p>

    <div class="ui-pager">
      <span>共 {{ total }} 条</span>
      <div class="ui-toolbar">
        <button class="ui-btn" :disabled="busy || page === 1" @click="load(-1)">上一页</button>
        <span>第 {{ page }} 页</span>
        <button class="ui-btn" :disabled="busy || !hasMore" @click="load(1)">下一页</button>
      </div>
    </div>

    <UiDrawer :open="drawerOpen" :title="form.userId ? '编辑用户 · ' + form.shortId : '新增用户'" @close="closeDrawer">
      <form id="user-form" class="um-form" @submit.prevent="submitUser">
        <label v-if="!form.userId" class="um-field">
          <span>手机号 *</span>
          <input v-model.trim="form.phone" class="ui-input" inputmode="numeric" maxlength="11" autocomplete="off" required placeholder="11 位中国大陆手机号" />
        </label>
        <label v-if="!form.userId" class="um-field">
          <span>用户短 ID（留空自动生成）</span>
          <input v-model.trim="form.shortId" class="ui-input" inputmode="numeric" maxlength="8" placeholder="7~8 位数字" />
        </label>
        <label class="um-field">
          <span>{{ form.userId ? '重置密码（留空不修改）' : '初始密码 *' }}</span>
          <input v-model="form.password" type="password" class="ui-input" autocomplete="new-password" :required="!form.userId" minlength="8" maxlength="72" placeholder="至少 8 位字符" />
        </label>
        <label v-if="!form.userId || form.password" class="um-field">
          <span>当前管理员密码 *</span>
          <input v-model="form.currentPassword" type="password" class="ui-input" autocomplete="current-password" maxlength="72" required />
        </label>
        <label class="um-field">
          <span>账号状态</span>
          <select v-model="form.status" class="ui-input">
            <option value="ACTIVE">正常</option>
            <option value="FROZEN">已冻结</option>
          </select>
        </label>
        <p v-if="combinedChange" class="ui-error" role="alert">请分别提交状态修改和密码重置。恢复原状态或清空新密码后再保存。</p>
      </form>
      <template #footer>
        <button type="button" class="ui-btn" :disabled="busy" @click="closeDrawer">取消</button>
        <button type="submit" form="user-form" class="ui-btn ui-btn--primary" :disabled="busy || combinedChange">{{ busy ? '保存中…' : '保存' }}</button>
      </template>
    </UiDrawer>

    <UiModal
      :open="!!confirmBox"
      :title="confirmBox?.title ?? ''"
      :message="confirmBox?.message ?? ''"
      :danger="confirmBox?.danger"
      :busy="busy"
      @cancel="confirmBox = null"
      @confirm="runConfirm"
    />
  </section>
</template>

<style scoped>
.um-chk{width:40px}
.um-ops{display:flex;gap:4px;align-items:center;white-space:nowrap}
.um-form{display:grid;gap:14px}
.um-field{display:grid;gap:6px;font-size:13px;color:var(--ui-text-secondary)}
.um-field .ui-input{width:100%}
</style>
