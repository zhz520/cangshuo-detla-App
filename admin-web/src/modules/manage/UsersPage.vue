<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'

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
const page = ref(1), busy = ref(false), error = ref(''), notice = ref('')
const items = shallowRef<UserRow[]>([]), hasMore = ref(false)
const picked = ref<string[]>([])
let ctrl: AbortController | undefined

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
      decode: v => v as { items: UserRow[]; hasMore: boolean },
      signal,
    })
    if (!signal.aborted) { items.value = res.items; hasMore.value = res.hasMore }
  } catch (e) { if (!signal.aborted) error.value = readableError(e) }
  finally { if (!signal.aborted) busy.value = false }
}

async function batch(action: 'FREEZE' | 'UNFREEZE' | 'REVOKE_SESSIONS' | 'SET_AGE_STATUS', ids = picked.value, ageStatus?: string) {
  if (!superAdmin.value || !ids.length || busy.value) return
  busy.value = true; error.value = ''; notice.value = ''
  try {
    const task = api.prepareWrite('POST', '/ops/manage/users/batch', {
      body: { userIds: ids, action, ...(ageStatus ? { ageStatus } : {}) },
      decode: v => v as { affected: number | string },
    })
    const res = await task.run()
    notice.value = `已完成操作，生效 ${res.affected} 条。`
    await load()
  } catch (e) { error.value = readableError(e) }
  finally { busy.value = false }
}

watch(() => session.value?.epoch, () => { page.value = 1; void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <h1>用户管理</h1>
      <div class="ui-toolbar">
        <input v-model="filters.q" class="ui-input" placeholder="短 ID / 用户 ID" maxlength="32" @keyup.enter="page = 1; load()" />
        <select v-model="filters.status" class="ui-input" @change="page = 1; load()">
          <option value="">全部状态</option>
          <option value="ACTIVE">正常</option>
          <option value="FROZEN">已冻结</option>
          <option value="DELETED">已注销</option>
        </select>
        <select v-model="filters.ageStatus" class="ui-input" @change="page = 1; load()">
          <option value="">全部年龄</option>
          <option value="ADULT_VERIFIED">已成年</option>
          <option value="UNKNOWN">未认证</option>
          <option value="MINOR">未成年</option>
        </select>
        <button class="ui-btn ui-btn--primary" :disabled="busy" @click="page = 1; load()">查询</button>
      </div>
    </header>

    <div v-if="superAdmin && picked.length" class="ui-panel um-batch">
      <span class="ui-badge ui-badge--accent">已选 {{ picked.length }} 人</span>
      <div class="ui-toolbar">
        <button class="ui-btn ui-btn--danger" :disabled="busy" @click="batch('FREEZE')">批量冻结</button>
        <button class="ui-btn" :disabled="busy" @click="batch('UNFREEZE')">批量解冻</button>
        <button class="ui-btn" :disabled="busy" @click="batch('REVOKE_SESSIONS')">批量踢下线</button>
        <button class="ui-btn" :disabled="busy" @click="batch('SET_AGE_STATUS', picked, 'ADULT_VERIFIED')">设为已成年</button>
        <button class="ui-btn ui-btn--quiet" :disabled="busy" @click="picked = []">清空</button>
      </div>
    </div>

    <p v-if="busy" class="ui-skeleton">加载中…</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>
    <p v-if="notice" class="ui-status" role="status">{{ notice }}</p>

    <div v-if="items.length" class="ui-table-wrap">
      <table class="ui-table">
        <thead>
          <tr>
            <th v-if="superAdmin" class="um-chk"><input type="checkbox" :checked="allSelected" @change="toggleAll" aria-label="全选" /></th>
            <th>短 ID</th>
            <th>手机</th>
            <th>状态</th>
            <th>实名</th>
            <th>已加店</th>
            <th>在线会话</th>
            <th>第三方</th>
            <th>注册时间</th>
            <th v-if="superAdmin">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="u in items" :key="u.userId">
            <td v-if="superAdmin" class="um-chk">
              <input type="checkbox" :disabled="u.status === 'DELETED'" :checked="picked.includes(u.userId)" @change="toggleOne(u.userId)" :aria-label="'选择 ' + u.shortId" />
            </td>
            <td><strong>{{ u.shortId }}</strong></td>
            <td>{{ u.phone || '-' }}</td>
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
            <td v-if="superAdmin" class="ui-toolbar">
              <button v-if="u.status === 'ACTIVE'" class="ui-btn ui-btn--danger" :disabled="busy" @click="batch('FREEZE', [u.userId])">冻结</button>
              <button v-else-if="u.status === 'FROZEN'" class="ui-btn" :disabled="busy" @click="batch('UNFREEZE', [u.userId])">解冻</button>
              <button v-if="u.status !== 'DELETED' && Number(u.activeSessions) > 0" class="ui-btn ui-btn--quiet" :disabled="busy" @click="batch('REVOKE_SESSIONS', [u.userId])">踢下线</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else-if="!busy" class="ui-empty">暂无匹配用户</p>

    <div class="ui-toolbar">
      <button class="ui-btn" :disabled="busy || page === 1" @click="load(-1)">上一页</button>
      <span>第 {{ page }} 页</span>
      <button class="ui-btn" :disabled="busy || !hasMore" @click="load(1)">下一页</button>
    </div>
  </section>
</template>

<style scoped>
.um-batch{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap;padding:12px 18px}
.um-chk{width:42px}
</style>
