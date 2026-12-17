<script setup lang="ts">
import { onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import { cents, formatCents } from '../../core/decimal.ts'

interface OrderRow {
  orderId: string
  orderNo: string
  clubId: string
  clubName: string
  buyerShortId: string
  orderMode: string
  payAmountCents: string
  refundedCents: string
  feeCents: string
  status: string
  settledStatus: string
  createdAt: string
}

const { api, session, can } = useAdmin()
const filters = reactive({ q: '', status: '', clubId: '' })
const page = ref(1), busy = ref(false), error = ref('')
const items = shallowRef<OrderRow[]>([]), hasMore = ref(false)
let ctrl: AbortController | undefined

const statusLabel: Record<string, string> = {
  WAIT_PAY: '待支付', CANCELLED: '已取消', WAIT_GRAB: '待接单',
  SERVING: '服务中', WAIT_CONFIRM: '待验收', COMPLETED: '已完成', REFUNDED: '已退款',
}

async function load(delta = 0) {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  page.value = Math.max(1, page.value + delta)
  busy.value = true; error.value = ''
  try {
    if (!session.value || !can('A1.read')) return
    const query: Record<string, string | number> = { q: filters.q.trim(), status: filters.status, page: page.value, size: 20 }
    if (/^[1-9][0-9]{0,18}$/.test(filters.clubId.trim())) query.clubId = filters.clubId.trim()
    const res = await api.get('/ops/manage/orders', {
      query,
      decode: v => v as { items: OrderRow[]; hasMore: boolean },
      signal,
    })
    if (!signal.aborted) { items.value = res.items; hasMore.value = res.hasMore }
  } catch (e) { if (!signal.aborted) error.value = readableError(e) }
  finally { if (!signal.aborted) busy.value = false }
}

watch(() => session.value?.epoch, () => { page.value = 1; void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <h1>订单总览</h1>
      <div class="ui-toolbar">
        <input v-model="filters.q" class="ui-input" placeholder="订单号 / 买家短 ID" maxlength="32" @keyup.enter="page = 1; load()" />
        <input v-model="filters.clubId" class="ui-input" placeholder="俱乐部 ID" maxlength="19" @keyup.enter="page = 1; load()" />
        <select v-model="filters.status" class="ui-input" @change="page = 1; load()">
          <option value="">全部状态</option>
          <option v-for="(label, key) in statusLabel" :key="key" :value="key">{{ label }}</option>
        </select>
        <button class="ui-btn ui-btn--primary" :disabled="busy" @click="page = 1; load()">查询</button>
      </div>
    </header>

    <p v-if="busy" class="ui-skeleton">加载中…</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>

    <div v-if="items.length" class="ui-table-wrap">
      <table class="ui-table">
        <thead>
          <tr>
            <th>订单号</th>
            <th>俱乐部</th>
            <th>买家短 ID</th>
            <th>实付</th>
            <th>已退</th>
            <th>服务费</th>
            <th>状态</th>
            <th>结算</th>
            <th>下单时间</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="o in items" :key="o.orderId">
            <td><code>{{ o.orderNo }}</code></td>
            <td>{{ o.clubName }}</td>
            <td>{{ o.buyerShortId }}</td>
            <td>¥{{ formatCents(cents(o.payAmountCents)) }}</td>
            <td>¥{{ formatCents(cents(o.refundedCents)) }}</td>
            <td>¥{{ formatCents(cents(o.feeCents)) }}</td>
            <td>
              <span class="ui-badge" :class="o.status === 'COMPLETED' ? 'ui-badge--ok' : o.status === 'REFUNDED' ? 'ui-badge--warn' : 'ui-badge--accent'">
                {{ statusLabel[o.status] ?? o.status }}
              </span>
            </td>
            <td>{{ o.settledStatus }}</td>
            <td>{{ o.createdAt.slice(0, 16).replace('T', ' ') }}</td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else-if="!busy" class="ui-empty">暂无订单记录</p>

    <div class="ui-toolbar">
      <button class="ui-btn" :disabled="busy || page === 1" @click="load(-1)">上一页</button>
      <span>第 {{ page }} 页</span>
      <button class="ui-btn" :disabled="busy || !hasMore" @click="load(1)">下一页</button>
    </div>
  </section>
</template>
