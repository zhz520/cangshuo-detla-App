<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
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

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const filters = reactive({ q: '', status: '', ageStatus: '' })
const page = ref(1), total = ref('0'), busy = ref(false), error = ref('')
const items = shallowRef<UserRow[]>([]), hasMore = ref(false)
const picked = ref<string[]>([])
let ctrl: AbortController | undefined

const drawerOpen = ref(false)
const form = reactive({ userId: '', phone: '', shortId: '', password: '', status: 'ACTIVE' })
const confirmBox = ref<{ title: string; message: string; danger?: boolean; run: () => Promise<void> } | null>(null)

const statusLabel: Record<string, string> = { ACTIVE: '正常', FROZEN: '已冻结', DELETED: '已注销' }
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
    const res = await api.get('/ops/manage/users', {
      query: { q: filters.q.trim(), status: filters.status, ageStatus: filters.ageStatus, page: page.value, size: 20 },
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

function openCreate() {
  Object.assign(form, { userId: '', phone: '', shortId: '', password: '', status: 'ACTIVE' })
  drawerOpen.value = true
}

function openEdit(u: UserRow) {
  Object.assign(form, { userId: u.userId, phone: '', shortId: u.shortId, password: '', status: u.status === 'FROZEN' ? 'FROZEN' : 'ACTIVE' })
  drawerOpen.value = true
}

async function submitUser() {
  if (!superAdmin.value || busy.value) return
  const editing = !!form.userId
  if (!editing && !/^1[3-9][0-9]{9}$/.test(form.phone.trim())) { toast.error('请输入 11 位手机号'); return }
  if (form.phone.trim() && !/^1[3-9][0-9]{9}$/.test(form.phone.trim())) { toast.error('手机号格式不正确'); return }
  if (!editing && form.password.length < 8) { toast.error('初始密码至少 8 位'); return }
  if (form.password && form.password.length < 8) { toast.error('新密码至少 8 位'); return }
  if (!editing && form.shortId.trim() && !/^[0-9]{7,8}$/.test(form.shortId.trim())) { toast.error('短 ID 须为 7~8 位数字'); return }
  busy.value = true
  try {
    const body: Record<string, string> = { status: form.status }
    if (editing) body.userId = form.userId
    if (form.phone.trim()) body.phone = form.phone.trim()
    if (!editing && form.shortId.trim()) body.shortId = form.shortId.trim()
    if (form.password) body.password = form.password
    const res = await api.prepareWrite('POST', '/ops/manage/users/save', {
      body, decode: v => v as { shortId: string; created: boolean },
    }).run()
    drawerOpen.value = false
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

function askDelete(ids = picked.value) {
  if (!superAdmin.value || !ids.length) return
  confirmBox.value = {
    title: '删除用户',
    message: `确认删除已选的 ${ids.length} 位用户？无历史交易记录将彻底删除；有历史订单记录将自动注销归档；店主与在职员工受保护不会被误删。`,
    danger: true,
    run: async () => {
      const res = await api.prepareWrite('POST', '/ops/manage/users/delete', {
        body: { userIds: ids },
        decode: v => v as { deleted: number | string; archived: number | string; protected: number | string },
      }).run()
      toast.success(`删除 ${res.deleted} · 归档 ${res.archived} · 保护跳过 ${res.protected}`)
      await load()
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

watch(() => session.value?.epoch, () => { page.value = 1; void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <h1>用户管理</h1>
      <button v-if="superAdmin" class="ui-btn ui-btn--primary" :disabled="busy" @click="openCreate">+ 新增用户</button>
    </header>

    <div class="ui-filter-bar">
      <div class="ui-toolbar">
        <input v-model="filters.q" class="ui-input" placeholder="手机号 / 短 ID / 用户 ID" inputmode="numeric" maxlength="19" @keyup.enter="page = 1; load()" />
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
      </div>
      <div v-if="superAdmin && picked.length" class="ui-toolbar">
        <span class="ui-badge ui-badge--accent">已选 {{ picked.length }}</span>
        <button class="ui-btn" :disabled="busy" @click="askBatch('FREEZE')">批量冻结</button>
        <button class="ui-btn" :disabled="busy" @click="askBatch('UNFREEZE')">批量解冻</button>
        <button class="ui-btn" :disabled="busy" @click="askBatch('REVOKE_SESSIONS')">踢下线</button>
        <button class="ui-btn ui-btn--danger" :disabled="busy" @click="askDelete()">批量删除</button>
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
              <button v-if="u.status !== 'DELETED'" class="ui-btn--link" :disabled="busy" @click="openEdit(u)">编辑</button>
              <button v-if="u.status === 'ACTIVE'" class="ui-btn--link" :disabled="busy" @click="askBatch('FREEZE', [u.userId])">冻结</button>
              <button v-else-if="u.status === 'FROZEN'" class="ui-btn--link" :disabled="busy" @click="askBatch('UNFREEZE', [u.userId])">解冻</button>
              <button v-if="u.status !== 'DELETED'" class="ui-btn--link-danger" :disabled="busy" @click="askDelete([u.userId])">删除</button>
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

    <UiDrawer :open="drawerOpen" :title="form.userId ? '编辑用户 · ' + form.shortId : '新增用户'" @close="drawerOpen = false">
      <form id="user-form" class="um-form" @submit.prevent="submitUser">
        <label class="um-field">
          <span>{{ form.userId ? '新手机号（留空不修改）' : '手机号 *' }}</span>
          <input v-model.trim="form.phone" class="ui-input" inputmode="numeric" maxlength="11" :required="!form.userId" placeholder="11 位中国大陆手机号" />
        </label>
        <label v-if="!form.userId" class="um-field">
          <span>用户短 ID（留空自动生成）</span>
          <input v-model.trim="form.shortId" class="ui-input" inputmode="numeric" maxlength="8" placeholder="7~8 位数字" />
        </label>
        <label class="um-field">
          <span>{{ form.userId ? '重置密码（留空不修改）' : '初始密码 *' }}</span>
          <input v-model="form.password" type="password" class="ui-input" autocomplete="new-password" :required="!form.userId" minlength="8" maxlength="72" placeholder="至少 8 位字符" />
        </label>
        <label class="um-field">
          <span>账号状态</span>
          <select v-model="form.status" class="ui-input">
            <option value="ACTIVE">正常</option>
            <option value="FROZEN">已冻结</option>
          </select>
        </label>
      </form>
      <template #footer>
        <button type="button" class="ui-btn" :disabled="busy" @click="drawerOpen = false">取消</button>
        <button type="submit" form="user-form" class="ui-btn ui-btn--primary" :disabled="busy">{{ busy ? '保存中…' : '保存' }}</button>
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
