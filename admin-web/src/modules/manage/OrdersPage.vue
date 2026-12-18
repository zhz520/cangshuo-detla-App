<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import { cents, formatCents } from '../../core/decimal.ts'
import UiDrawer from '../../ui/UiDrawer.vue'
import UiModal from '../../ui/UiModal.vue'
import { toast } from '../../ui/toast.ts'

interface OrderRow {
  orderId: string
  orderNo: string
  clubId: string
  clubName: string
  buyerShortId: string
  orderMode: string
  productTitle?: string
  totalAmountCents?: string
  vipDiscountCents?: string
  couponDiscountCents?: string
  payAmountCents: string
  refundedCents: string
  feeCents: string
  status: string
  settledStatus: string
  createdAt: string
}

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const filters = reactive({ q: '', status: '', clubId: '' })
const page = ref(1), total = ref('0'), busy = ref(false), error = ref('')
const items = shallowRef<OrderRow[]>([]), hasMore = ref(false)
const picked = ref<string[]>([])
const detail = shallowRef<OrderRow | null>(null)
const cancelIds = ref<string[]>([])
let ctrl: AbortController | undefined

const statusLabel: Record<string, string> = {
  WAIT_PAY: '待支付', CANCELLED: '已取消', WAIT_GRAB: '待接单',
  SERVING: '服务中', WAIT_CONFIRM: '待验收', COMPLETED: '已完成', REFUNDED: '已退款',
}

const cancellable = computed(() => items.value.filter(o => o.status === 'WAIT_PAY').map(o => o.orderId))
const allSelected = computed(() => cancellable.value.length > 0 && cancellable.value.every(id => picked.value.includes(id)))

function toggleAll(e: Event) {
  picked.value = (e.target as HTMLInputElement).checked ? [...cancellable.value] : []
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
    const query: Record<string, string | number> = { q: filters.q.trim(), status: filters.status, page: page.value, size: 20 }
    if (/^[1-9][0-9]{0,18}$/.test(filters.clubId.trim())) query.clubId = filters.clubId.trim()
    const res = await api.get('/ops/manage/orders', {
      query,
      decode: v => v as { items: OrderRow[]; total?: string | number; hasMore: boolean },
      signal,
    })
    if (!signal.aborted) {
      items.value = res.items; hasMore.value = res.hasMore
      total.value = res.total !== undefined ? String(res.total) : String(res.items.length)
    }
  } catch (e) { if (!signal.aborted) error.value = readableError(e) }
  finally { if (!signal.aborted) busy.value = false }
}

async function confirmCancel() {
  if (!cancelIds.value.length || busy.value) return
  busy.value = true
  try {
    const res = await api.prepareWrite('POST', '/ops/manage/orders/batch', {
      body: { orderIds: cancelIds.value, action: 'CANCEL' },
      decode: v => v as { affected: number | string },
    }).run()
    cancelIds.value = []
    toast.success(`已取消 ${res.affected} 笔待支付订单`)
    await load()
  } catch (e) { toast.error(readableError(e)) }
  finally { busy.value = false }
}

function resetFilters() {
  filters.q = ''; filters.status = ''; filters.clubId = ''; page.value = 1; void load()
}

watch(() => session.value?.epoch, () => { page.value = 1; void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <section class="ui-page">
    <header class="ui-page-head">
      <h1>订单总览</h1>
    </header>

    <div class="ui-filter-bar">
      <div class="ui-toolbar">
        <input v-model="filters.q" class="ui-input" placeholder="订单号 / 买家短 ID" maxlength="32" @keyup.enter="page = 1; load()" />
        <input v-model="filters.clubId" class="ui-input" placeholder="俱乐部 ID" maxlength="19" @keyup.enter="page = 1; load()" />
        <select v-model="filters.status" class="ui-input" @change="page = 1; load()">
          <option value="">全部状态</option>
          <option v-for="(label, key) in statusLabel" :key="key" :value="key">{{ label }}</option>
        </select>
        <button class="ui-btn ui-btn--primary" :disabled="busy" @click="page = 1; load()">查询</button>
        <button class="ui-btn" :disabled="busy" @click="resetFilters">重置</button>
      </div>
      <div v-if="superAdmin && picked.length" class="ui-toolbar">
        <span class="ui-badge ui-badge--accent">已选 {{ picked.length }}</span>
        <button class="ui-btn ui-btn--danger" :disabled="busy" @click="cancelIds = [...picked]">批量取消待支付</button>
      </div>
    </div>

    <p v-if="busy" class="ui-skeleton">加载中…</p>
    <p v-if="error" class="ui-error" role="alert">{{ error }}</p>

    <div v-if="items.length" class="ui-table-wrap">
      <table class="ui-table">
        <thead>
          <tr>
            <th v-if="superAdmin" class="od-chk"><input type="checkbox" :checked="allSelected" @change="toggleAll" aria-label="全选待支付订单" /></th>
            <th>订单号</th>
            <th>俱乐部</th>
            <th>商品</th>
            <th>买家短 ID</th>
            <th>实付</th>
            <th>状态</th>
            <th>下单时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="o in items" :key="o.orderId">
            <td v-if="superAdmin" class="od-chk">
              <input type="checkbox" :disabled="o.status !== 'WAIT_PAY'" :checked="picked.includes(o.orderId)" @change="toggleOne(o.orderId)" />
            </td>
            <td><code>{{ o.orderNo }}</code></td>
            <td>{{ o.clubName }}</td>
            <td>{{ o.productTitle || '-' }}</td>
            <td>{{ o.buyerShortId }}</td>
            <td><strong>¥{{ formatCents(cents(o.payAmountCents)) }}</strong></td>
            <td>
              <span class="ui-badge" :class="o.status === 'COMPLETED' ? 'ui-badge--ok' : o.status === 'REFUNDED' ? 'ui-badge--warn' : 'ui-badge--accent'">
                {{ statusLabel[o.status] ?? o.status }}
              </span>
            </td>
            <td>{{ o.createdAt.slice(0, 16).replace('T', ' ') }}</td>
            <td class="od-ops">
              <button class="ui-btn--link" @click="detail = o">详情</button>
              <button v-if="superAdmin && o.status === 'WAIT_PAY'" class="ui-btn--link-danger" @click="cancelIds = [o.orderId]">取消</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else-if="!busy" class="ui-empty">暂无订单记录</p>

    <div class="ui-pager">
      <span>共 {{ total }} 条</span>
      <div class="ui-toolbar">
        <button class="ui-btn" :disabled="busy || page === 1" @click="load(-1)">上一页</button>
        <span>第 {{ page }} 页</span>
        <button class="ui-btn" :disabled="busy || !hasMore" @click="load(1)">下一页</button>
      </div>
    </div>

    <UiDrawer :open="!!detail" :title="'订单详情 · ' + (detail?.orderNo ?? '')" @close="detail = null">
      <dl v-if="detail" class="od-dl">
        <div><dt>订单编号</dt><dd><code>{{ detail.orderNo }}</code></dd></div>
        <div><dt>所属俱乐部</dt><dd>{{ detail.clubName }}（ID {{ detail.clubId }}）</dd></div>
        <div><dt>商品名称</dt><dd>{{ detail.productTitle || '-' }}</dd></div>
        <div><dt>买家短 ID</dt><dd>{{ detail.buyerShortId }}</dd></div>
        <div><dt>订单状态</dt><dd>{{ statusLabel[detail.status] ?? detail.status }} · {{ detail.settledStatus }}</dd></div>
        <div><dt>订单总额</dt><dd>¥{{ formatCents(cents(detail.totalAmountCents ?? detail.payAmountCents)) }}</dd></div>
        <div><dt>会员 / 券抵扣</dt><dd>¥{{ formatCents(cents(detail.vipDiscountCents ?? '0')) }} / ¥{{ formatCents(cents(detail.couponDiscountCents ?? '0')) }}</dd></div>
        <div><dt>实付金额</dt><dd><strong>¥{{ formatCents(cents(detail.payAmountCents)) }}</strong></dd></div>
        <div><dt>已退款 / 平台服务费</dt><dd>¥{{ formatCents(cents(detail.refundedCents)) }} / ¥{{ formatCents(cents(detail.feeCents)) }}</dd></div>
        <div><dt>下单时间</dt><dd>{{ detail.createdAt.replace('T', ' ').replace('Z', ' UTC') }}</dd></div>
      </dl>
      <template #footer>
        <button class="ui-btn" @click="detail = null">关闭</button>
      </template>
    </UiDrawer>

    <UiModal
      :open="cancelIds.length > 0"
      title="取消待支付订单"
      :message="`确认取消选中的 ${cancelIds.length} 笔待支付订单？仅影响未支付订单。`"
      confirm-text="确认取消"
      danger
      :busy="busy"
      @cancel="cancelIds = []"
      @confirm="confirmCancel"
    />
  </section>
</template>

<style scoped>
.od-chk{width:40px}
.od-ops{display:flex;gap:4px;white-space:nowrap}
.od-dl{display:grid;gap:12px;margin:0}
.od-dl>div{display:grid;gap:3px;padding-bottom:10px;border-bottom:1px solid #f0f1f4}
.od-dl dt{font-size:12px;color:var(--ui-muted)}
.od-dl dd{margin:0;font-size:14px;color:var(--ui-text)}
</style>
