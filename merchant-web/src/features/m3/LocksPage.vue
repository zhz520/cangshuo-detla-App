<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useMerchant } from '../../core/context'
import { formatCents } from '../../core/decimal'
import { activeLocks, usefulError } from './data'
import LockForm from './LockForm.vue'

const { api, can, session } = useMerchant()
const rows = ref<ReturnType<typeof activeLocks>>([])
const error = ref('')
const busy = ref(false)
const available = computed(() => !!session.value && can('cs.lock'))
let scope: AbortController | undefined

function cancel() { scope?.abort(); scope = undefined }
async function load() {
  cancel()
  rows.value = []
  error.value = ''
  busy.value = false
  if (!available.value) return
  const request = new AbortController()
  scope = request
  busy.value = true
  try {
    const result = await api.get('/cs-locks/my-active', { decode: activeLocks, signal: request.signal })
    if (scope === request && !request.signal.aborted) rows.value = result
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
      <button type="button" class="ui-btn" :disabled="busy" @click="load">刷新</button>
    </header>
    <section class="ui-panel"><h2>锁定老板</h2><LockForm @locked="load" /></section>
    <section class="ui-panel">
      <h2>我当前锁定的老板</h2>
      <p v-if="busy" class="ui-skeleton" role="status">正在读取…</p>
      <p v-else-if="error" class="ui-error" role="alert">{{ error }}</p>
      <p v-else-if="!rows.length" class="ui-empty">没有生效中的锁客</p>
      <div v-else class="ui-table-wrap">
        <table class="ui-table">
          <thead><tr><th>老板短 ID</th><th>到期时间</th><th>成交单数</th><th>归因业绩</th></tr></thead>
          <tbody><tr v-for="row in rows" :key="row.id">
            <td>{{ row.bossShortId }}</td><td>{{ row.expireAt }}</td><td>{{ row.orders }}</td><td>¥{{ formatCents(row.netCents) }}</td>
          </tr></tbody>
        </table>
      </div>
    </section>
  </section>
</template>
