<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Search, View } from '@element-plus/icons-vue'
import { useAdmin } from '../../core/context.ts'
import { readableError } from '../../core/api.ts'
import { cents, formatCents } from '../../core/decimal.ts'
import CrudToolbar from '../../components/eladmin/CrudToolbar.vue'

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

const { api, session, can } = useAdmin()
const superAdmin = computed(() => session.value?.roles.includes('SUPER_ADMIN') === true)
const showSearch = ref(true)
const loading = ref(false)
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
let ctrl: AbortController | undefined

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
  try {
    if (!session.value || !can('A1.read')) return
    const query: Record<string, string | number> = {
      q: filters.q.trim(), status: filters.status, source: filters.source, page: page.value, size: size.value,
    }
    if (filters.clubId) query.clubId = filters.clubId
    const res = await api.get('/ops/manage/orders', {
      query, decode: v => v as { items: OrderRow[]; total?: string | number }, signal,
    })
    if (!signal.aborted) {
      items.value = res.items.map(o => ({
        ...o, orderId: String(o.orderId), clubId: String(o.clubId),
        payAmountCents: String(o.payAmountCents ?? '0'), refundedCents: String(o.refundedCents ?? '0'),
        feeCents: String(o.feeCents ?? '0'),
      }))
      total.value = Number(res.total ?? res.items.length)
    }
  } catch (e) { if (!signal.aborted) ElMessage.error(readableError(e)) }
  finally { if (!signal.aborted) loading.value = false }
}

function resetFilters() {
  Object.assign(filters, { q: '', status: '', clubId: '', source: 'ALL' })
  page.value = 1; void load()
}

async function openDetail(row: OrderRow) {
  detailRow.value = row; detailOpen.value = true; detailLoading.value = true; detail.value = null
  noteForm.content = ''
  try {
    detail.value = await api.get('/ops/manage/orders/detail', {
      query: { clubId: row.clubId, orderId: row.orderId, isDemo: Number(row.isDemo) ? '1' : '0' },
      decode: v => v as OrderDetailRes,
    })
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { detailLoading.value = false }
}

async function addNote() {
  if (!superAdmin.value || !detailRow.value || !noteForm.content.trim() || noteSaving.value) return
  noteSaving.value = true
  try {
    await api.prepareWrite('POST', '/ops/manage/orders/note', {
      body: {
        clubId: detailRow.value.clubId, orderId: detailRow.value.orderId,
        isDemo: Boolean(Number(detailRow.value.isDemo)), tag: noteForm.tag, content: noteForm.content.trim(),
      },
      decode: v => v,
    }).run()
    noteForm.content = ''
    ElMessage.success('备注已登记')
    await openDetail(detailRow.value)
  } catch (e) { ElMessage.error(readableError(e)) }
  finally { noteSaving.value = false }
}

async function batchAction(action: 'CANCEL' | 'CANCEL_DEMO' | 'DELETE_DEMO', rows = picked.value) {
  if (!superAdmin.value || !rows.length) return
  const ids = action === 'CANCEL'
    ? rows.filter(r => !Number(r.isDemo) && r.status === 'WAIT_PAY').map(r => r.orderId)
    : rows.filter(r => Boolean(Number(r.isDemo))).map(r => r.orderId)
  if (!ids.length) { ElMessage.warning('所选订单不符合该操作条件'); return }
  const labels = { CANCEL: '取消待支付真实订单', CANCEL_DEMO: '取消官方体验单', DELETE_DEMO: '清理官方体验单' }
  try {
    await ElMessageBox.confirm(`确认对 ${ids.length} 笔订单执行「${labels[action]}」？`, labels[action], { type: 'warning' })
    const res = await api.prepareWrite('POST', '/ops/manage/orders/batch', {
      body: { orderIds: ids, action },
      decode: v => v as { affected: number | string },
    }).run()
    ElMessage.success(`已完成，生效 ${res.affected} 笔`)
    await load()
  } catch (e) { if (e !== 'cancel') ElMessage.error(readableError(e)) }
}

watch(() => session.value?.epoch, () => { detailOpen.value = false; page.value = 1; void loadClubs(); void load() }, { immediate: true })
onBeforeUnmount(() => ctrl?.abort())
</script>

<template>
  <div class="eladmin-page">
    <div v-if="showSearch" class="eladmin-search-card">
      <el-radio-group v-model="filters.source" @change="page = 1; load()">
        <el-radio-button value="ALL">全部订单</el-radio-button>
        <el-radio-button value="REAL">私域真实单</el-radio-button>
        <el-radio-button value="DEMO">官方体验单</el-radio-button>
      </el-radio-group>
      <el-input v-model="filters.q" placeholder="订单号 / 买家短 ID" clearable maxlength="32" style="width:190px" @keyup.enter="page = 1; load()" />
      <el-select v-model="filters.clubId" placeholder="全部俱乐部" clearable style="width:170px" @change="page = 1; load()">
        <el-option v-for="c in clubs" :key="c.clubId" :label="c.clubName" :value="c.clubId" />
      </el-select>
      <el-select v-model="filters.status" placeholder="订单状态" clearable style="width:120px" @change="page = 1; load()">
        <el-option v-for="(label, key) in statusLabel" :key="key" :label="label" :value="key" />
      </el-select>
      <el-button type="primary" :icon="Search" @click="page = 1; load()">搜索</el-button>
      <el-button :icon="Refresh" @click="resetFilters">重置</el-button>
    </div>

    <div class="eladmin-table-card">
      <CrudToolbar
        :show-add="false"
        :selected-count="picked.length"
        :loading="loading"
        :show-search="showSearch"
        @refresh="load()"
        @toggle-search="showSearch = !showSearch"
      >
        <template #left>
          <template v-if="superAdmin && picked.length">
            <el-button size="small" type="warning" plain @click="batchAction('CANCEL')">取消待支付单</el-button>
            <el-button size="small" type="info" plain @click="batchAction('CANCEL_DEMO')">取消体验单</el-button>
            <el-button size="small" type="danger" plain @click="batchAction('DELETE_DEMO')">清理体验单</el-button>
          </template>
        </template>
      </CrudToolbar>

      <el-table v-loading="loading" :data="items" border stripe @selection-change="(v: OrderRow[]) => picked = v">
        <el-table-column v-if="superAdmin" type="selection" width="46" />
        <el-table-column label="类型" width="76" align="center">
          <template #default="{ row }">
            <el-tag :type="Number(row.isDemo) ? 'info' : 'primary'" size="small">{{ Number(row.isDemo) ? '体验' : '私域' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="orderNo" label="订单号" min-width="165" show-overflow-tooltip />
        <el-table-column prop="clubName" label="俱乐部" min-width="130" show-overflow-tooltip />
        <el-table-column prop="productTitle" label="商品" min-width="150" show-overflow-tooltip />
        <el-table-column prop="buyerShortId" label="买家短 ID" width="105" />
        <el-table-column label="实付" width="100" align="right">
          <template #default="{ row }"><strong>¥{{ formatCents(cents(row.payAmountCents)) }}</strong></template>
        </el-table-column>
        <el-table-column label="状态" width="95" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'COMPLETED' ? 'success' : row.status === 'REFUNDED' ? 'warning' : 'primary'" size="small">
              {{ statusLabel[row.status] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="下单时间" width="150">
          <template #default="{ row }">{{ row.createdAt.slice(0, 16).replace('T', ' ') }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" :icon="View" @click="openDetail(row)">详情</el-button>
            <el-button v-if="superAdmin && !Number(row.isDemo) && row.status === 'WAIT_PAY'" link type="danger" size="small" @click="batchAction('CANCEL', [row])">取消</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="eladmin-pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @current-change="load()"
          @size-change="page = 1; load()"
        />
      </div>
    </div>

    <el-drawer v-model="detailOpen" :title="'订单详情 · ' + (detailRow?.orderNo ?? '')" size="560px">
      <div v-loading="detailLoading">
        <template v-if="detail && detailRow">
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="订单号">{{ detailRow.orderNo }}</el-descriptions-item>
            <el-descriptions-item label="俱乐部">{{ detailRow.clubName }}</el-descriptions-item>
            <el-descriptions-item label="商品">{{ detailRow.productTitle || '-' }}</el-descriptions-item>
            <el-descriptions-item label="买家短 ID">{{ detailRow.buyerShortId }}</el-descriptions-item>
            <el-descriptions-item label="实付">¥{{ formatCents(cents(detailRow.payAmountCents)) }}</el-descriptions-item>
            <el-descriptions-item label="已退 / 服务费">¥{{ formatCents(cents(detailRow.refundedCents)) }} / ¥{{ formatCents(cents(detailRow.feeCents)) }}</el-descriptions-item>
            <el-descriptions-item label="状态">{{ statusLabel[detailRow.status] ?? detailRow.status }}</el-descriptions-item>
            <el-descriptions-item label="下单时间">{{ detailRow.createdAt.slice(0, 19).replace('T', ' ') }}</el-descriptions-item>
          </el-descriptions>

          <h4 style="margin:16px 0 8px">平台跟进备注（仅追加）</h4>
          <div v-if="superAdmin" style="display:flex;gap:8px;margin-bottom:10px">
            <el-select v-model="noteForm.tag" size="small" style="width:110px">
              <el-option label="普通备注" value="REMARK" />
              <el-option label="升级督办" value="ESCALATE" />
              <el-option label="争议标记" value="DISPUTE" />
              <el-option label="已解决" value="RESOLVED" />
            </el-select>
            <el-input v-model="noteForm.content" size="small" placeholder="填写平台跟进记录…" maxlength="500" />
            <el-button type="primary" size="small" :loading="noteSaving" @click="addNote">登记</el-button>
          </div>
          <el-table :data="detail.notes ?? []" border size="small">
            <el-table-column prop="tag" label="标签" width="90" />
            <el-table-column prop="content" label="内容" />
            <el-table-column prop="createdAt" label="时间" width="155" />
          </el-table>
        </template>
      </div>
    </el-drawer>
  </div>
</template>
