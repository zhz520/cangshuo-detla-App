<script setup lang="ts">
import ArtAction from '../../components/art/ArtAction.vue'
import ArtButton from '../../components/art/ArtButton.vue'
import ArtCard from '../../components/art/ArtCard.vue'
import ArtDrawer from '../../components/art/ArtDrawer.vue'
import ArtLoading from '../../components/art/ArtLoading.vue'
import ArtSearchBar from '../../components/art/ArtSearchBar.vue'
import ArtTable from '../../components/art/ArtTable.vue'
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search, View } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import { moneyText } from '../../core/decimal.ts'
import ArtTableHeader from '../../components/art/ArtTableHeader.vue'

interface ClubOpt { clubId: string; clubName: string }
interface OrderRow {
  orderId: string; orderNo: string; clubId: string; clubName: string; buyerShortId: string
  orderMode: string; productTitle?: string; payAmountCents: string; refundedCents: string; feeCents: string
  status: string; settledStatus: string; createdAt: string; isDemo?: boolean | number
}
interface OrderDetailRes {
  order: Record<string, unknown>; isDemo: boolean
  players?: Array<{ stageNickname: string; state: string }>
  refunds?: Array<{ refundId: string; amountCents: string | number; status: string }>
  complaints?: Array<{ complaintId: string; reason: string; status: string }>
  notes?: Array<{ noteId: string; tag: string; content: string; actor: string; createdAt: string }>
}

const optionalColumns = ['商品', '买家短 ID', '下单时间']
const tableSize = ref<'default'|'small'|'large'>('default')
const tableStripe = ref(true)
const tableBorder = ref(false)
const tableFullscreen = ref(false)
const visible = ref([...optionalColumns])
const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const showSearch = ref(true)
const loading = ref(false)
const listError = ref('')
const table = ref<{ clearSelection(): void }>()
const clubs = shallowRef<ClubOpt[]>([])
const filters = reactive({ q: '', status: '', clubId: '', source: 'ALL' })
const page = ref(1), size = ref(20), total = ref(0)
const items = shallowRef<OrderRow[]>([])
const picked = ref<OrderRow[]>([])

const detailOpen = ref(false)
const detailLoading = ref(false)
const detailRow = shallowRef<OrderRow | null>(null)
const detail = shallowRef<OrderDetailRes | null>(null)
const noteForm = reactive({ tag: 'REMARK', content: '' })
const noteSaving = ref(false)
const cancelling = ref(false)
const detailError = ref('')
const noteLabels: Record<string, string> = { REMARK: '普通备注', ESCALATE: '升级督办', DISPUTE: '争议标记', RESOLVED: '已解决' }
let detailCtrl: AbortController | undefined
let ctrl: AbortController | undefined

function cancellable(row: OrderRow) {
  return row.status === 'WAIT_PAY' && (Number(row.isDemo) === 0 || (Number(row.isDemo) === 1 && row.clubId === '1'))
}
const cancelSource = computed(() => {
  const rows = picked.value
  if (!rows.length || !rows.every(cancellable)) return
  if (rows.every(r => Number(r.isDemo) === 0)) return 'CANCEL'
  if (rows.every(r => Number(r.isDemo) === 1)) return 'CANCEL_DEMO'
})

const statusLabel: Record<string, string> = {
  WAIT_PAY: '待支付', CANCELLED: '已取消', WAIT_GRAB: '待接单', WAIT_ACCEPT: '待接单',
  SERVING: '服务中', WAIT_CONFIRM: '待验收', COMPLETED: '已完成', REFUNDED: '已退款',
}

async function loadClubs() {
  if (!session.value) return
  try {
    const res = await api.get('/ops/manage/clubs', { query: { page: 1, size: 100 }, decode: v => v as { items: ClubOpt[] } })
    clubs.value = res.items.map(c => ({ clubId: String(c.clubId), clubName: c.clubName }))
  } catch { /* ignore */ }
}

async function load() {
  ctrl?.abort(); ctrl = new AbortController()
  const signal = ctrl.signal
  loading.value = true; picked.value = []
  listError.value = ''
  items.value = []
  try {
    if (!session.value || !can('A1.read')) return
    if (!/^[0-9A-Za-z_-]{0,32}$/.test(filters.q.trim())) {
      listError.value = '请输入有效的订单号或买家短 ID'
      return
    }
    const query: Record<string, string | number> = {
      q: filters.q.trim(), status: filters.status, source: filters.source, page: page.value, size: size.value,
    }
    if (filters.clubId) query.clubId = filters.clubId
    const res = await api.get('/ops/manage/orders', {
      query, decode: v => v as { items: OrderRow[]; total?: string | number }, signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(o => ({ ...o, orderId: String(o.orderId), clubId: String(o.clubId) }))
      total.value = Number(res.total ?? res.items.length)
    }
  } catch (e) {
    if (!signal.aborted) listError.value = readableError(e)
  } finally { if (!signal.aborted) loading.value = false }
}

function resetFilters() {
  Object.assign(filters, { q: '', status: '', clubId: '', source: 'ALL' })
  page.value = 1; void load()
}

async function openDetail(row: OrderRow) {
  if (!can('A1.read')) return
  detailCtrl?.abort()
  const signal = (detailCtrl = new AbortController()).signal
  detailRow.value = row; detailOpen.value = true; detailLoading.value = true; detail.value = null
  detailError.value = ''
  Object.assign(noteForm, { tag: 'REMARK', content: '' })
  try {
    const data = await api.get('/ops/manage/orders/detail', {
      query: { clubId: row.clubId, orderId: row.orderId, isDemo: Number(row.isDemo) ? '1' : '0' },
      decode: v => v as OrderDetailRes, signal,
    })
    if (signal.aborted) return
    const order = data.order
    if (!order || (order.clubId != null && String(order.clubId) !== row.clubId) ||
        (order.orderId != null && String(order.orderId) !== row.orderId) ||
        (data.isDemo != null && Number(data.isDemo) !== Number(row.isDemo))) throw new TypeError()
    detail.value = data
  } catch (e) { if (!signal.aborted) detailError.value = readableError(e) }
  finally { if (!signal.aborted) detailLoading.value = false }
}

watch(detailOpen, open => {
  if (open) return
  detailCtrl?.abort()
  detailRow.value = null
  detail.value = null
  noteForm.content = ''
})

async function addNote() {
  const row = detailRow.value
  const request = detailCtrl
  if (!superAdmin.value || !can('A1.read') || !row || !detail.value || !noteForm.content.trim() || noteSaving.value) return
  noteSaving.value = true
  try {
    await api.prepareWrite('POST', '/ops/manage/orders/note', {
      body: {
        clubId: row.clubId, orderId: row.orderId,
        isDemo: Boolean(Number(row.isDemo)), tag: noteForm.tag, content: noteForm.content.trim(),
      },
      decode: v => v,
    }).run()
    ElMessage.success('备注已登记')
    if (request === detailCtrl && detailOpen.value && detailRow.value === row) await openDetail(row)
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { noteSaving.value = false }
}

async function batchAction(action: 'CANCEL' | 'CANCEL_DEMO', rows = picked.value) {
  if (!superAdmin.value || !can('A1.read') || !rows.length || cancelling.value || loading.value) return
  const epoch = session.value?.epoch
  const list = ctrl
  const official = action === 'CANCEL_DEMO'
  if (!rows.every(r => cancellable(r) && Number(r.isDemo) === (official ? 1 : 0))) {
    ElMessage.warning('请只选择同一种来源的待支付订单。已支付或不满足条件的订单不会被取消。'); return
  }
  const ids = rows.map(r => r.orderId)
  const labels = { CANCEL: '取消待支付真实订单', CANCEL_DEMO: '取消待支付官方体验单' }
  cancelling.value = true
  try {
    const target = rows.length === 1 ? rows[0]!.orderNo : ids.length + ' 笔订单'
    await ElMessageBox.confirm(`确认对 ${target} 执行「${labels[action]}」？`, labels[action], { type: 'warning' })
    if (list !== ctrl || list?.signal.aborted || epoch !== session.value?.epoch || !superAdmin.value) return
    const res = await api.prepareWrite('POST', '/ops/manage/orders/batch', {
      body: { orderIds: ids, action },
      decode: v => v as { affected: number | string },
    }).run()
    ElMessage.success(`已完成，生效 ${res.affected} 笔`)
    await load()
  } catch (e) { if (e !== 'cancel' && e !== 'close') ElMessage.error(readableError(e)) }
  finally { cancelling.value = false }
}

watch(() => session.value?.epoch, () => { detailOpen.value = false; page.value = 1; void loadClubs(); void load() }, { immediate: true })
onBeforeUnmount(() => { ctrl?.abort(); detailCtrl?.abort() })
</script>

<template>
  <div class="art-page">
    <ArtSearchBar v-if="showSearch" class="art-search-card">
      <el-radio-group v-model="filters.source" @change="page = 1; load()">
        <el-radio-button value="ALL">全部订单</el-radio-button>
        <el-radio-button value="REAL">私域真实单</el-radio-button>
        <el-radio-button value="DEMO">官方体验单</el-radio-button>
      </el-radio-group>
      <el-input v-model="filters.q" autocomplete="off" @clear="page = 1; load()" placeholder="订单号 / 买家短 ID" clearable maxlength="32" style="width:190px" @keyup.enter="page = 1; load()" />
      <el-select v-model="filters.clubId" filterable placeholder="全部俱乐部" clearable style="width:170px" @change="page = 1; load()">
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <template #more>
        <el-select v-model="filters.status" placeholder="订单状态" clearable style="width:120px" @change="page = 1; load()">
        <el-option v-for="(label, key) in statusLabel" :key="key" :label="label" :value="key" />
      </el-select>
      </template>
      <template #actions>
        <ArtButton type="primary" :icon="Search" @click="page = 1; load()">搜索</ArtButton>
      <ArtButton :icon="Refresh" @click="resetFilters">重置</ArtButton>
      </template>
    </ArtSearchBar>

    <ArtCard as="div" class="art-table-card" :class="{ 'art-table-fullscreen': tableFullscreen }">
      <ArtTableHeader
        v-model:table-size="tableSize" v-model:visible="visible" :optional-columns="optionalColumns"
        v-model:stripe="tableStripe" v-model:border="tableBorder" v-model:fullscreen="tableFullscreen"
        title="订单列表"
        :error="listError"
        @clear-selection="table?.clearSelection()"
        :show-add="false"
        :selected-count="picked.length"
        :loading="loading"
        :show-search="showSearch"
        @refresh="load()"
        @toggle-search="showSearch = !showSearch"
      >
        <template #left>
          <template v-if="superAdmin && picked.length">
            <ArtButton v-if="cancelSource === 'CANCEL'" size="small" type="danger" :loading="cancelling" plain @click="batchAction('CANCEL')">取消待支付真实单</ArtButton>
            <ArtButton v-else-if="cancelSource === 'CANCEL_DEMO'" size="small" type="warning" :loading="cancelling" plain @click="batchAction('CANCEL_DEMO')">取消待支付体验单</ArtButton>
            <span v-else class="ui-muted">真实单与体验单请分开选择</span>
          </template>
        </template>
      </ArtTableHeader>

      <ArtTable ref="table" :size="tableSize" :loading="loading" :data="items" :stripe="tableStripe" :border="tableBorder" max-height="max(320px, 64dvh)"
        :empty-text="listError ? '列表不可用' : '暂无匹配记录'"
        @selection-change="(v: OrderRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" :selectable="cancellable" />
        <el-table-column label="类型" width="76" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.isDemo) ? 'info' : 'primary'" size="small">{{ Number(row.isDemo) ? '体验' : '私域' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="订单号" min-width="180">
          <template #default="{ row }">
            <ArtAction class="order-link ui-mono" @click="openDetail(row)">{{ row.orderNo }}</ArtAction>
          </template>
        </el-table-column>
        <el-table-column prop="clubName" label="俱乐部" min-width="130" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('商品')" key="商品" prop="productTitle" label="商品" min-width="150" show-overflow-tooltip />
        <el-table-column v-if="visible.includes('买家短 ID')" key="买家短 ID" prop="buyerShortId" label="买家短 ID" width="105" />
        <el-table-column label="实付" min-width="110" align="right">
          <template #default="{ row }"><strong>{{ moneyText(row.payAmountCents) }}</strong></template>
        </el-table-column>
        <el-table-column label="状态" width="95" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'COMPLETED' ? 'success' : row.status === 'REFUNDED' ? 'warning' : 'primary'" size="small">
              {{ statusLabel[row.status] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column v-if="visible.includes('下单时间')" key="下单时间" label="下单时间" width="150">
          <template #default="{ row }">{{ row.createdAt.slice(0, 16).replace('T', ' ') }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right" align="center">
          <template #default="{ row }">
            <ArtButton link type="primary" size="small" :icon="View" @click="openDetail(row)">详情</ArtButton>
            <ArtButton v-if="superAdmin && cancellable(row)" :disabled="cancelling" link type="danger" size="small" @click="batchAction(Number(row.isDemo) ? 'CANCEL_DEMO' : 'CANCEL', [row])">取消</ArtButton>
          </template>
        </el-table-column>
      </ArtTable>

      <div v-if="!listError" class="art-pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :disabled="loading"
          :pager-count="5"
          :total="total"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @current-change="load()"
          @size-change="page = 1; load()"
        />
      </div>
    </ArtCard>

    <ArtDrawer v-model="detailOpen" :title="'订单详情 · ' + (detailRow?.orderNo ?? '')" size="560px">
      <ArtLoading v-if="detailLoading" />
      <div v-else-if="detailError" class="ui-error" role="alert">
        {{ detailError }} <ArtButton type="primary" link class="ui-btn ui-btn--link" @click="detailRow && openDetail(detailRow)">重试</ArtButton>
      </div>
      <div v-else-if="detail && detailRow" class="order-details">
          <div class="ui-toolbar">
            <el-tag :type="Number(detailRow.isDemo) ? 'info' : 'primary'">{{ Number(detailRow.isDemo) ? '官方体验单' : '私域真实单' }}</el-tag>
            <strong>{{ statusLabel[detailRow.status] ?? detailRow.status }}</strong>
          </div>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="订单号">{{ detailRow.orderNo }}</el-descriptions-item>
            <el-descriptions-item label="俱乐部">{{ detailRow.clubName }}</el-descriptions-item>
            <el-descriptions-item label="商品">{{ detailRow.productTitle || '-' }}</el-descriptions-item>
            <el-descriptions-item label="买家短 ID">{{ detailRow.buyerShortId }}</el-descriptions-item>
            <el-descriptions-item label="实付">{{ moneyText(detailRow.payAmountCents) }}</el-descriptions-item>
            <el-descriptions-item label="已退 / 服务费">{{ moneyText(detailRow.refundedCents) }} / {{ moneyText(detailRow.feeCents) }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusLabel[detailRow.status] ?? detailRow.status }}</el-descriptions-item>
            <el-descriptions-item label="下单时间">{{ detailRow.createdAt.slice(0, 19).replace('T', ' ') }}</el-descriptions-item>
          </el-descriptions>

          <template v-if="detail.players?.length">
            <h3>服务达人</h3>
            <ArtTable :data="detail.players" size="small">
              <el-table-column prop="stageNickname" label="艺名" />
              <el-table-column prop="state" label="状态" />
            </ArtTable>
          </template>
          <template v-if="detail.refunds?.length">
            <h3>退款记录</h3>
            <ArtTable :data="detail.refunds" size="small">
              <el-table-column prop="refundId" label="退款编号" min-width="130" />
              <el-table-column label="退款金额" align="right" min-width="105">
                <template #default="{ row }">{{ moneyText(row.amountCents) }}</template>
              </el-table-column>
              <el-table-column prop="status" label="状态" min-width="100" />
            </ArtTable>
          </template>
          <template v-if="detail.complaints?.length">
            <h3>投诉记录</h3>
            <ArtTable :data="detail.complaints" size="small">
              <el-table-column prop="complaintId" label="投诉编号" min-width="120" />
              <el-table-column prop="reason" label="事由" min-width="150" />
              <el-table-column prop="status" label="状态" />
            </ArtTable>
          </template>
          <h3>平台跟进备注（仅追加）</h3>
          <div v-if="superAdmin" class="ui-toolbar">
            <el-select v-model="noteForm.tag" size="small" style="width:110px">
              <el-option label="普通备注" value="REMARK" />
              <el-option label="升级督办" value="ESCALATE" />
              <el-option label="争议标记" value="DISPUTE" />
              <el-option label="已解决" value="RESOLVED" />
            </el-select>
            <ArtButton type="primary" size="small" :disabled="!noteForm.content.trim()" :loading="noteSaving" @click="addNote">登记</ArtButton>
            <el-input v-model="noteForm.content" type="textarea" :rows="3" :disabled="noteSaving" placeholder="填写平台跟进记录…" show-word-limit maxlength="500" />
          </div>
          <ArtTable :data="detail.notes ?? []" border size="small">
            <el-table-column label="标签" width="90">
              <template #default="{ row }">{{ noteLabels[row.tag] ?? row.tag }}</template>
            </el-table-column>
            <el-table-column prop="content" label="内容" />
            <el-table-column prop="createdAt" label="时间" width="155" />
          </ArtTable>
      </div>
    </ArtDrawer>
  </div>
</template>

<style scoped>
.order-link { border: 0; background: transparent; color: var(--chart); text-align: left; padding: 0; overflow-wrap: anywhere; }
.order-link:hover { text-decoration: underline; }
.order-details { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; }
.order-details h3 { font-size: 15px; margin: 8px 0 0; }
.order-details .ui-toolbar { justify-content: space-between; }
</style>
