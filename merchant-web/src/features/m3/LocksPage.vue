<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { formatCents } from '../../core/decimal'
import { activeLocks, usefulError } from './data'
import { lockExpiry, useLockClock } from './lockTime'
import LockForm from './LockForm.vue'

const { remaining, start, stop } = useLockClock()
const { api, can, session, navigate } = useMerchant()
const rows = ref<ReturnType<typeof activeLocks>>([])
const query=ref(''), mode=ref('')
const visible=computed(()=>rows.value.filter(row=>row.bossShortId.includes(query.value.trim())
  && (!mode.value || (mode.value==='converted' ? row.orders!=='0' : row.orders==='0'))))
const error = ref('')
const busy = ref(false)
const available = computed(() => !!session.value && can('cs.lock'))
let scope: AbortController | undefined

function cancel() { scope?.abort(); scope = undefined }
async function load() {
  cancel()
  stop()
  rows.value = []
  error.value = ''
  busy.value = false
  if (!available.value) return
  const request = new AbortController()
  scope = request
  busy.value = true
  try {
    const result = await api.get('/cs-locks/my-active', { decode: activeLocks, signal: request.signal })
    if (scope === request && !request.signal.aborted) {
      rows.value = result
      if(result.length) start()
    }
  } catch (e) {
    if (scope === request && !request.signal.aborted) error.value = usefulError(e, '无法读取当前锁客。')
  } finally { if (scope === request) busy.value = false }
}
watch(() => [session.value?.epoch, session.value?.status, can('cs.lock')] as const, load, { immediate: true, flush: 'sync' })
onBeforeUnmount(cancel)
</script>

<template>
  <section v-if="available" class="ui-page">
    <header class="ui-page-head">
      <div><h1>锁客归因</h1></div>
      <div class="ui-toolbar">
        <button v-if="can('cs.rank')" class="ui-btn" @click="navigate('m3.performance')">查看客服业绩</button>
        <button v-if="session?.status==='OFF_DUTY' && can('staff.duty')" class="ui-btn" @click="navigate('m1.home')">去上班</button>
        <button type="button" class="ui-btn" :disabled="busy" @click="load">刷新</button>
      </div>
    </header>
    <section class="ui-panel"><h2>锁定老板 · 5 小时归因</h2><LockForm @locked="query='';mode='';load()" /></section>
    <section class="ui-panel">
      <h2>我当前锁定的老板</h2>
      <p v-if="busy" class="ui-skeleton" role="status">正在读取…</p>
      <p v-else-if="error" class="ui-error" role="alert">{{ error }}</p>
      <p v-else-if="!rows.length" class="ui-empty">没有生效中的锁客</p>
      <template v-else>
      <div class="ui-toolbar">
        <input type="search" v-model="query" class="ui-input" inputmode="numeric" maxlength="8" placeholder="搜索老板短 ID" aria-label="搜索老板短 ID" autocomplete="off">
        <select v-model="mode" class="ui-input" aria-label="成交情况">
          <option value="">全部成交状态</option><option value="converted">已有成交</option><option value="pending">尚未成交</option>
        </select>
        <span class="ui-caption">匹配 {{ visible.length }} / {{ rows.length }}</span>
      </div>
      <p v-if="!visible.length" class="ui-empty">没有符合筛选条件的锁客</p>
      <div v-else class="ui-table-wrap">
        <table class="ui-table">
          <thead><tr><th>老板短 ID</th><th>剩余时间</th><th>到期时间（上海）</th><th>成交单数</th><th>归因业绩</th></tr></thead>
          <tbody><tr v-for="row in visible" :key="row.id">
            <td>{{ row.bossShortId }}</td><td><span class="ui-badge" :class="remaining(row.remainingSeconds)?'ui-badge--accent':'ui-badge--orange'">{{ remaining(row.remainingSeconds)??'临近到期，请刷新' }}</span></td>
            <td>{{ lockExpiry(row.expireAt) }}</td><td>{{ row.orders }}</td><td>¥{{ formatCents(row.netCents) }}</td>
          </tr></tbody>
        </table>
      </div>
      </template>
    </section>
  </section>
</template>
